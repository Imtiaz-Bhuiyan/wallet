package app.imtiaz.wallet.data.repository

import androidx.room.withTransaction
import app.imtiaz.wallet.core.database.WalletDatabase
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.*
import app.imtiaz.wallet.domain.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

data class CaptureProcessOutcome(
    val storedCaptureId: Long? = null,
    val autoAddedTransactionId: Long? = null,
    val status: CaptureStatus? = null,
    val summary: String = ""
)

data class BulkApproveEligibility(
    val eligible: Boolean,
    val reason: String = ""
)

data class BulkApproveSummary(
    val approvedCount: Int,
    val skippedCount: Int,
    val skippedReasons: Map<Long, String> = emptyMap()
)

/**
 * Local-only bank notification capture pipeline & Review Inbox repository (Wallet 3.0 hardened).
 *
 * Guarantees:
 * - Never transmits notification content off device and drops OTP/auth/declined/promo immediately.
 * - Serializes concurrent listener callbacks and approvals via Mutex + Room transactions (idempotent).
 * - Never silently falls back to the first account on unmatched/ambiguous cards or currency conflicts.
 * - Excludes NEEDS_CLARIFICATION, DUPLICATE, TRANSFER, unmatched accounts, and currency conflicts from Approve All.
 */
class CaptureRepository(private val db: WalletDatabase) {

    private val captureDao = db.autoCaptureDao()
    private val txDao = db.transactionDao()
    private val ruleDao = db.categorisationRuleDao()
    private val accountDao = db.accountDao()
    private val categoryDao = db.categoryDao()

    private val processMutex = Mutex()
    private val approvalMutex = Mutex()

    fun observeBankApps(): Flow<List<BankAppConfigEntity>> = captureDao.observeBankApps()
    fun observeCaptured(): Flow<List<CapturedNotificationEntity>> = captureDao.observeCaptured()
    fun observePendingCount(): Flow<Int> = captureDao.observePendingCount()
    suspend fun getCapturedById(captureId: Long): CapturedNotificationEntity? = captureDao.getCapturedById(captureId)

    suspend fun resolveApprovedBankApp(packageName: String): BankAppConfigEntity? {
        captureDao.getBankApp(packageName)?.let { return it }

        // Match known Play Store / legacy package aliases (e.g. saved ee.lhv.mobile matches incoming ee.lhv.app)
        val aliases = BankPackageRegistry.equivalentPackages(packageName)
        if (aliases.size > 1) {
            val all = captureDao.getAllBankAppsSync()
            all.firstOrNull { it.packageName in aliases && it.isEnabled }?.let { return it }
            all.firstOrNull { it.packageName in aliases }?.let { return it }
        }

        // Google Wallet tap-to-pay alerts are often posted via Google Play Services (com.google.android.gms).
        // Only treat GMS as approved if the user explicitly enabled Google Wallet.
        if (packageName == BankPackageRegistry.GOOGLE_PLAY_SERVICES_PACKAGE) {
            val gw = captureDao.getBankApp(BankPackageRegistry.GOOGLE_WALLET_PACKAGE)
            if (gw?.isEnabled == true) return gw
        }

        return null
    }

    suspend fun isApprovedPackageEnabled(packageName: String): Boolean {
        val cfg = resolveApprovedBankApp(packageName) ?: return false
        return cfg.isEnabled
    }

    suspend fun upsertBankApp(config: BankAppConfigEntity) = captureDao.upsertBankApp(config)
    suspend fun removeBankApp(config: BankAppConfigEntity) = captureDao.deleteBankApp(config)
    suspend fun clearAllCaptureHistory() = captureDao.deleteAllCaptureHistory()

    companion object {
        fun evaluateBulkApproveEligibility(
            item: CapturedNotificationEntity,
            accountsById: Map<Long, AccountEntity>
        ): BulkApproveEligibility {
            if (item.status != CaptureStatus.PENDING) {
                val why = when (item.status) {
                    CaptureStatus.NEEDS_CLARIFICATION -> item.reason.ifBlank { "Needs manual review before posting" }
                    CaptureStatus.DUPLICATE -> "Possible duplicate — review individually"
                    CaptureStatus.APPROVED, CaptureStatus.AUTO_ADDED -> "Already posted"
                    CaptureStatus.REJECTED, CaptureStatus.IGNORED -> "Dismissed"
                    else -> "Not pending"
                }
                return BulkApproveEligibility(false, why)
            }
            if (item.parsedType == TransactionType.TRANSFER) {
                return BulkApproveEligibility(false, "Transfer requires confirming both source and destination accounts")
            }
            if (item.amountMinor <= 0L) {
                return BulkApproveEligibility(false, "Invalid transaction amount")
            }
            val acc = item.targetAccountId?.let { accountsById[it] }
            if (acc == null || acc.isArchived) {
                return BulkApproveEligibility(false, "No confirmed active account linked")
            }
            if (!acc.currencyCode.equals(item.currencyCode, ignoreCase = true)) {
                return BulkApproveEligibility(false, "Currency conflict: alert is ${item.currencyCode}, account is ${acc.currencyCode}")
            }
            return BulkApproveEligibility(true)
        }
    }

    fun evaluateBulkApproveEligibility(
        item: CapturedNotificationEntity,
        accountsById: Map<Long, AccountEntity>
    ): BulkApproveEligibility = Companion.evaluateBulkApproveEligibility(item, accountsById)

    suspend fun processIncomingNotification(
        notificationKey: String,
        packageName: String,
        title: String,
        text: String,
        bigText: String?,
        postTimeMs: Long
    ): CaptureProcessOutcome = processMutex.withLock {
        // 1. Privacy gate: ONLY process user-approved banking/payment app packages (including verified aliases & GMS Google Wallet)
        val appConfig = resolveApprovedBankApp(packageName)
            ?: return@withLock CaptureProcessOutcome(summary = "Ignored unapproved package")
        if (!appConfig.isEnabled) return@withLock CaptureProcessOutcome(summary = "App disabled")

        // 2. Parse locally — sensitive OTP/auth/declined/promo are dropped immediately without saving!
        val parsed = NotificationParserEngine.parse(packageName, title, text, bigText)
        if (parsed.decision == ParseDecision.IGNORED_SENSITIVE || parsed.decision == ParseDecision.IGNORED_NON_TRANSACTION) {
            return@withLock CaptureProcessOutcome(summary = parsed.reason)
        }

        val captureMode = if (parsed.type == TransactionType.INCOME) {
            appConfig.incomeCaptureMode
        } else {
            appConfig.expenseCaptureMode
        }
        if (captureMode == CaptureMode.DISABLED) {
            return@withLock CaptureProcessOutcome(summary = "Capture disabled for ${parsed.type}")
        }

        return@withLock db.withTransaction {
            // 3. Strict account resolution: confirmed card match (unambiguous) -> confirmed bank mapping -> review (NEVER first account!)
            val activeAccounts = accountDao.getAllAccountsSync().filter { !it.isArchived }
            val accountsById = activeAccounts.associateBy { it.id }

            var accountAmbiguityReason: String? = null
            val resolvedAccount: AccountEntity? = run {
                val last4 = parsed.maskedCard?.takeIf { it.isNotBlank() }
                if (last4 != null) {
                    val cardMatches = activeAccounts.filter { it.maskedCardLast4 == last4 }
                    when {
                        cardMatches.size == 1 -> cardMatches.first()
                        cardMatches.size > 1 -> {
                            accountAmbiguityReason = "Multiple active accounts share card ending •••• $last4"
                            null
                        }
                        else -> appConfig.linkedAccountId?.let { accountsById[it] }
                    }
                } else {
                    appConfig.linkedAccountId?.let { accountsById[it] }
                }
            }

            val currencyConflictReason = if (resolvedAccount != null && !resolvedAccount.currencyCode.equals(parsed.currencyCode, true)) {
                "Currency mismatch: alert is ${parsed.currencyCode} but ${resolvedAccount.name} is ${resolvedAccount.currencyCode}"
            } else null

            val targetAccountId = if (currencyConflictReason == null) resolvedAccount?.id else null
            val reviewReason = accountAmbiguityReason
                ?: currencyConflictReason
                ?: if (resolvedAccount == null) "No confirmed account mapped for ${appConfig.displayName}" else null

            // 4. Duplicate & other-side transfer detection inside the same Room transaction (prevents race double-inserts)
            val windowStart = postTimeMs - 36 * 60 * 60 * 1000L
            val windowEnd = postTimeMs + 2 * 60 * 60 * 1000L
            val recentCaptures = captureDao.findCapturesInWindow(parsed.amountMinor, parsed.currencyCode, windowStart, windowEnd)
            val existingTxs = txDao.findPotentialDuplicates(parsed.amountMinor, parsed.currencyCode, windowStart, windowEnd)

            // Check if an existing TRANSFER already covers this notification's side so we never double-post
            val existingTransferMatch = existingTxs.firstOrNull { tx ->
                tx.type == TransactionType.TRANSFER &&
                    kotlin.math.abs(postTimeMs - tx.timestampEpochMs) <= 60 * 60 * 1000L &&
                    (targetAccountId == null || tx.accountId == targetAccountId || tx.targetAccountId == targetAccountId)
            }

            val dedupe = if (existingTransferMatch != null) {
                DuplicateAssessment(
                    verdict = DuplicateVerdict.POSSIBLE_DUPLICATE,
                    matchedTransactionId = existingTransferMatch.id,
                    reason = "Matches an existing internal transfer (#${existingTransferMatch.id}); link instead of posting again"
                )
            } else {
                DuplicateDetector.assess(
                    notificationKey = notificationKey,
                    packageName = packageName,
                    type = parsed.type,
                    amountMinor = parsed.amountMinor,
                    currencyCode = parsed.currencyCode,
                    merchant = parsed.merchant,
                    timestampEpochMs = postTimeMs,
                    reference = parsed.reference,
                    targetAccountId = targetAccountId,
                    recentCaptures = recentCaptures,
                    existingTransactions = existingTxs
                )
            }

            if (dedupe.verdict == DuplicateVerdict.DEFINITE_DUPLICATE) {
                return@withTransaction CaptureProcessOutcome(summary = dedupe.reason)
            }

            // 5. Auto-categorise locally
            val rules = ruleDao.getEnabledSync()
            val suggestedCategoryId = if (parsed.type == TransactionType.TRANSFER) null else {
                CategorisationEngine.matchCategoryId(
                    merchant = parsed.merchant,
                    amountMinor = parsed.amountMinor,
                    type = parsed.type,
                    accountId = targetAccountId,
                    sourcePackage = packageName,
                    rules = rules
                )
            }

            val fp = DuplicateDetector.fingerprint(
                amountMinor = parsed.amountMinor,
                currencyCode = parsed.currencyCode,
                merchant = parsed.merchant,
                type = parsed.type,
                bucketMinutes = postTimeMs / (10 * 60 * 1000L)
            )

            // 6. Decide whether to auto-add or send to Review Inbox
            // Transfers, ambiguous cards, currency conflicts, and unmapped accounts NEVER auto-add!
            val canAutoAdd = dedupe.verdict == DuplicateVerdict.UNIQUE &&
                parsed.decision == ParseDecision.ACCEPTED &&
                parsed.type != TransactionType.TRANSFER &&
                targetAccountId != null &&
                reviewReason == null &&
                when (captureMode) {
                    CaptureMode.AUTO_ALL -> true
                    CaptureMode.AUTO_HIGH_CONFIDENCE -> parsed.confidence >= 85
                    CaptureMode.REVIEW, CaptureMode.DISABLED -> false
                }

            val status = when {
                dedupe.verdict == DuplicateVerdict.POSSIBLE_DUPLICATE -> CaptureStatus.DUPLICATE
                parsed.decision == ParseDecision.NEEDS_REVIEW ||
                    parsed.type == TransactionType.TRANSFER ||
                    targetAccountId == null ||
                    reviewReason != null -> CaptureStatus.NEEDS_CLARIFICATION
                canAutoAdd -> CaptureStatus.AUTO_ADDED
                else -> CaptureStatus.PENDING
            }

            var createdTxId: Long? = null
            if (canAutoAdd && targetAccountId != null) {
                createdTxId = txDao.insert(
                    TransactionEntity(
                        type = parsed.type,
                        amountMinor = parsed.amountMinor,
                        currencyCode = parsed.currencyCode,
                        accountId = targetAccountId,
                        categoryId = suggestedCategoryId,
                        merchant = parsed.merchant,
                        notes = "Auto-captured from ${appConfig.displayName}",
                        paymentMethod = if (packageName.contains("wallet")) PaymentMethod.MOBILE_PAY else PaymentMethod.CARD,
                        timestampEpochMs = postTimeMs,
                        isAutoCaptured = true,
                        sourcePackage = packageName,
                        externalReference = parsed.reference
                    )
                )
            }

            val finalReason = when {
                dedupe.verdict != DuplicateVerdict.UNIQUE -> dedupe.reason
                reviewReason != null -> reviewReason
                else -> parsed.reason
            }

            val captureId = captureDao.insertCaptured(
                CapturedNotificationEntity(
                    status = status,
                    notificationKey = notificationKey,
                    packageName = packageName,
                    parsedType = parsed.type,
                    amountMinor = parsed.amountMinor,
                    currencyCode = parsed.currencyCode,
                    merchant = parsed.merchant,
                    timestampEpochMs = postTimeMs,
                    maskedCard = parsed.maskedCard,
                    reference = parsed.reference,
                    suggestedCategoryId = suggestedCategoryId,
                    targetAccountId = targetAccountId,
                    confidenceScore = parsed.confidence,
                    reason = finalReason,
                    linkedTransactionId = createdTxId ?: dedupe.matchedTransactionId,
                    dedupeFingerprint = fp
                )
            )

            captureDao.upsertBankApp(
                appConfig.copy(
                    lastCaptureEpochMs = postTimeMs,
                    totalCapturedCount = appConfig.totalCapturedCount + 1
                )
            )

            CaptureProcessOutcome(
                storedCaptureId = captureId,
                autoAddedTransactionId = createdTxId,
                status = status,
                summary = if (canAutoAdd) "Auto-added ${parsed.merchant}" else "Queued for review: ${parsed.merchant}"
            )
        }
    }

    /**
     * Strictly idempotent, validated approval guarded by Mutex + Room transaction.
     * Repeating approval concurrently or after an app restart returns the existing linked transaction ID
     * without inserting a second ledger entry.
     */
    suspend fun approveCapture(
        captureId: Long,
        overrideAccountId: Long? = null,
        overrideCategoryId: Long? = null,
        overrideMerchant: String? = null,
        overrideAmountMinor: Long? = null,
        overrideType: TransactionType? = null,
        overrideTargetAccountId: Long? = null,
        overrideTargetAmountMinor: Long? = null,
        overrideTransferFeeMinor: Long = 0L
    ): Long? = approvalMutex.withLock {
        db.withTransaction {
            val item = captureDao.getCapturedById(captureId) ?: return@withTransaction null

            // Idempotency guard: already posted -> return existing transaction ID without re-inserting
            if ((item.status == CaptureStatus.APPROVED || item.status == CaptureStatus.AUTO_ADDED) &&
                item.linkedTransactionId != null
            ) {
                return@withTransaction item.linkedTransactionId
            }

            // Secondary idempotency guard: if externalReference was already posted, link and return it
            val ref = item.reference?.takeIf { it.isNotBlank() }
            if (ref != null) {
                val existingByRef = txDao.findByExternalReference(ref)
                if (existingByRef != null) {
                    captureDao.updateCaptured(
                        item.copy(status = CaptureStatus.APPROVED, linkedTransactionId = existingByRef.id)
                    )
                    return@withTransaction existingByRef.id
                }
            }

            val resolvedType = overrideType ?: item.parsedType
            val accId = overrideAccountId ?: item.targetAccountId
                ?: throw IllegalArgumentException("Select a source account before approving this notification.")

            val accountsById = accountDao.getAllAccountsSync().associateBy { it.id }
            val categoriesById = categoryDao.getAllSync().associateBy { it.id }
            val targetAcc = overrideTargetAccountId?.let { accountsById[it] }

            val candidate = TransactionEntity(
                type = resolvedType,
                amountMinor = overrideAmountMinor ?: item.amountMinor,
                currencyCode = item.currencyCode,
                accountId = accId,
                targetAccountId = if (resolvedType == TransactionType.TRANSFER) overrideTargetAccountId else null,
                targetAmountMinor = if (resolvedType == TransactionType.TRANSFER) overrideTargetAmountMinor else null,
                targetCurrencyCode = if (resolvedType == TransactionType.TRANSFER) targetAcc?.currencyCode else null,
                transferFeeMinor = if (resolvedType == TransactionType.TRANSFER) overrideTransferFeeMinor else 0L,
                transferGroupId = if (resolvedType == TransactionType.TRANSFER) UUID.randomUUID().toString() else null,
                categoryId = if (resolvedType == TransactionType.TRANSFER) null else (overrideCategoryId ?: item.suggestedCategoryId),
                merchant = overrideMerchant ?: item.merchant,
                notes = "Approved from Auto Capture",
                paymentMethod = if (item.packageName.contains("wallet")) PaymentMethod.MOBILE_PAY else PaymentMethod.CARD,
                timestampEpochMs = item.timestampEpochMs,
                isAutoCaptured = true,
                sourcePackage = item.packageName,
                externalReference = item.reference
            )

            val validTx = when (val v = AccountingEngine.validateTransaction(candidate, emptyList(), accountsById, categoriesById)) {
                is TransactionValidationResult.Valid -> v.normalizedTx
                is TransactionValidationResult.Invalid -> throw IllegalArgumentException(v.message)
            }

            val txId = txDao.insert(validTx)
            captureDao.updateCaptured(
                item.copy(
                    status = CaptureStatus.APPROVED,
                    parsedType = validTx.type,
                    amountMinor = validTx.amountMinor,
                    linkedTransactionId = txId,
                    targetAccountId = accId,
                    suggestedCategoryId = validTx.categoryId,
                    merchant = validTx.merchant
                )
            )
            txId
        }
    }

    /**
     * Rechecks strict bulk-approval eligibility inside the repository even if called outside the UI.
     * Excludes NEEDS_CLARIFICATION, DUPLICATE, TRANSFER, unmatched accounts, and currency conflicts.
     */
    suspend fun bulkApproveWithSummary(captureIds: List<Long>): BulkApproveSummary = approvalMutex.withLock {
        val accountsById = accountDao.getAllAccountsSync().associateBy { it.id }
        var approved = 0
        val skipped = linkedMapOf<Long, String>()

        for (id in captureIds.distinct()) {
            val item = captureDao.getCapturedById(id)
            if (item == null) {
                skipped[id] = "Notification record no longer exists"
                continue
            }
            val eligibility = evaluateBulkApproveEligibility(item, accountsById)
            if (!eligibility.eligible) {
                skipped[id] = eligibility.reason
                continue
            }
            val res = runCatching { approveCaptureUnlocked(id) }
            if (res.isSuccess && res.getOrNull() != null) {
                approved++
            } else {
                skipped[id] = res.exceptionOrNull()?.message ?: "Could not approve"
            }
        }
        BulkApproveSummary(approvedCount = approved, skippedCount = skipped.size, skippedReasons = skipped)
    }

    suspend fun bulkApprove(captureIds: List<Long>): Int = bulkApproveWithSummary(captureIds).approvedCount

    private suspend fun approveCaptureUnlocked(captureId: Long): Long? = db.withTransaction {
        val item = captureDao.getCapturedById(captureId) ?: return@withTransaction null
        if ((item.status == CaptureStatus.APPROVED || item.status == CaptureStatus.AUTO_ADDED) && item.linkedTransactionId != null) {
            return@withTransaction item.linkedTransactionId
        }
        val accountsById = accountDao.getAllAccountsSync().associateBy { it.id }
        val eligibility = evaluateBulkApproveEligibility(item, accountsById)
        if (!eligibility.eligible) throw IllegalArgumentException(eligibility.reason)

        val categoriesById = categoryDao.getAllSync().associateBy { it.id }
        val candidate = TransactionEntity(
            type = item.parsedType,
            amountMinor = item.amountMinor,
            currencyCode = item.currencyCode,
            accountId = item.targetAccountId!!,
            categoryId = item.suggestedCategoryId,
            merchant = item.merchant,
            notes = "Approved from Auto Capture",
            paymentMethod = if (item.packageName.contains("wallet")) PaymentMethod.MOBILE_PAY else PaymentMethod.CARD,
            timestampEpochMs = item.timestampEpochMs,
            isAutoCaptured = true,
            sourcePackage = item.packageName,
            externalReference = item.reference
        )
        val validTx = when (val v = AccountingEngine.validateTransaction(candidate, emptyList(), accountsById, categoriesById)) {
            is TransactionValidationResult.Valid -> v.normalizedTx
            is TransactionValidationResult.Invalid -> throw IllegalArgumentException(v.message)
        }
        val txId = txDao.insert(validTx)
        captureDao.updateCaptured(
            item.copy(status = CaptureStatus.APPROVED, linkedTransactionId = txId)
        )
        txId
    }

    suspend fun rejectCapture(captureId: Long) {
        captureDao.updateStatus(captureId, CaptureStatus.REJECTED)
    }

    suspend fun undoAutoAddedCapture(captureId: Long) = db.withTransaction {
        val item = captureDao.getCapturedById(captureId) ?: return@withTransaction
        item.linkedTransactionId?.let { txId ->
            txDao.getById(txId)?.let { tx ->
                db.extrasDao().upsertTombstone(SyncTombstoneEntity("TRANSACTION", tx.syncUuid, System.currentTimeMillis()))
            }
            txDao.deleteById(txId)
        }
        captureDao.updateCaptured(item.copy(status = CaptureStatus.REJECTED, linkedTransactionId = null))
    }

    suspend fun linkCaptureToExistingTransaction(captureId: Long, existingTxId: Long) = db.withTransaction {
        val item = captureDao.getCapturedById(captureId) ?: return@withTransaction
        val existingTx = txDao.getById(existingTxId)
            ?: throw IllegalArgumentException("Selected transaction no longer exists.")
        captureDao.updateCaptured(
            item.copy(
                status = CaptureStatus.IGNORED,
                linkedTransactionId = existingTx.id,
                reason = "Linked to existing ${existingTx.type.name.lowercase()} #${existingTx.id}"
            )
        )
    }

    suspend fun createRuleFromCapture(capture: CapturedNotificationEntity, categoryId: Long): Long {
        return ruleDao.insert(
            CategorisationRuleEntity(
                name = capture.merchant.ifBlank { "Auto rule" },
                matchType = RuleMatchType.CONTAINS,
                pattern = capture.merchant.trim(),
                categoryId = categoryId,
                transactionType = capture.parsedType,
                sourcePackage = capture.packageName,
                priority = 50
            )
        )
    }
}
