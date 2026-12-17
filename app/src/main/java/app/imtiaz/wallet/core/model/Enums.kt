package app.imtiaz.wallet.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class TransactionType {
    EXPENSE,
    INCOME,
    TRANSFER,
    ADJUSTMENT
}

@Serializable
enum class AccountType(val label: String, val defaultIcon: String) {
    CASH("Cash", "cash"),
    BANK("Bank account", "bank"),
    DEBIT_CARD("Debit card", "card"),
    CREDIT_CARD("Credit card", "credit_card"),
    SAVINGS("Savings", "savings"),
    DIGITAL_WALLET("Digital wallet", "wallet"),
    INVESTMENT("Investment", "investment"),
    CUSTOM("Custom", "star")
}

@Serializable
enum class PaymentMethod(val label: String) {
    CARD("Card"),
    CASH("Cash"),
    BANK_TRANSFER("Bank transfer"),
    MOBILE_PAY("Mobile pay"),
    DIRECT_DEBIT("Direct debit"),
    OTHER("Other");

    companion object {
        fun fromRaw(raw: String?): PaymentMethod {
            val v = raw?.trim()?.lowercase().orEmpty()
            return when {
                v.contains("cash") || v.contains("sularaha") -> CASH
                v.contains("card") || v.contains("kaart") || v.contains("debit") || v.contains("credit") -> CARD
                v.contains("google") || v.contains("apple") || v.contains("mobile") || v.contains("tap") -> MOBILE_PAY
                v.contains("direct") || v.contains("standing") || v.contains("sepa") -> DIRECT_DEBIT
                v.contains("transfer") || v.contains("ülekanne") || v.contains("bank") -> BANK_TRANSFER
                else -> OTHER
            }
        }
    }
}

@Serializable
enum class BudgetPeriod(val label: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    YEARLY("Yearly"),
    CUSTOM("Custom")
}

@Serializable
enum class RecurrenceFrequency(val label: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    BIWEEKLY("Every 2 weeks"),
    MONTHLY("Monthly"),
    QUARTERLY("Quarterly"),
    YEARLY("Yearly"),
    CUSTOM_DAYS("Custom days")
}

@Serializable
enum class CaptureMode(val label: String) {
    DISABLED("Disabled"),
    REVIEW("Review before adding"),
    AUTO_ALL("Auto-add recognised"),
    AUTO_HIGH_CONFIDENCE("Auto-add high confidence")
}

@Serializable
enum class CaptureStatus(val label: String) {
    PENDING("Pending"),
    AUTO_ADDED("Auto-added"),
    DUPLICATE("Possible duplicate"),
    NEEDS_CLARIFICATION("Needs review"),
    IGNORED("Ignored"),
    APPROVED("Approved"),
    REJECTED("Rejected")
}

@Serializable
enum class RuleMatchType(val label: String) {
    CONTAINS("Contains"),
    EXACT("Exact match"),
    STARTS_WITH("Begins with")
}

@Serializable
enum class ThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    AMOLED("AMOLED Black"),
    SYSTEM("Follow system")
}

@Serializable
enum class AccentPreset(val label: String, val darkHex: Long, val lightHex: Long) {
    LIME("Acid Lime", 0xFFD2F86A, 0xFFC7EF59),
    LAVENDER("Electric Lavender", 0xFFBCA7FF, 0xFFDCD1FF),
    MINT("Fresh Mint", 0xFF68E5A1, 0xFF7BE3A9),
    YELLOW("Solar Yellow", 0xFFFFD66B, 0xFFFFD66B),
    BLUE("Signal Blue", 0xFF83B9FF, 0xFFA2C9FF),
    CORAL("Warm Coral", 0xFFFF856F, 0xFFFF9C8A)
}

@Serializable
enum class DensityMode(val label: String) {
    COMFORTABLE("Comfortable"),
    COMPACT("Compact")
}

@Serializable
enum class AppIconChoice(val label: String, val aliasName: String?) {
    DEFAULT("Electric Lime", null),
    LIME("Noir Lime", "app.imtiaz.wallet.MainActivityLime"),
    LAVENDER("Lavender", "app.imtiaz.wallet.MainActivityLavender"),
    MONO("Paper Mono", "app.imtiaz.wallet.MainActivityMono")
}

@Serializable
enum class DashboardSection(val label: String) {
    BALANCE_CARD("Balance & Accounts"),
    QUICK_ACTIONS("Quick Actions"),
    BENTO_SUMMARY("Financial Summary"),
    RECENT_ACTIVITY("Recent Activity"),
    INSIGHTS("Spending Insights"),
    UPCOMING_BILLS("Upcoming Bills")
}

@Serializable
enum class ReleaseChannel(val label: String) {
    STABLE("Stable"),
    BETA("Beta")
}

@Serializable
enum class UpdateCheckInterval(val label: String, val hours: Long) {
    DISABLED("Disabled", 0L),
    DAILY("Daily", 24L),
    WEEKLY("Weekly", 168L)
}

@Serializable
enum class BackupSchedule(val label: String, val hours: Long) {
    OFF("Manual only", 0L),
    DAILY("Daily", 24L),
    WEEKLY("Weekly", 168L),
    MONTHLY("Monthly", 720L)
}

@Serializable
enum class CurrencySymbolPosition(val label: String) {
    BEFORE("Before (€12.50)"),
    AFTER("After (12.50 €)")
}

@Serializable
enum class DecimalSeparatorChoice(val label: String, val char: Char) {
    DOT("Dot (12.50)", '.'),
    COMMA("Comma (12,50)", ',')
}

@Serializable
enum class AnimationIntensity(val label: String, val scale: Float) {
    FULL("Expressive", 1f),
    REDUCED("Subtle", 0.5f),
    OFF("Off", 0f)
}

@Serializable
enum class DebtDirection(val label: String) {
    LENT("Lent to"),
    BORROWED("Borrowed from")
}

@Serializable
enum class CloudSyncMode(val label: String) {
    MANUAL("Manual only"),
    WIFI_ONLY("Auto on Wi-Fi"),
    ANY_NETWORK("Auto on any network")
}
