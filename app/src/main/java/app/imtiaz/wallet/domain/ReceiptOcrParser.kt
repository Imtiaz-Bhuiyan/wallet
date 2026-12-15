package app.imtiaz.wallet.domain

import app.imtiaz.wallet.core.model.MoneyMath
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class ReceiptScanResult(
    val merchant: String = "",
    val date: LocalDate? = null,
    val totalAmountMinor: Long? = null,
    val currencyCode: String = "EUR",
    val rawLines: List<String> = emptyList()
)

/**
 * Parses on-device ML Kit OCR text lines from a receipt image into merchant, date, and total.
 * Runs 100% locally — zero cloud APIs.
 */
object ReceiptOcrParser {

    private val TOTAL_KEYWORDS = listOf(
        "kokku", "tasuda", "summa", "total", "grand total", "amount due", "to pay", "kaardimakse", "eur"
    )
    private val AMOUNT_REGEX = Regex("(?i)(?:€|EUR|USD|\\$|£)?\\s*(\\d{1,5}[.,]\\d{2})\\s*(?:€|EUR|USD|\\$|£)?")
    private val DATE_REGEXES = listOf(
        Regex("\\b(\\d{4}-\\d{2}-\\d{2})\\b") to DateTimeFormatter.ISO_LOCAL_DATE,
        Regex("\\b(\\d{2}\\.\\d{2}\\.\\d{4})\\b") to DateTimeFormatter.ofPattern("dd.MM.yyyy"),
        Regex("\\b(\\d{2}/\\d{2}/\\d{4})\\b") to DateTimeFormatter.ofPattern("dd/MM/yyyy")
    )

    fun parseLines(lines: List<String>, defaultCurrency: String = "EUR"): ReceiptScanResult {
        val cleaned = lines.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return ReceiptScanResult(currencyCode = defaultCurrency)

        // Merchant is typically the first alphabetic header line (skip pure numbers / "RECEIPT" / "TŠEKK")
        val merchant = cleaned.firstOrNull { line ->
            val lower = line.lowercase()
            line.length >= 3 &&
                line.any { it.isLetter() } &&
                !lower.contains("tšekk") &&
                !lower.contains("receipt") &&
                !lower.contains("invoice") &&
                !lower.startsWith("reg.") &&
                !lower.startsWith("kmkr")
        }.orEmpty().take(50)

        // Currency hint
        val fullText = cleaned.joinToString("\n")
        val currency = when {
            fullText.contains("EUR", true) || fullText.contains("€") -> "EUR"
            fullText.contains("USD", true) || fullText.contains("$") -> "USD"
            fullText.contains("GBP", true) || fullText.contains("£") -> "GBP"
            else -> defaultCurrency
        }

        // Date extraction
        var foundDate: LocalDate? = null
        outer@ for (line in cleaned) {
            for ((regex, fmt) in DATE_REGEXES) {
                val match = regex.find(line)?.groupValues?.getOrNull(1)
                if (match != null) {
                    val parsed = runCatching { LocalDate.parse(match, fmt) }.getOrNull()
                    if (parsed != null && parsed.year in 2015..2035) {
                        foundDate = parsed
                        break@outer
                    }
                }
            }
        }

        // Total extraction: prioritize lines containing total/kokku/tasuda, fallback to largest valid amount
        var bestTotal: Long? = null
        for (line in cleaned.reversed()) {
            val lower = line.lowercase()
            if (TOTAL_KEYWORDS.any { lower.contains(it) }) {
                val matches = AMOUNT_REGEX.findAll(line).toList()
                val lastAmt = matches.lastOrNull()?.groupValues?.getOrNull(1)
                val minor = lastAmt?.let { MoneyMath.parseToMinorUnits(it, currency) }
                if (minor != null && minor > 0L) {
                    bestTotal = minor
                    break
                }
            }
        }
        if (bestTotal == null) {
            bestTotal = cleaned.flatMap { AMOUNT_REGEX.findAll(it).toList() }
                .mapNotNull { MoneyMath.parseToMinorUnits(it.groupValues[1], currency) }
                .filter { it in 1L..50_000_000L }
                .maxOrNull()
        }

        return ReceiptScanResult(
            merchant = merchant,
            date = foundDate,
            totalAmountMinor = bestTotal,
            currencyCode = currency,
            rawLines = cleaned
        )
    }
}
