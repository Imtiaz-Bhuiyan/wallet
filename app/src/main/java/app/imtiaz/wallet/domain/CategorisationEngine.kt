package app.imtiaz.wallet.domain

import app.imtiaz.wallet.core.database.entity.CategorisationRuleEntity
import app.imtiaz.wallet.core.model.RuleMatchType
import app.imtiaz.wallet.core.model.TransactionType

/**
 * Local priority-ordered rule engine (Section 10).
 * 100% offline, deterministic, and supports merchant patterns, amount bounds, package, account, and type.
 */
object CategorisationEngine {

    fun matchCategoryId(
        merchant: String,
        notes: String = "",
        amountMinor: Long,
        type: TransactionType,
        accountId: Long? = null,
        sourcePackage: String? = null,
        rules: List<CategorisationRuleEntity>
    ): Long? {
        val haystack = listOf(merchant.trim(), notes.trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .lowercase()
        val merchantLower = merchant.trim().lowercase()

        if (haystack.isBlank() && sourcePackage.isNullOrBlank()) return null

        val sorted = rules
            .filter { it.isEnabled }
            .sortedWith(compareBy<CategorisationRuleEntity> { it.priority }.thenBy { it.id })

        for (rule in sorted) {
            if (rule.transactionType != null && rule.transactionType != type) continue
            if (rule.accountId != null && accountId != null && rule.accountId != accountId) continue
            if (rule.sourcePackage != null && !rule.sourcePackage.equals(sourcePackage, ignoreCase = true)) continue
            if (rule.minAmountMinor != null && amountMinor < rule.minAmountMinor) continue
            if (rule.maxAmountMinor != null && amountMinor > rule.maxAmountMinor) continue

            val pattern = rule.pattern.trim().lowercase()
            if (pattern.isEmpty()) continue

            val matched = when (rule.matchType) {
                RuleMatchType.EXACT -> merchantLower == pattern
                RuleMatchType.STARTS_WITH -> merchantLower.startsWith(pattern)
                RuleMatchType.CONTAINS -> haystack.contains(pattern)
            }
            if (matched) return rule.categoryId
        }
        return null
    }
}
