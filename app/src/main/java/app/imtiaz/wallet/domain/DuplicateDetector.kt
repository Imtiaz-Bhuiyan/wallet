package app.imtiaz.wallet.domain

import app.imtiaz.wallet.core.database.entity.CapturedNotificationEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.core.security.WalletCrypto
import kotlin.math.abs

enum class DuplicateVerdict {
    UNIQUE,
    DEFINITE_DUPLICATE,
    POSSIBLE_DUPLICATE
}

data class DuplicateAssessment(
    val verdict: DuplicateVerdict,
    val matchedTransactionId: Long? = null,
    val reason: String = ""
)

/**
 * Multi-signal duplicate prevention engine (Wallet 3.0 hardened):
 * - Exact external transaction reference match -> DEFINITE_DUPLICATE (even across restarts).
 * - Conflicting non-blank external references -> distinct evidence! Never suppresses a genuine
 *   second purchase even if Android reused the same notificationKey and amount.
 * - Cross-app match (e.g., bank app + Google Wallet within 10 minutes) -> POSSIBLE_DUPLICATE.
 * - Recurring + captured payment overlap in both arrival orders -> POSSIBLE_DUPLICATE.
 * - Uncertain same-amount repeats -> POSSIBLE_DUPLICATE for review instead of silent discard.
 */
object DuplicateDetector {

    private const val EXACT_UPDATE_WINDOW_MS = 2 * 60 * 1000L          // 2 minutes
    private const val CROSS_APP_WINDOW_MS = 10 * 60 * 1000L            // 10 minutes (Bank + Google Wallet)
    private const val MANUAL_MATCH_WINDOW_MS = 60 * 60 * 1000L         // 60 minutes
    private const val RECURRING_MATCH_WINDOW_MS = 36 * 60 * 60 * 1000L // 36 hours for recurring match

    fun fingerprint(
        amountMinor: Long,
        currencyCode: String,
        merchant: String,
        type: TransactionType,
        bucketMinutes: Long
    ): String {
        val raw = "${type.name}|$amountMinor|${currencyCode.uppercase()}|${normalizeMerchant(merchant)}|$bucketMinutes"
        return WalletCrypto.sha256Hex(raw.toByteArray(Charsets.UTF_8)).take(24)
    }

    private fun hasConflictingReferences(refA: String?, refB: String?): Boolean {
        val a = refA?.trim().orEmpty()
        val b = refB?.trim().orEmpty()
        return a.isNotEmpty() && b.isNotEmpty() && !a.equals(b, ignoreCase = true)
    }

    fun assess(
        notificationKey: String,
        packageName: String,
        type: TransactionType,
        amountMinor: Long,
        currencyCode: String,
        merchant: String,
        timestampEpochMs: Long,
        reference: String?,
        targetAccountId: Long?,
        recentCaptures: List<CapturedNotificationEntity>,
        existingTransactions: List<TransactionEntity>
    ): DuplicateAssessment {
        val cleanRef = reference?.trim()?.takeIf { it.isNotBlank() }

        // 1. Exact external reference match against existing transactions OR recent captures
        if (cleanRef != null) {
            val txRefMatch = existingTransactions.firstOrNull {
                it.externalReference.equals(cleanRef, ignoreCase = true)
            }
            if (txRefMatch != null) {
                return DuplicateAssessment(
                    verdict = DuplicateVerdict.DEFINITE_DUPLICATE,
                    matchedTransactionId = txRefMatch.id,
                    reason = "Matches existing transaction reference $cleanRef"
                )
            }
            val capRefMatch = recentCaptures.firstOrNull {
                it.reference.equals(cleanRef, ignoreCase = true)
            }
            if (capRefMatch != null) {
                return DuplicateAssessment(
                    verdict = DuplicateVerdict.DEFINITE_DUPLICATE,
                    matchedTransactionId = capRefMatch.linkedTransactionId,
                    reason = "Matches previously captured notification reference $cleanRef"
                )
            }
        }

        val normMerchant = normalizeMerchant(merchant)

        // 2. Notification key replay — ONLY if references do NOT conflict!
        //    Distinct verified references on a reused Android notification key represent distinct purchases.
        val keyMatch = recentCaptures.firstOrNull { prev ->
            prev.notificationKey == notificationKey &&
                prev.packageName == packageName &&
                prev.amountMinor == amountMinor &&
                prev.currencyCode.equals(currencyCode, ignoreCase = true) &&
                prev.parsedType == type &&
                !hasConflictingReferences(cleanRef, prev.reference) &&
                abs(timestampEpochMs - prev.timestampEpochMs) <= 24 * 60 * 60 * 1000L
        }
        if (keyMatch != null) {
            val sameMerchant = normMerchant == normalizeMerchant(keyMatch.merchant) ||
                merchantsSimilar(normMerchant, normalizeMerchant(keyMatch.merchant))
            val withinImmediateWindow = abs(timestampEpochMs - keyMatch.timestampEpochMs) <= EXACT_UPDATE_WINDOW_MS
            return if (sameMerchant && (withinImmediateWindow || keyMatch.timestampEpochMs == timestampEpochMs)) {
                DuplicateAssessment(
                    verdict = DuplicateVerdict.DEFINITE_DUPLICATE,
                    matchedTransactionId = keyMatch.linkedTransactionId,
                    reason = "Duplicate update for an already processed notification key"
                )
            } else {
                // Reused Android notification key with later timestamp or different merchant -> send to review, never silently drop
                DuplicateAssessment(
                    verdict = DuplicateVerdict.POSSIBLE_DUPLICATE,
                    matchedTransactionId = keyMatch.linkedTransactionId,
                    reason = "Reused notification key for matching amount; verify whether this is a separate purchase"
                )
            }
        }

        // 3. Cross-app notification match (e.g. LHV + Google Wallet for the same tap)
        val crossAppCapture = recentCaptures.firstOrNull { prev ->
            prev.packageName != packageName &&
                prev.amountMinor == amountMinor &&
                prev.currencyCode.equals(currencyCode, ignoreCase = true) &&
                prev.parsedType == type &&
                !hasConflictingReferences(cleanRef, prev.reference) &&
                abs(timestampEpochMs - prev.timestampEpochMs) <= CROSS_APP_WINDOW_MS &&
                (merchantsSimilar(normMerchant, normalizeMerchant(prev.merchant)) ||
                    (isWalletApp(packageName) || isWalletApp(prev.packageName)))
        }
        if (crossAppCapture != null) {
            return DuplicateAssessment(
                verdict = DuplicateVerdict.POSSIBLE_DUPLICATE,
                matchedTransactionId = crossAppCapture.linkedTransactionId,
                reason = "Matches a recent notification from ${crossAppCapture.packageName} (bank + Google Wallet overlap)"
            )
        }

        // 4. Same-app rapid re-post within 2 minutes (only if references do NOT conflict)
        val rapidSameApp = recentCaptures.firstOrNull { prev ->
            prev.packageName == packageName &&
                prev.amountMinor == amountMinor &&
                prev.currencyCode.equals(currencyCode, ignoreCase = true) &&
                prev.parsedType == type &&
                !hasConflictingReferences(cleanRef, prev.reference) &&
                abs(timestampEpochMs - prev.timestampEpochMs) <= EXACT_UPDATE_WINDOW_MS &&
                merchantsSimilar(normMerchant, normalizeMerchant(prev.merchant))
        }
        if (rapidSameApp != null) {
            return DuplicateAssessment(
                verdict = DuplicateVerdict.DEFINITE_DUPLICATE,
                matchedTransactionId = rapidSameApp.linkedTransactionId,
                reason = "Repeated identical notification within 2 minutes"
            )
        }

        // 5. Existing recurring or manual transaction match (only if references do NOT conflict)
        for (tx in existingTransactions) {
            if (tx.amountMinor != amountMinor || !tx.currencyCode.equals(currencyCode, ignoreCase = true)) continue
            if (tx.type != type) continue
            if (hasConflictingReferences(cleanRef, tx.externalReference)) continue
            val diff = abs(timestampEpochMs - tx.timestampEpochMs)

            // Recurring rule already auto-posted this payment
            if (tx.recurringRuleId != null && diff <= RECURRING_MATCH_WINDOW_MS &&
                (merchantsSimilar(normMerchant, normalizeMerchant(tx.merchant)) ||
                    (targetAccountId != null && tx.accountId == targetAccountId))
            ) {
                return DuplicateAssessment(
                    verdict = DuplicateVerdict.POSSIBLE_DUPLICATE,
                    matchedTransactionId = tx.id,
                    reason = "Matches an already posted recurring payment (${tx.merchant.ifBlank { "Scheduled" }})"
                )
            }

            // Existing transaction within 60 minutes on same account or similar merchant
            if (diff <= MANUAL_MATCH_WINDOW_MS &&
                (merchantsSimilar(normMerchant, normalizeMerchant(tx.merchant)) ||
                    (targetAccountId != null && tx.accountId == targetAccountId))
            ) {
                return DuplicateAssessment(
                    verdict = DuplicateVerdict.POSSIBLE_DUPLICATE,
                    matchedTransactionId = tx.id,
                    reason = "Matches an existing transaction recorded within 1 hour"
                )
            }
        }

        return DuplicateAssessment(DuplicateVerdict.UNIQUE)
    }

    fun normalizeMerchant(name: String): String =
        name.lowercase()
            .replace(Regex("[^a-z0-9äöüõ]+"), " ")
            .replace(Regex("\\b(ou|oü|as|ltd|inc|gmbh|tallinn|estonia|ee|eu)\\b"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun merchantsSimilar(a: String, b: String): Boolean {
        if (a.isBlank() || b.isBlank()) return false
        if (a == b) return true
        if (a.length >= 4 && b.contains(a)) return true
        if (b.length >= 4 && a.contains(b)) return true
        val wordsA = a.split(" ").filter { it.length >= 3 }.toSet()
        val wordsB = b.split(" ").filter { it.length >= 3 }.toSet()
        return wordsA.isNotEmpty() && wordsA.intersect(wordsB).isNotEmpty()
    }

    private fun isWalletApp(pkg: String): Boolean =
        pkg == "com.google.android.apps.walletnfcrel" || pkg == "com.google.android.gms"
}
