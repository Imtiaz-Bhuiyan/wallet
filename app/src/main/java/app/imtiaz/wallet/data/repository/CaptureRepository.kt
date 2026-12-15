package app.imtiaz.wallet.data.repository

import androidx.room.withTransaction
import app.imtiaz.wallet.core.database.WalletDatabase
import app.imtiaz.wallet.core.database.entity.BankAppConfigEntity
import app.imtiaz.wallet.core.database.entity.CapturedNotificationEntity
import app.imtiaz.wallet.core.database.entity.CategorisationRuleEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.model.CaptureMode
import app.imtiaz.wallet.core.model.CaptureStatus
import app.imtiaz.wallet.core.model.PaymentMethod
import app.imtiaz.wallet.core.model.RuleMatchType
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.domain.CategorisationEngine
import app.imtiaz.wallet.domain.DuplicateDetector
import app.imtiaz.wallet.domain.DuplicateVerdict
import app.imtiaz.wallet.domain.NotificationParserEngine
import app.imtiaz.wallet.domain.ParseDecision
import kotlinx.coroutines.flow.Flow

data class CaptureProcessOutcome(
    val storedCaptureId: Long? = null,
    val autoAddedTransactionId: Long? = null,
    val status: CaptureStatus? = null,
    val summary: String = ""
)

/**
 * Local-only bank notification capture pipeline & Review Inbox repository (Section 9).
 * Never transmits notification data anywhere and drops OTP/auth notifications immediately without saving.
 */
class CaptureRepository(private val db: WalletDatabase) {

    private val captureDao = db.autoCaptureDao()
    private val txDao = db.transactionDao()
    private val ruleDao = db.categorisationRuleDao()
    private val accountDao = db.accountDao()

    fun observeBankApps(): Flow<List<BankAppConfigEntity>> = captureDao.observeBankApps()
    fun observeCaptured(): Flow<List<CapturedNotificationEntity>> = captureDao.observeCaptured()
    fun observePendingCount(): Flow<Int> = captureDao.observePendingCount()

    suspend fun upsertBankApp(config: BankAppConfigEntity) = captureDao.upsertBankApp(config)
    suspend fun removeBankApp(config: BankAppConfigEntity) = captureDao.deleteBankApp(config)
    suspend fun clearAllCaptureHistory() = captureDao.deleteAllCaptureHistory()

    suspend fun processIncomingNotification(
        notificationKey: String,
        packageName: String,
        title: String,
        text: String,
        bigText: String?,
        postTimeMs: Long
    ): CaptureProcessOutcome {
        // 1. Privacy gate: ONLY process user-approved banking/payment app packages
        val appConfig = captureDao.getBankApp(packageName) ?: return CaptureProcessOutcome(summary = "Ignored unapproved package")
        if (!appConfig.isEnabled) return CaptureProcessOutcome(summary = "App disabled")

        // 2. Parse locally — sensitive OTP/auth/declined/promo are dropped immediately without saving!
        val parsed = NotificationParserEngine.parse(packageName, title, text, bigText)
        if (parsed.decision == ParseDecision.IGNORED_SENSITIVE || parsed.decision == ParseDecision.IGNORED_NON_TRANSACTION) {
            return CaptureProcessOutcome(summary = parsed.reason)
        }

        val captureMode = if (parsed.type == TransactionType.INCOME) {
            appConfig.incomeCaptureMode
        } else {
            appConfig.expenseCaptureMode
        }
        if (captureMode == CaptureMode.DISABLED) {
            return CaptureProcessOutcome(summary = "Capture disabled for ${parsed.type}")
        }

        // 3. Resolve target account (app config -> card last4 match -> first active account)
        val accounts = accountDao.getAllAccountsSync().filter { !it.isArchived }
        val cardMatchedAccount = parsed.maskedCard?.let { last4 ->
            accounts.firstOrNull { it.maskedCardLast4 == last4 }
        }
        val targetAccountId = cardMatchedAccount?.id
            ?: appConfig.linkedAccountId
            ?: accounts.firstOrNull()?.id

        // 4. Duplicate detection against recent captures & existing transactions
        val windowStart = postTimeMs - 36 * 60 * 60 * 1000L
        val windowEnd = postTimeMs + 2 * 60 * 60 * 1000L
        val recentCaptures = captureDao.findCapturesInWindow(parsed.amountMinor, parsed.currencyCode, windowStart, windowEnd)
        val existingTxs = txDao.findPotentialDuplicates(parsed.amountMinor, parsed.currencyCode, windowStart, windowEnd)
        val dedupe = DuplicateDetector.assess(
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

        if (dedupe.verdict == DuplicateVerdict.DEFINITE_DUPLICATE) {
            return CaptureProcessOutcome(summary = dedupe.reason)
        }

        // 5. Auto-categorise locally
        val rules = ruleDao.getEnabledSync()
        val suggestedCategoryId = CategorisationEngine.matchCategoryId(
            merchant = parsed.merchant,
            amountMinor = parsed.amountMinor,
            type = parsed.type,
            accountId = targetAccountId,
            sourcePackage = packageName,
            rules = rules
        )

        val fp = DuplicateDetector.fingerprint(
            amountMinor = parsed.amountMinor,
            currencyCode = parsed.currencyCode,
            merchant = parsed.merchant,
            type = parsed.type,
            bucketMinutes = postTimeMs / (10 * 60 * 1000L)
        )

        // 6. Decide whether to auto-add or send to Review Inbox
        val shouldAutoAdd = dedupe.verdict == DuplicateVerdict.UNIQUE &&
            parsed.decision == ParseDecision.ACCEPTED &&
            targetAccountId != null &&
            when (captureMode) {
                CaptureMode.AUTO_ALL -> true
                CaptureMode.AUTO_HIGH_CONFIDENCE -> parsed.confidence >= 85
                CaptureMode.REVIEW, CaptureMode.DISABLED -> false
            }

        return db.withTransaction {
            val status = when {
                dedupe.verdict == DuplicateVerdict.POSSIBLE_DUPLICATE -> CaptureStatus.DUPLICATE
                parsed.decision == ParseDecision.NEEDS_REVIEW || targetAccountId == null -> CaptureStatus.NEEDS_CLARIFICATION
                shouldAutoAdd -> CaptureStatus.AUTO_ADDED
                else -> CaptureStatus.PENDING
            }

            var createdTxId: Long? = null
            if (shouldAutoAdd && targetAccountId != null) {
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
                    reason = if (dedupe.verdict != DuplicateVerdict.UNIQUE) dedupe.reason else parsed.reason,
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
                summary = if (shouldAutoAdd) "Auto-added ${parsed.merchant}" else "Queued for review: ${parsed.merchant}"
            )
        }
    }

    suspend fun approveCapture(
        captureId: Long,
        overrideAccountId: Long? = null,
        overrideCategoryId: Long? = null,
        overrideMerchant: String? = null,
        overrideAmountMinor: Long? = null,
        overrideType: TransactionType? = null
    ): Long? = db.withTransaction {
        val item = captureDao.getCapturedById(captureId) ?: return@withTransaction null
        val accId = overrideAccountId ?: item.targetAccountId ?: accountDao.getAllAccountsSync().firstOrNull()?.id ?: return@withTransaction null
        val txId = txDao.insert(
            TransactionEntity(
                type = overrideType ?: item.parsedType,
                amountMinor = overrideAmountMinor ?: item.amountMinor,
                currencyCode = item.currencyCode,
                accountId = accId,
                categoryId = overrideCategoryId ?: item.suggestedCategoryId,
                merchant = overrideMerchant ?: item.merchant,
                notes = "Approved from Auto Capture",
                paymentMethod = PaymentMethod.CARD,
                timestampEpochMs = item.timestampEpochMs,
                isAutoCaptured = true,
                sourcePackage = item.packageName,
                externalReference = item.reference
            )
        )
        captureDao.updateCaptured(
            item.copy(
                status = CaptureStatus.APPROVED,
                linkedTransactionId = txId,
                targetAccountId = accId,
                suggestedCategoryId = overrideCategoryId ?: item.suggestedCategoryId,
                merchant = overrideMerchant ?: item.merchant
            )
        )
        txId
    }

    suspend fun bulkApprove(captureIds: List<Long>): Int {
        var count = 0
        for (id in captureIds) {
            if (approveCapture(id) != null) count++
        }
        return count
    }

    suspend fun rejectCapture(captureId: Long) {
        captureDao.updateStatus(captureId, CaptureStatus.REJECTED)
    }

    suspend fun undoAutoAddedCapture(captureId: Long) = db.withTransaction {
        val item = captureDao.getCapturedById(captureId) ?: return@withTransaction
        item.linkedTransactionId?.let { txDao.deleteById(it) }
        captureDao.updateCaptured(item.copy(status = CaptureStatus.REJECTED, linkedTransactionId = null))
    }

    suspend fun linkCaptureToExistingTransaction(captureId: Long, existingTxId: Long) = db.withTransaction {
        val item = captureDao.getCapturedById(captureId) ?: return@withTransaction
        captureDao.updateCaptured(
            item.copy(
                status = CaptureStatus.IGNORED,
                linkedTransactionId = existingTxId,
                reason = "Linked to existing transaction #$existingTxId"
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
