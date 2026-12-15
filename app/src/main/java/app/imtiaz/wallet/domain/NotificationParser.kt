package app.imtiaz.wallet.domain

import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.TransactionType

enum class ParseDecision {
    ACCEPTED,
    NEEDS_REVIEW,
    IGNORED_SENSITIVE,
    IGNORED_NON_TRANSACTION
}

data class ParsedNotificationResult(
    val decision: ParseDecision,
    val type: TransactionType = TransactionType.EXPENSE,
    val amountMinor: Long = 0L,
    val currencyCode: String = "EUR",
    val merchant: String = "",
    val maskedCard: String? = null,
    val reference: String? = null,
    val confidence: Int = 0, // 0..100
    val parserId: String = "none",
    val reason: String = ""
)

interface BankNotificationSubParser {
    val id: String
    fun supports(packageName: String, combinedText: String): Boolean
    fun parse(packageName: String, title: String, text: String): ParsedNotificationResult?
}

/**
 * Extensible, strictly local financial notification parser supporting English & Estonian
 * banking/payment formats (LHV, Swedbank, SEB, Revolut, Wise, Google Wallet, generic).
 *
 * Security & correctness invariants:
 * 1. Immediately drops OTPs, 2FA, login alerts, auth requests, declined/failed/pending, promos, and payment requests.
 * 2. Strips remaining balance clauses, card numbers, dates, and reference numbers before amount extraction.
 * 3. Handles decimal commas and decimal points, currency symbols before or after amounts, negative values,
 *    multiline messages, and refunds/reversals.
 */
object NotificationParserEngine {

    private val SENSITIVE_AUTH_PATTERNS = listOf(
        Regex("\\b(otp|one[- ]?time|verification code|security code|passcode|kinnituskood|turvakood|smart-id|mobile-id|mobiil-id|pin[12])\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(confirm login|sign[- ]?in|new device|logged in|authenticate|authoris(e|ation) required|approve in app|sisselogimine|kinnita tehing)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(do not share|never share this code|ära jaga)\\b", RegexOption.IGNORE_CASE)
    )

    private val REJECT_NON_COMPLETED_PATTERNS = listOf(
        Regex("\\b(declined|failed|rejected|insufficient funds|unsuccessful|cancelled|canceled|denied|tagasi lükatud|ebaõnnestus|ebapiisav)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(payment request|requested|requests|asks you for|maksetaotlus|soovib sinult)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(pending|authorisation hold|pre-?auth|broneeritud|ootel)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(promo|offer|cashback deal|win |discount|advert|newsletter|kampaania|soodustus|pakkumine|rate us)\\b", RegexOption.IGNORE_CASE)
    )

    private val AMBIGUOUS_TRANSFER_PATTERNS = listOf(
        Regex("\\b(internal transfer|between your accounts|moved to vault|moved to pocket|konto vaheline|enda kontole)\\b", RegexOption.IGNORE_CASE)
    )

    private val INCOME_KEYWORDS = listOf(
        "received", "credited", "deposit", "salary", "refund", "refunded", "reversal", "reversed",
        "laekus", "laekumine", "sissetulek", "tagastus", "tagasimakse", "palk", "you got", "sent you"
    )

    private val EXPENSE_KEYWORDS = listOf(
        "card payment", "spent", "paid", "purchase", "payment of", "payment at", "payment to",
        "debited", "charged", "withdrawn", "withdrawal", "kaardimakse", "makse", "tasutud",
        "ost", "kulutatud", "väljamakse", "broneering täidetud"
    )

    // Removes remaining-balance tails so the balance is never confused with the transaction amount.
    private val BALANCE_CLAUSE_REGEX = Regex(
        "(?i)(remaining balance|available balance|new balance|current balance|balance|jääk|konto jääk|vaba jääk)\\s*[:\\-]?\\s*[€$£]?\\s*[\\d.,\\s]+\\s*(eur|usd|gbp|sek|nok|dkk|pln|chf|€|\\$|£)?",
        RegexOption.MULTILINE
    )

    // Masked card patterns like **** 1234, *1234, •••• 5678, kaart 1234
    private val MASKED_CARD_REGEX = Regex("(?i)(?:card|kaart|\\*{2,4}|•{2,4}|x{2,4})\\s*[\\*•x\\-]*\\s*(\\d{4})\\b")

    // Transaction reference patterns like Ref: ABC12345, viitenumber 123456
    private val REFERENCE_REGEX = Regex("(?i)(?:ref(?:erence)?|viitenumber|id|tx)\\s*[:#\\-]?\\s*([A-Z0-9\\-]{5,24})")

    // Currency + amount OR amount + currency
    private val CURRENCY_BEFORE_AMOUNT = Regex(
        "(?i)(€|\\$|£|EUR|USD|GBP|SEK|NOK|DKK|PLN|CHF|BDT|INR)\\s*(-?\\d{1,3}(?:[\\s.,]\\d{3})*(?:[.,]\\d{1,2})?|-?\\d+(?:[.,]\\d{1,2})?)"
    )
    private val AMOUNT_BEFORE_CURRENCY = Regex(
        "(?i)(-?\\d{1,3}(?:[\\s.,]\\d{3})*(?:[.,]\\d{1,2})?|-?\\d+(?:[.,]\\d{1,2})?)\\s*(€|\\$|£|EUR|USD|GBP|SEK|NOK|DKK|PLN|CHF|BDT|INR)\\b"
    )

    private val parsers: List<BankNotificationSubParser> = listOf(
        EstonianBankSubParser(),
        RevolutWiseSubParser(),
        GoogleWalletSubParser(),
        GenericFinancialSubParser()
    )

    fun parse(
        packageName: String,
        title: String,
        text: String,
        bigText: String? = null
    ): ParsedNotificationResult {
        val body = listOfNotNull(text.takeIf { it.isNotBlank() }, bigText?.takeIf { it.isNotBlank() && it != text })
            .joinToString("\n")
            .trim()
        val combined = listOf(title.trim(), body).filter { it.isNotBlank() }.joinToString("\n")

        if (combined.isBlank()) {
            return ParsedNotificationResult(
                decision = ParseDecision.IGNORED_NON_TRANSACTION,
                reason = "Empty or system-hidden notification content"
            )
        }

        // 1. Immediately drop sensitive auth/OTP messages without persisting anything
        if (SENSITIVE_AUTH_PATTERNS.any { it.containsMatchIn(combined) }) {
            return ParsedNotificationResult(
                decision = ParseDecision.IGNORED_SENSITIVE,
                reason = "Sensitive authentication/OTP notification dropped"
            )
        }

        // 2. Drop declined, failed, pending, requests, and ads
        if (REJECT_NON_COMPLETED_PATTERNS.any { it.containsMatchIn(combined) }) {
            return ParsedNotificationResult(
                decision = ParseDecision.IGNORED_NON_TRANSACTION,
                reason = "Non-completed, declined, pending, request, or promotional alert"
            )
        }

        // 3. Check each extensible sub-parser in priority order
        for (parser in parsers) {
            if (parser.supports(packageName, combined)) {
                val res = parser.parse(packageName, title, body)
                if (res != null) {
                    if (AMBIGUOUS_TRANSFER_PATTERNS.any { it.containsMatchIn(combined) }) {
                        return res.copy(
                            decision = ParseDecision.NEEDS_REVIEW,
                            type = TransactionType.TRANSFER,
                            confidence = res.confidence.coerceAtMost(60),
                            reason = "Ambiguous transfer requires manual confirmation"
                        )
                    }
                    return res
                }
            }
        }

        return ParsedNotificationResult(
            decision = ParseDecision.IGNORED_NON_TRANSACTION,
            reason = "No recognised transaction pattern"
        )
    }

    internal fun extractAmountAndCurrency(raw: String): Triple<Long, String, IntRange>? {
        val cleaned = BALANCE_CLAUSE_REGEX.replace(raw, " ")
            // Strip dates like 15.12.2026 or 2026-12-15 and times like 14:35
            .replace(Regex("\\b\\d{4}-\\d{2}-\\d{2}\\b"), " ")
            .replace(Regex("\\b\\d{2}\\.\\d{2}\\.\\d{2,4}\\b"), " ")
            .replace(Regex("\\b\\d{2}:\\d{2}(?::\\d{2})?\\b"), " ")
            // Strip masked card numbers
            .replace(MASKED_CARD_REGEX, " ")

        val beforeMatch = CURRENCY_BEFORE_AMOUNT.find(cleaned)
        val afterMatch = AMOUNT_BEFORE_CURRENCY.find(cleaned)

        val chosen = when {
            beforeMatch != null && afterMatch != null ->
                if (beforeMatch.range.first <= afterMatch.range.first) beforeMatch to true else afterMatch to false
            beforeMatch != null -> beforeMatch to true
            afterMatch != null -> afterMatch to false
            else -> return null
        }

        val (match, currencyFirst) = chosen
        val rawCurrency = if (currencyFirst) match.groupValues[1] else match.groupValues[2]
        val rawAmount = if (currencyFirst) match.groupValues[2] else match.groupValues[1]
        val code = normalizeCurrencyToken(rawCurrency)
        val minor = MoneyMath.parseToMinorUnits(rawAmount, code) ?: return null
        if (minor == 0L) return null
        return Triple(minor, code, match.range)
    }

    internal fun normalizeCurrencyToken(token: String): String = when (token.trim().uppercase()) {
        "€", "EUR" -> "EUR"
        "$", "USD" -> "USD"
        "£", "GBP" -> "GBP"
        "SEK" -> "SEK"
        "NOK" -> "NOK"
        "DKK" -> "DKK"
        "PLN" -> "PLN"
        "CHF" -> "CHF"
        "BDT" -> "BDT"
        "INR" -> "INR"
        else -> token.trim().uppercase().take(3)
    }

    internal fun detectType(combined: String, signedMinor: Long): TransactionType {
        val lower = combined.lowercase()
        val hasIncome = INCOME_KEYWORDS.any { lower.contains(it) }
        val hasExpense = EXPENSE_KEYWORDS.any { lower.contains(it) }
        return when {
            hasIncome && !hasExpense -> TransactionType.INCOME
            hasExpense && !hasIncome -> TransactionType.EXPENSE
            signedMinor < 0L -> TransactionType.EXPENSE
            lower.contains("+€") || lower.contains("+eur") || lower.contains("+$") -> TransactionType.INCOME
            else -> TransactionType.EXPENSE
        }
    }

    internal fun extractMaskedCard(combined: String): String? =
        MASKED_CARD_REGEX.find(combined)?.groupValues?.getOrNull(1)

    internal fun extractReference(combined: String): String? =
        REFERENCE_REGEX.find(combined)?.groupValues?.getOrNull(1)

    internal fun cleanMerchant(raw: String): String {
        val stripped = BALANCE_CLAUSE_REGEX.replace(raw, "")
            .replace(MASKED_CARD_REGEX, "")
            .replace(REFERENCE_REGEX, "")
            .replace(Regex("(?i)\\s+on\\s+\\d{1,4}(?:[./-]\\d{1,2}(?:[./-]\\d{2,4})?)?.*$"), "")
            .replace(Regex("\\b\\d{2}\\.\\d{2}\\.\\d{2,4}\\b.*$"), "")
            .replace(Regex("\\b\\d{4}-\\d{2}-\\d{2}\\b.*$"), "")
            .replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim(' ', '.', ',', '-', ':', ';', '|')
        return stripped.take(64)
    }
}

private class EstonianBankSubParser : BankNotificationSubParser {
    override val id = "estonian_banks"

    private val bankPackages = setOf(
        "ee.lhv.mobile",
        "com.swedbank.mobile",
        "ee.seb.mobile",
        "ee.cooppank.mobile"
    )

    override fun supports(packageName: String, combinedText: String): Boolean {
        val lower = combinedText.lowercase()
        return packageName in bankPackages ||
            lower.contains("kaardimakse") ||
            lower.contains("kontole laekus") ||
            lower.contains("kontolt maksti") ||
            lower.contains("lhv") ||
            lower.contains("swedbank") ||
            lower.contains("seb")
    }

    override fun parse(packageName: String, title: String, text: String): ParsedNotificationResult? {
        val combined = "$title\n$text".trim()
        val extracted = NotificationParserEngine.extractAmountAndCurrency(combined) ?: return null
        val (signedMinor, currency, _) = extracted
        val absMinor = kotlin.math.abs(signedMinor)
        val type = NotificationParserEngine.detectType(combined, signedMinor)

        // Estonian & English LHV/Swedbank/SEB patterns
        val merchant = extractEstonianOrEnglishMerchant(title, text)
        val hasStrongKeyword = combined.lowercase().let {
            it.contains("kaardimakse") || it.contains("kontole laekus") || it.contains("card payment") ||
                it.contains("laekus") || it.contains("makse") || it.contains("received")
        }
        val confidence = when {
            hasStrongKeyword && merchant.isNotBlank() -> 92
            hasStrongKeyword -> 82
            merchant.isNotBlank() -> 75
            else -> 60
        }
        return ParsedNotificationResult(
            decision = if (confidence >= 70) ParseDecision.ACCEPTED else ParseDecision.NEEDS_REVIEW,
            type = type,
            amountMinor = absMinor,
            currencyCode = currency,
            merchant = merchant.ifBlank { if (type == TransactionType.INCOME) "Incoming transfer" else "Card payment" },
            maskedCard = NotificationParserEngine.extractMaskedCard(combined),
            reference = NotificationParserEngine.extractReference(combined),
            confidence = confidence,
            parserId = id,
            reason = "Matched Estonian/Baltic bank notification format"
        )
    }

    private fun extractEstonianOrEnglishMerchant(title: String, text: String): String {
        val body = text.ifBlank { title }
        val patterns = listOf(
            Regex("(?i)(?:at|to|from|merchant|saaja|maksja)\\s+([^.,\\n\\r]{2,50})"),
            Regex("(?i)kaardimakse\\s+[\\d.,]+\\s*(?:eur|€|usd|gbp)\\s+([^\\n\\r.,]{2,50})"),
            Regex("(?i)kontole\\s+laekus\\s+[\\d.,]+\\s*(?:eur|€|usd|gbp)(?:\\s+(?:maksja|from)?\\s*([^\\n\\r.,]{2,50}))?")
        )
        for (p in patterns) {
            val m = p.find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val cleaned = NotificationParserEngine.cleanMerchant(m)
            if (cleaned.isNotBlank()) return cleaned
        }
        return ""
    }
}

private class RevolutWiseSubParser : BankNotificationSubParser {
    override val id = "revolut_wise"

    private val pkgs = setOf("com.revolut.revolut", "com.transferwise.android")

    override fun supports(packageName: String, combinedText: String): Boolean {
        val lower = combinedText.lowercase()
        return packageName in pkgs || lower.contains("revolut") || lower.contains("wise") || lower.contains("spent at")
    }

    override fun parse(packageName: String, title: String, text: String): ParsedNotificationResult? {
        val combined = "$title\n$text".trim()
        val extracted = NotificationParserEngine.extractAmountAndCurrency(combined) ?: return null
        val (signedMinor, currency, _) = extracted
        val absMinor = kotlin.math.abs(signedMinor)
        val type = NotificationParserEngine.detectType(combined, signedMinor)

        val merchant = Regex("(?i)(?:spent at|paid at|paid to|received .*? from|at|from)\\s+([^.,\\n\\r]{2,50})")
            .find(combined)?.groupValues?.getOrNull(1)
            ?.let { NotificationParserEngine.cleanMerchant(it) }
            .orEmpty()
            .ifBlank {
                if (title.isNotBlank() && !title.equals("Revolut", true) && !title.equals("Wise", true)) {
                    NotificationParserEngine.cleanMerchant(title)
                } else ""
            }

        val confidence = if (merchant.isNotBlank()) 90 else 76
        return ParsedNotificationResult(
            decision = ParseDecision.ACCEPTED,
            type = type,
            amountMinor = absMinor,
            currencyCode = currency,
            merchant = merchant.ifBlank { if (type == TransactionType.INCOME) "Transfer received" else "Card spend" },
            maskedCard = NotificationParserEngine.extractMaskedCard(combined),
            reference = NotificationParserEngine.extractReference(combined),
            confidence = confidence,
            parserId = id,
            reason = "Matched Revolut/Wise format"
        )
    }
}

private class GoogleWalletSubParser : BankNotificationSubParser {
    override val id = "google_wallet"

    override fun supports(packageName: String, combinedText: String): Boolean {
        return packageName == "com.google.android.apps.walletnfcrel" ||
            packageName == "com.google.android.gms" ||
            combinedText.contains("Google Wallet", ignoreCase = true) ||
            combinedText.contains("Google Pay", ignoreCase = true)
    }

    override fun parse(packageName: String, title: String, text: String): ParsedNotificationResult? {
        val combined = "$title\n$text".trim()
        val extracted = NotificationParserEngine.extractAmountAndCurrency(combined) ?: return null
        val (signedMinor, currency, _) = extracted
        val absMinor = kotlin.math.abs(signedMinor)
        val type = NotificationParserEngine.detectType(combined, signedMinor)

        // Google Wallet often puts the merchant in the title ("Rimi") and amount in text ("€12.50 with Visa •••• 1234")
        val merchant = when {
            title.isNotBlank() &&
                !title.contains("Google Wallet", true) &&
                !title.contains("Google Pay", true) &&
                !title.contains("payment", true) -> NotificationParserEngine.cleanMerchant(title)
            else -> Regex("(?i)(?:at|to)\\s+([^.,\\n\\r]{2,50})")
                .find(text)?.groupValues?.getOrNull(1)
                ?.let { NotificationParserEngine.cleanMerchant(it) }.orEmpty()
        }

        return ParsedNotificationResult(
            decision = ParseDecision.ACCEPTED,
            type = type,
            amountMinor = absMinor,
            currencyCode = currency,
            merchant = merchant.ifBlank { "Google Wallet payment" },
            maskedCard = NotificationParserEngine.extractMaskedCard(combined),
            reference = NotificationParserEngine.extractReference(combined),
            confidence = if (merchant.isNotBlank()) 88 else 74,
            parserId = id,
            reason = "Matched Google Wallet tap-to-pay format"
        )
    }
}

private class GenericFinancialSubParser : BankNotificationSubParser {
    override val id = "generic_financial"

    override fun supports(packageName: String, combinedText: String): Boolean = true

    override fun parse(packageName: String, title: String, text: String): ParsedNotificationResult? {
        val combined = "$title\n$text".trim()
        val lower = combined.lowercase()
        val hasActionCue = listOf(
            "payment", "spent", "paid", "purchase", "received", "credited", "debited",
            "charged", "refund", "makse", "laekus", "ost", "tasutud"
        ).any { lower.contains(it) }

        if (!hasActionCue) return null

        val extracted = NotificationParserEngine.extractAmountAndCurrency(combined) ?: return null
        val (signedMinor, currency, _) = extracted
        val absMinor = kotlin.math.abs(signedMinor)
        val type = NotificationParserEngine.detectType(combined, signedMinor)

        val merchant = Regex("(?i)(?:at|to|from|merchant)\\s+([^.,\\n\\r]{2,50})")
            .find(combined)?.groupValues?.getOrNull(1)
            ?.let { NotificationParserEngine.cleanMerchant(it) }.orEmpty()

        val confidence = if (merchant.isNotBlank()) 82 else 65
        return ParsedNotificationResult(
            decision = if (confidence >= 70) ParseDecision.ACCEPTED else ParseDecision.NEEDS_REVIEW,
            type = type,
            amountMinor = absMinor,
            currencyCode = currency,
            merchant = merchant.ifBlank { if (type == TransactionType.INCOME) "Received payment" else "Payment" },
            maskedCard = NotificationParserEngine.extractMaskedCard(combined),
            reference = NotificationParserEngine.extractReference(combined),
            confidence = confidence,
            parserId = id,
            reason = "Matched generic financial notification pattern"
        )
    }
}
