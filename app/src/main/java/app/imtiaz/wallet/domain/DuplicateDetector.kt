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
 * Multi-signal duplicate prevention engine (Section 9 & 15):
 * - Same notification key (Android notification update)
 * - Same external transaction reference
 * - Cross-app match (e.g. bank app + Google Wallet within 10 minutes for same amount & currency)
 * - Existing manual or recurring transaction match within time window
 * - Distinguishes repeated notification updates from legitimate identical purchases (e.g., two separate coffees hours apart)
 */
object DuplicateDetector {

    private const val EXACT_UPDATE_WINDOW_MS = 2 * 60 * 1000L       // 2 minutes
    private const val CROSS_APP_WINDOW_MS = 10 * 60 * 1000L         // 10 minutes (Bank + Google Wallet)
    private const val MANUAL_MATCH_WINDOW_MS = 60 * 60 * 1000L      // 60 minutes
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
        // 1. Exact notification key update within 24 hours
        val keyMatch = recentCaptures.firstOrNull {
            it.notificationKey == notificationKey &&
                it.amountMinor == amountMinor &&
                abs(timestampEpochMs - it.timestampEpochMs) <= 24 * 60 * 60 * 1000L
        }
        if (keyMatch != null) {
            return DuplicateAssessment(
                verdict = DuplicateVerdict.DEFINITE_DUPLICATE,
                matchedTransactionId = keyMatch.linkedTransactionId,
                reason = "Duplicate update for an already processed notification key"
            )
        }

        // 2. Exact external reference match
        if (!reference.isNullOrBlank()) {
            val refMatch = existingTransactions.firstOrNull {
                it.externalReference.equals(reference, ignoreCase = true)
            }
            if (refMatch != null) {
                return DuplicateAssessment(
                    verdict = DuplicateVerdict.DEFINITE_DUPLICATE,
                    matchedTransactionId = refMatch.id,
                    reason = "Matches existing transaction reference $reference"
                )
            }
        }

        val normMerchant = normalizeMerchant(merchant)

        // 3. Cross-app notification match (e.g. LHV + Google Wallet for the same tap)
        val crossAppCapture = recentCaptures.firstOrNull { prev ->
            prev.packageName != packageName &&
                prev.amountMinor == amountMinor &&
                prev.currencyCode.equals(currencyCode, ignoreCase = true) &&
                prev.parsedType == type &&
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

        // 4. Same-app rapid re-post within 2 minutes with same amount & merchant
        val rapidSameApp = recentCaptures.firstOrNull { prev ->
            prev.packageName == packageName &&
                prev.amountMinor == amountMinor &&
                prev.currencyCode.equals(currencyCode, ignoreCase = true) &&
                prev.parsedType == type &&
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

        // 5. Existing recurring or manual transaction match
        for (tx in existingTransactions) {
            if (tx.amountMinor != amountMinor || !tx.currencyCode.equals(currencyCode, ignoreCase = true)) continue
            if (tx.type != type) continue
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

            // Manual transaction within 60 minutes on same account or similar merchant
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
