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
 * Verified Play Store package IDs & legacy/companion aliases for Estonian & European banking/payment apps.
 *
 * Keeps Auto Capture working even if a user previously approved an older package alias
 * (e.g. `ee.lhv.mobile` -> `ee.lhv.app`) or receives Google Wallet tap-to-pay alerts
 * delivered through Google Play Services (`com.google.android.gms`).
 */
object BankPackageRegistry {
    const val GOOGLE_WALLET_PACKAGE = "com.google.android.apps.walletnfcrel"
    const val GOOGLE_PLAY_SERVICES_PACKAGE = "com.google.android.gms"

    val KNOWN_BANK_LABELS: Map<String, String> = linkedMapOf(
        "ee.lhv.app" to "LHV",
        "ee.lhv.mobile" to "LHV",
        "ee.swedbank.bank" to "Swedbank",
        "com.swedbank.mobile" to "Swedbank",
        "com.seb.estonia.mobile.android" to "SEB",
        "ee.seb.mobiilipank" to "SEB",
        "ee.seb.mobile" to "SEB",
        "ee.cooppank.mobilebank" to "Coop Pank",
        "ee.cooppank.mobile" to "Coop Pank",
        "ee.luminor.mobile" to "Luminor",
        "com.luminor.mobile" to "Luminor",
        "com.revolut.revolut" to "Revolut",
        "com.transferwise.android" to "Wise",
        GOOGLE_WALLET_PACKAGE to "Google Wallet",
        "com.samsung.android.spay" to "Samsung Wallet",
        "com.paypal.android.p2pmobile" to "PayPal",
        "de.number26.android" to "N26",
        "app.imtiaz.testbanknotifier" to "Synthetic Bank Notifier (QA)"
    )

    private val ALIAS_GROUPS: List<Set<String>> = listOf(
        setOf("ee.lhv.app", "ee.lhv.mobile"),
        setOf("ee.swedbank.bank", "com.swedbank.mobile"),
        setOf("com.seb.estonia.mobile.android", "ee.seb.mobiilipank", "ee.seb.mobile"),
        setOf("ee.cooppank.mobilebank", "ee.cooppank.mobile"),
        setOf("ee.luminor.mobile", "com.luminor.mobile")
    )

    fun equivalentPackages(packageName: String): Set<String> {
        val normalized = packageName.trim()
        val group = ALIAS_GROUPS.firstOrNull { normalized in it }
        return group ?: setOf(normalized)
    }

    fun isKnownBankPackage(packageName: String): Boolean = packageName in KNOWN_BANK_LABELS

    fun primaryLabel(packageName: String): String? = KNOWN_BANK_LABELS[packageName]
}

/**
 * Extensible, strictly local financial notification parser supporting English & Estonian
 * banking/payment formats (LHV, Swedbank, SEB, Coop Pank, Revolut, Wise, Google Wallet, generic).
 *
 * Security & correctness invariants:
 * 1. Immediately drops OTPs, 2FA, login alerts, auth requests, declined/failed/pending, promos, and payment requests.
 * 2. Strips remaining balance clauses, card numbers, dates, and reference numbers before amount extraction.
 * 3. Handles decimal commas and decimal points, Unicode non-breaking spaces / minus signs,
 *    currency symbols before or after amounts (`€12.50`, `-€12.50`, `12,50 €`, `12.50 EUR`),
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

    private val GMS_NON_PAYMENT_PATTERNS = listOf(
        Regex("\\b(play protect|google one|storage|backup|find my device|update available|security alert|account recovery|verification|password)\\b", RegexOption.IGNORE_CASE)
    )

    private val AMBIGUOUS_TRANSFER_PATTERNS = listOf(
        Regex("\\b(internal transfer|between your accounts|moved to vault|moved to pocket|konto vaheline|enda kontole)\\b", RegexOption.IGNORE_CASE)
    )

    private val INCOME_KEYWORDS = listOf(
        "received", "credited", "deposit", "salary", "refund", "refunded", "reversal", "reversed",
        "laekus", "laekumine", "sissetulek", "tagastus", "tagasimakse", "palk", "you got", "sent you",
        "krediteeriti", "kontole kanti"
    )

    private val EXPENSE_KEYWORDS = listOf(
        "card payment", "spent", "paid", "purchase", "payment of", "payment at", "payment to",
        "debited", "charged", "withdrawn", "withdrawal", "kaardimakse", "makse", "tasutud",
        "ost", "ostukorraldus", "kulutatud", "väljamakse", "broneering täidetud",
        "maha arvatud", "debiteeriti", "kaarditehing", "maksekaardiga"
    )

    // Removes remaining-balance tails so the balance is never confused with the transaction amount.
    private val BALANCE_CLAUSE_REGEX = Regex(
        "(?i)(remaining balance|available balance|new balance|current balance|balance|jääk|konto jääk|vaba jääk)\\s*[:\\-]?\\s*[€$£]?\\s*[\\d.,\\s]+\\s*(?:€|\\$|£|(?:eur|usd|gbp|sek|nok|dkk|pln|chf|bdt|inr)(?![A-Za-z]))?",
        RegexOption.MULTILINE
    )

    // Masked card patterns like **** 1234, *1234, •••• 5678, kaart 1234, Visa 1234, Mastercard 5678
    private val MASKED_CARD_REGEX = Regex("(?i)(?:card|kaart|visa|mastercard|maestro|debit|credit|\\*{2,4}|•{2,4}|x{2,4})\\s*[\\*•x\\-]*\\s*(\\d{4})\\b")

    // Transaction reference patterns like Ref: ABC12345, viitenumber 123456
    private val REFERENCE_REGEX = Regex("(?i)(?:ref(?:erence)?|viitenumber|id|tx)\\s*[:#\\-]?\\s*([A-Z0-9\\-]{5,24})")

    // Currency BEFORE amount: supports `€12.50`, `-€12.50`, `+€250.00`, `EUR 12.50`, `EUR -12,50`
    private val CURRENCY_BEFORE_AMOUNT = Regex(
        "(?i)([+-])?\\s*(€|\\$|£|(?:EUR|USD|GBP|SEK|NOK|DKK|PLN|CHF|BDT|INR)(?![A-Za-z]))\\s*([+-])?\\s*(\\d{1,3}(?:[\\s.,]\\d{3})*(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?)"
    )

    // Amount BEFORE currency: supports `12,50 €`, `12.50€`, `-12,50 €`, `8,45 EUR`, `+250,00 EUR`
    // Note: intentionally avoids `\b` after non-word symbols (`€`, `$`, `£`), which broke European `12,50 €` alerts.
    private val AMOUNT_BEFORE_CURRENCY = Regex(
        "(?i)([+-])?\\s*(\\d{1,3}(?:[\\s.,]\\d{3})*(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?)\\s*(€|\\$|£|(?:EUR|USD|GBP|SEK|NOK|DKK|PLN|CHF|BDT|INR)(?![A-Za-z]))"
    )

    private val parsers: List<BankNotificationSubParser> = listOf(
        EstonianBankSubParser(),
        RevolutWiseSubParser(),
        GoogleWalletSubParser(),
        GenericFinancialSubParser()
    )

    internal data class ExtractedAmount(
        val signedMinor: Long,
        val currencyCode: String,
        val range: IntRange,
        val hasExplicitPlus: Boolean,
        val hasExplicitMinus: Boolean
    )

    /** Normalizes Unicode non-breaking spaces and Unicode minus signs emitted by European banks & Android formatters. */
    internal fun normalizeText(raw: String): String = raw
        .replace('\u00A0', ' ')
        .replace('\u202F', ' ')
        .replace('\u2009', ' ')
        .replace('\u2007', ' ')
        .replace('\u2212', '-')
        .replace('\u2013', '-')
        .replace('\u2014', '-')

    fun isLikelyGmsWalletNotification(title: String, text: String, bigText: String? = null): Boolean {
        val combined = normalizeText(
            listOfNotNull(title.takeIf { it.isNotBlank() }, text.takeIf { it.isNotBlank() }, bigText?.takeIf { it.isNotBlank() })
                .joinToString("\n")
        )
        if (combined.isBlank()) return false
        if (SENSITIVE_AUTH_PATTERNS.any { it.containsMatchIn(combined) }) return false
        if (GMS_NON_PAYMENT_PATTERNS.any { it.containsMatchIn(combined) }) return false
        if (extractAmountDetails(combined) == null) return false

        val lower = combined.lowercase()
        val hasWalletOrCardCue = lower.contains("google wallet") ||
            lower.contains("google pay") ||
            lower.contains("tap to pay") ||
            lower.contains("visa") ||
            lower.contains("mastercard") ||
            lower.contains("maestro") ||
            lower.contains("amex") ||
            lower.contains("paid") ||
            lower.contains("payment") ||
            lower.contains("card") ||
            lower.contains("••••") ||
            lower.contains("****") ||
            MASKED_CARD_REGEX.containsMatchIn(combined)
        return hasWalletOrCardCue
    }

    fun parse(
        packageName: String,
        title: String,
        text: String,
        bigText: String? = null
    ): ParsedNotificationResult {
        val normTitle = normalizeText(title).trim()
        val normText = normalizeText(text).trim()
        val normBig = bigText?.let { normalizeText(it).trim() }

        val body = listOfNotNull(
            normText.takeIf { it.isNotBlank() },
            normBig?.takeIf { it.isNotBlank() && it != normText }
        ).joinToString("\n").trim()
        val combined = listOf(normTitle, body).filter { it.isNotBlank() }.joinToString("\n")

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

        // 2b. Extra guard for Google Play Services companion alerts
        if (packageName == BankPackageRegistry.GOOGLE_PLAY_SERVICES_PACKAGE &&
            !isLikelyGmsWalletNotification(normTitle, normText, normBig)
        ) {
            return ParsedNotificationResult(
                decision = ParseDecision.IGNORED_NON_TRANSACTION,
                reason = "Non-payment Google Play Services alert ignored"
            )
        }

        // 3. Check each extensible sub-parser in priority order
        for (parser in parsers) {
            if (parser.supports(packageName, combined)) {
                val res = parser.parse(packageName, normTitle, body)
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
        val d = extractAmountDetails(raw) ?: return null
        return Triple(d.signedMinor, d.currencyCode, d.range)
    }

    internal fun extractAmountDetails(raw: String): ExtractedAmount? {
        val cleaned = BALANCE_CLAUSE_REGEX.replace(normalizeText(raw), " ")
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
        val rawCurrency: String
        val rawAmount: String
        val signToken: String
        if (currencyFirst) {
            signToken = match.groupValues[1].ifBlank { match.groupValues[3] }
            rawCurrency = match.groupValues[2]
            rawAmount = match.groupValues[4]
        } else {
            signToken = match.groupValues[1]
            rawAmount = match.groupValues[2]
            rawCurrency = match.groupValues[3]
        }

        val code = normalizeCurrencyToken(rawCurrency)
        val unsignedMinor = MoneyMath.parseToMinorUnits(rawAmount, code) ?: return null
        if (unsignedMinor == 0L) return null
        val isMinus = signToken == "-"
        val isPlus = signToken == "+"
        val signedMinor = if (isMinus) -kotlin.math.abs(unsignedMinor) else kotlin.math.abs(unsignedMinor)
        return ExtractedAmount(
            signedMinor = signedMinor,
            currencyCode = code,
            range = match.range,
            hasExplicitPlus = isPlus,
            hasExplicitMinus = isMinus
        )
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

    internal fun detectType(combined: String, amount: ExtractedAmount): TransactionType {
        val lower = combined.lowercase()
        val hasIncome = INCOME_KEYWORDS.any { lower.contains(it) }
        val hasExpense = EXPENSE_KEYWORDS.any { lower.contains(it) }
        return when {
            hasIncome && !hasExpense -> TransactionType.INCOME
            hasExpense && !hasIncome -> TransactionType.EXPENSE
            amount.hasExplicitMinus || amount.signedMinor < 0L -> TransactionType.EXPENSE
            amount.hasExplicitPlus -> TransactionType.INCOME
            else -> TransactionType.EXPENSE
        }
    }

    internal fun extractMaskedCard(combined: String): String? =
        MASKED_CARD_REGEX.find(combined)?.groupValues?.getOrNull(1)

    internal fun extractReference(combined: String): String? =
        REFERENCE_REGEX.find(combined)?.groupValues?.getOrNull(1)

    internal fun cleanMerchant(raw: String): String {
        val stripped = BALANCE_CLAUSE_REGEX.replace(normalizeText(raw), "")
            .replace(MASKED_CARD_REGEX, "")
            .replace(REFERENCE_REGEX, "")
            .replace(CURRENCY_BEFORE_AMOUNT, "")
            .replace(AMOUNT_BEFORE_CURRENCY, "")
            .replace(Regex("(?i)\\s+with\\s+(?:visa|mastercard|maestro|amex|lhv|swedbank|seb|card|debit|credit).*$"), "")
            .replace(Regex("(?i)\\s+on\\s+\\d{1,4}(?:[./-]\\d{1,2}(?:[./-]\\d{2,4})?)?.*$"), "")
            .replace(Regex("\\b\\d{2}\\.\\d{2}\\.\\d{2,4}\\b.*$"), "")
            .replace(Regex("\\b\\d{4}-\\d{2}-\\d{2}\\b.*$"), "")
            .replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim(' ', '.', ',', '-', ':', ';', '|', '•', '·')
        return stripped.take(64)
    }
}

private class EstonianBankSubParser : BankNotificationSubParser {
    override val id = "estonian_banks"

    private val bankPackages = setOf(
        "ee.lhv.app",
        "ee.lhv.mobile",
        "ee.swedbank.bank",
        "com.swedbank.mobile",
        "com.seb.estonia.mobile.android",
        "ee.seb.mobiilipank",
        "ee.seb.mobile",
        "ee.cooppank.mobilebank",
        "ee.cooppank.mobile",
        "ee.luminor.mobile",
        "com.luminor.mobile"
    )

    private val genericTitles = setOf(
        "lhv", "lhv pank", "swedbank", "seb", "coop pank", "luminor",
        "kaardimakse", "card payment", "ostukorraldus", "makse", "laekumine",
        "tehing", "kaarditehing", "teavitus", "notification", "bank", "payment"
    )

    override fun supports(packageName: String, combinedText: String): Boolean {
        val lower = combinedText.lowercase()
        return packageName in bankPackages ||
            lower.contains("kaardimakse") ||
            lower.contains("ostukorraldus") ||
            lower.contains("kontole laekus") ||
            lower.contains("kontolt maksti") ||
            lower.contains("maha arvatud") ||
            lower.contains("lhv") ||
            lower.contains("swedbank") ||
            lower.contains("seb")
    }

    override fun parse(packageName: String, title: String, text: String): ParsedNotificationResult? {
        val combined = "$title\n$text".trim()
        val extracted = NotificationParserEngine.extractAmountDetails(combined) ?: return null
        val absMinor = kotlin.math.abs(extracted.signedMinor)
        val type = NotificationParserEngine.detectType(combined, extracted)

        val merchant = extractEstonianOrEnglishMerchant(title, text)
        val lower = combined.lowercase()
        val hasStrongKeyword = lower.contains("kaardimakse") ||
            lower.contains("ostukorraldus") ||
            lower.contains("kontole laekus") ||
            lower.contains("card payment") ||
            lower.contains("laekus") ||
            lower.contains("makse") ||
            lower.contains("maha arvatud") ||
            lower.contains("debiteeriti") ||
            lower.contains("krediteeriti") ||
            lower.contains("tehing") ||
            lower.contains("received") ||
            lower.contains("paid") ||
            lower.contains("spent") ||
            extracted.hasExplicitMinus ||
            extracted.hasExplicitPlus

        val confidence = when {
            hasStrongKeyword && merchant.isNotBlank() -> 92
            hasStrongKeyword -> 84
            packageName in bankPackages && merchant.isNotBlank() -> 82
            packageName in bankPackages -> 74
            merchant.isNotBlank() -> 75
            else -> 65
        }
        return ParsedNotificationResult(
            decision = if (confidence >= 70) ParseDecision.ACCEPTED else ParseDecision.NEEDS_REVIEW,
            type = type,
            amountMinor = absMinor,
            currencyCode = extracted.currencyCode,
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
            Regex("(?i)(?:kaardimakse|ostukorraldus|kaarditehing)\\s+[+-]?\\s*[\\d.,\\s]+\\s*(?:€|\\$|£|eur|usd|gbp)\\s*[:\\-•·]?\\s*([^\\n\\r.,]{2,50})"),
            Regex("(?i)kontole\\s+laekus\\s+[+-]?\\s*[\\d.,\\s]+\\s*(?:€|\\$|£|eur|usd|gbp)(?:\\s+(?:maksja|from)?\\s*([^\\n\\r.,]{2,50}))?")
        )
        for (p in patterns) {
            val m = p.find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val cleaned = NotificationParserEngine.cleanMerchant(m)
            if (cleaned.isNotBlank() && cleaned.lowercase() !in genericTitles) return cleaned
        }

        // If title itself is the merchant name (e.g. Title: "Rimi", Text: "-12,50 €")
        val cleanedTitle = NotificationParserEngine.cleanMerchant(title)
        if (cleanedTitle.length >= 2 && cleanedTitle.lowercase() !in genericTitles) {
            return cleanedTitle
        }

        // Residual merchant after stripping boilerplate keywords and amount from body
        val residual = NotificationParserEngine.cleanMerchant(
            body.replace(
                Regex("(?i)\\b(kaardimakse|ostukorraldus|kaarditehing|card payment|payment|makse|kontolt|kontole|laekus|maha arvatud|debiteeriti|krediteeriti|lhv|swedbank|seb)\\b"),
                " "
            )
        )
        if (residual.length >= 2 && residual.lowercase() !in genericTitles) {
            return residual
        }
        return ""
    }
}

private class RevolutWiseSubParser : BankNotificationSubParser {
    override val id = "revolut_wise"

    private val pkgs = setOf("com.revolut.revolut", "com.transferwise.android", "de.number26.android")

    override fun supports(packageName: String, combinedText: String): Boolean {
        val lower = combinedText.lowercase()
        return packageName in pkgs || lower.contains("revolut") || lower.contains("wise") || lower.contains("spent at")
    }

    override fun parse(packageName: String, title: String, text: String): ParsedNotificationResult? {
        val combined = "$title\n$text".trim()
        val extracted = NotificationParserEngine.extractAmountDetails(combined) ?: return null
        val absMinor = kotlin.math.abs(extracted.signedMinor)
        val type = NotificationParserEngine.detectType(combined, extracted)

        val merchant = Regex("(?i)(?:spent at|paid at|paid to|received .*? from|at|from)\\s+([^.,\\n\\r]{2,50})")
            .find(combined)?.groupValues?.getOrNull(1)
            ?.let { NotificationParserEngine.cleanMerchant(it) }
            .orEmpty()
            .ifBlank {
                if (title.isNotBlank() && !title.equals("Revolut", true) && !title.equals("Wise", true) && !title.equals("N26", true)) {
                    NotificationParserEngine.cleanMerchant(title)
                } else ""
            }

        val confidence = if (merchant.isNotBlank()) 90 else 76
        return ParsedNotificationResult(
            decision = ParseDecision.ACCEPTED,
            type = type,
            amountMinor = absMinor,
            currencyCode = extracted.currencyCode,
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
        return packageName == BankPackageRegistry.GOOGLE_WALLET_PACKAGE ||
            packageName == BankPackageRegistry.GOOGLE_PLAY_SERVICES_PACKAGE ||
            packageName == "com.samsung.android.spay" ||
            combinedText.contains("Google Wallet", ignoreCase = true) ||
            combinedText.contains("Google Pay", ignoreCase = true)
    }

    override fun parse(packageName: String, title: String, text: String): ParsedNotificationResult? {
        val combined = "$title\n$text".trim()
        val extracted = NotificationParserEngine.extractAmountDetails(combined) ?: return null
        val absMinor = kotlin.math.abs(extracted.signedMinor)
        val type = NotificationParserEngine.detectType(combined, extracted)

        val genericTitle = title.isBlank() ||
            title.contains("Google Wallet", true) ||
            title.contains("Google Pay", true) ||
            title.contains("Samsung Wallet", true) ||
            title.contains("Samsung Pay", true) ||
            title.contains("payment", true) ||
            title.startsWith("paid", true) ||
            title.startsWith("you paid", true)

        // Google Wallet often puts the merchant in the title ("Rimi") and amount in text ("€12.50 with Visa •••• 1234" or "12,50 €")
        val merchant = when {
            !genericTitle && NotificationParserEngine.cleanMerchant(title).isNotBlank() ->
                NotificationParserEngine.cleanMerchant(title)
            else -> Regex("(?i)(?:at|to|from)\\s+([^.,\\n\\r•·]{2,50})")
                .find(combined)?.groupValues?.getOrNull(1)
                ?.let { NotificationParserEngine.cleanMerchant(it) }
                .orEmpty()
                .ifBlank {
                    // Fallback: e.g. Title "Paid €12.50", Text "Rimi • Visa •••• 1234"
                    NotificationParserEngine.cleanMerchant(
                        text.replace(Regex("(?i)\\b(paid|payment|google wallet|google pay|tap to pay|contactless)\\b"), " ")
                    )
                }
        }

        return ParsedNotificationResult(
            decision = ParseDecision.ACCEPTED,
            type = type,
            amountMinor = absMinor,
            currencyCode = extracted.currencyCode,
            merchant = merchant.ifBlank { "Google Wallet payment" },
            maskedCard = NotificationParserEngine.extractMaskedCard(combined),
            reference = NotificationParserEngine.extractReference(combined),
            confidence = if (merchant.isNotBlank()) 88 else 76,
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
            "charged", "refund", "withdrawn", "withdrawal", "transfer", "sent",
            "makse", "laekus", "ost", "ostukorraldus", "tasutud", "maha arvatud",
            "debiteeriti", "krediteeriti", "ülekanne", "tehing", "kaardimakse"
        ).any { lower.contains(it) }

        val extracted = NotificationParserEngine.extractAmountDetails(combined) ?: return null
        val hasSignedOrCardCue = extracted.hasExplicitMinus ||
            extracted.hasExplicitPlus ||
            NotificationParserEngine.extractMaskedCard(combined) != null

        if (!hasActionCue && !hasSignedOrCardCue) return null

        val absMinor = kotlin.math.abs(extracted.signedMinor)
        val type = NotificationParserEngine.detectType(combined, extracted)

        val merchant = Regex("(?i)(?:at|to|from|merchant|saaja|maksja)\\s+([^.,\\n\\r]{2,50})")
            .find(combined)?.groupValues?.getOrNull(1)
            ?.let { NotificationParserEngine.cleanMerchant(it) }
            .orEmpty()
            .ifBlank {
                val t = NotificationParserEngine.cleanMerchant(title)
                if (t.length >= 2 && !t.equals("Bank", true) && !t.equals("Payment", true)) t else ""
            }

        val confidence = when {
            hasActionCue && merchant.isNotBlank() -> 82
            hasActionCue -> 70
            merchant.isNotBlank() -> 72
            else -> 65
        }
        return ParsedNotificationResult(
            decision = if (confidence >= 70 && hasActionCue) ParseDecision.ACCEPTED else ParseDecision.NEEDS_REVIEW,
            type = type,
            amountMinor = absMinor,
            currencyCode = extracted.currencyCode,
            merchant = merchant.ifBlank { if (type == TransactionType.INCOME) "Received payment" else "Payment" },
            maskedCard = NotificationParserEngine.extractMaskedCard(combined),
            reference = NotificationParserEngine.extractReference(combined),
            confidence = confidence,
            parserId = id,
            reason = if (hasActionCue) "Matched generic financial notification pattern" else "Matched currency amount from approved app (review recommended)"
        )
    }
}
