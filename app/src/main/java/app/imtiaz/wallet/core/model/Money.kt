package app.imtiaz.wallet.core.model

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

data class CurrencyInfo(
    val code: String,
    val symbol: String,
    val name: String,
    val minorDigits: Int = 2
)

object CurrencyCatalog {
    val supported: List<CurrencyInfo> = listOf(
        CurrencyInfo("EUR", "€", "Euro", 2),
        CurrencyInfo("USD", "$", "US Dollar", 2),
        CurrencyInfo("GBP", "£", "British Pound", 2),
        CurrencyInfo("SEK", "kr", "Swedish Krona", 2),
        CurrencyInfo("NOK", "kr", "Norwegian Krone", 2),
        CurrencyInfo("DKK", "kr", "Danish Krone", 2),
        CurrencyInfo("PLN", "zł", "Polish Zloty", 2),
        CurrencyInfo("CHF", "CHF", "Swiss Franc", 2),
        CurrencyInfo("CZK", "Kč", "Czech Koruna", 2),
        CurrencyInfo("HUF", "Ft", "Hungarian Forint", 0),
        CurrencyInfo("JPY", "¥", "Japanese Yen", 0),
        CurrencyInfo("BDT", "৳", "Bangladeshi Taka", 2),
        CurrencyInfo("INR", "₹", "Indian Rupee", 2),
        CurrencyInfo("CAD", "CA$", "Canadian Dollar", 2),
        CurrencyInfo("AUD", "A$", "Australian Dollar", 2),
        CurrencyInfo("TRY", "₺", "Turkish Lira", 2),
        CurrencyInfo("KWD", "KD", "Kuwaiti Dinar", 3),
        CurrencyInfo("BHD", "BD", "Bahraini Dinar", 3),
        CurrencyInfo("OMR", "OMR", "Omani Rial", 3)
    )

    private val byCode: Map<String, CurrencyInfo> = supported.associateBy { it.code }

    fun get(code: String?): CurrencyInfo =
        byCode[code?.trim()?.uppercase()] ?: CurrencyInfo(
            code = code?.trim()?.uppercase()?.take(3).orEmpty().ifBlank { "EUR" },
            symbol = code?.trim()?.uppercase()?.take(3).orEmpty().ifBlank { "€" },
            name = code?.trim()?.uppercase().orEmpty().ifBlank { "Euro" },
            minorDigits = 2
        )

    fun symbolOf(code: String?): String = get(code).symbol
    fun minorDigitsOf(code: String?): Int = get(code).minorDigits
}

data class MoneyFormatConfig(
    val symbolPosition: CurrencySymbolPosition = CurrencySymbolPosition.BEFORE,
    val decimalSeparator: DecimalSeparatorChoice = DecimalSeparatorChoice.DOT,
    val hideAmounts: Boolean = false
)

/**
 * Exact integer minor-unit arithmetic and BigDecimal conversion utilities.
 * Never uses Double/Float for stored or aggregated financial values.
 */
object MoneyMath {

    private val POW10 = longArrayOf(1L, 10L, 100L, 1_000L, 10_000L)

    fun safeAdd(a: Long, b: Long): Long? = try {
        Math.addExact(a, b)
    } catch (_: ArithmeticException) {
        null
    }

    fun safeSubtract(a: Long, b: Long): Long? = try {
        Math.subtractExact(a, b)
    } catch (_: ArithmeticException) {
        null
    }

    fun safeMultiply(a: Long, b: Long): Long? = try {
        Math.multiplyExact(a, b)
    } catch (_: ArithmeticException) {
        null
    }

    fun factorFor(currencyCode: String): Long {
        val digits = CurrencyCatalog.minorDigitsOf(currencyCode).coerceIn(0, 4)
        return POW10[digits]
    }

    /**
     * Parses European or international numeric strings (e.g. "12.50", "12,50", "1 234,56", "1,234.56", "-4.90")
     * strictly using BigDecimal to avoid IEEE-754 rounding drift.
     */
    fun parseToMinorUnits(raw: String, currencyCode: String = "EUR"): Long? {
        val cleaned = raw
            .trim()
            .replace("\u00A0", "")
            .replace(" ", "")
            .replace("'", "")
            .replace("€", "")
            .replace("$", "")
            .replace("£", "")
            .replace("৳", "")
            .replace("₹", "")
            .replace("¥", "")
            .replace(Regex("[A-Za-z]+"), "")
            .trim()
        if (cleaned.isEmpty()) return null

        val normalized = normalizeDecimalString(cleaned) ?: return null
        return try {
            val bd = BigDecimal(normalized)
            val digits = CurrencyCatalog.minorDigitsOf(currencyCode).coerceIn(0, 4)
            bd.movePointRight(digits).setScale(0, RoundingMode.HALF_UP).longValueExact()
        } catch (_: Exception) {
            null
        }
    }

    private fun normalizeDecimalString(input: String): String? {
        val sign = when {
            input.startsWith("-") -> "-"
            input.startsWith("+") -> ""
            else -> ""
        }
        val body = input.removePrefix("-").removePrefix("+")
        if (body.isEmpty()) return null

        val lastDot = body.lastIndexOf('.')
        val lastComma = body.lastIndexOf(',')

        val result = when {
            lastDot >= 0 && lastComma >= 0 -> {
                if (lastComma > lastDot) {
                    // European: 1.234,56
                    body.replace(".", "").replace(',', '.')
                } else {
                    // US/UK: 1,234.56
                    body.replace(",", "")
                }
            }
            lastComma >= 0 -> {
                val after = body.substring(lastComma + 1)
                val commaCount = body.count { it == ',' }
                if (after.length == 3 && commaCount >= 2 && body.substring(0, lastComma).isNotEmpty() && after.all { it.isDigit() }) {
                    body.replace(",", "")
                } else if (commaCount == 1 && after.length <= 3 && after.isNotEmpty() && after.all { it.isDigit() }) {
                    body.replace(',', '.')
                } else {
                    return null
                }
            }
            else -> {
                val dotCount = body.count { it == '.' }
                if (dotCount > 1) return null else body
            }
        }

        return if (Regex("^\\d+(\\.\\d+)?$").matches(result)) "$sign$result" else null
    }

    fun minorToBigDecimal(amountMinor: Long, currencyCode: String = "EUR"): BigDecimal {
        val digits = CurrencyCatalog.minorDigitsOf(currencyCode).coerceIn(0, 4)
        return BigDecimal.valueOf(amountMinor, digits)
    }

    /**
     * Converts minor units from sourceCurrency to targetCurrency using an explicit BigDecimal rate.
     */
    fun convertMinor(
        amountMinor: Long,
        sourceCurrency: String,
        targetCurrency: String,
        rate: BigDecimal
    ): Long {
        if (sourceCurrency.equals(targetCurrency, ignoreCase = true)) return amountMinor
        val sourceMajor = minorToBigDecimal(amountMinor, sourceCurrency)
        val targetMajor = sourceMajor.multiply(rate)
        val targetDigits = CurrencyCatalog.minorDigitsOf(targetCurrency).coerceIn(0, 4)
        return targetMajor.movePointRight(targetDigits).setScale(0, RoundingMode.HALF_UP).longValueExact()
    }

    /**
     * Evaluates a simple calculator expression (+, -, *, /, x, ÷) in exact BigDecimal arithmetic.
     */
    fun evaluateExpression(expression: String): BigDecimal? {
        val sanitized = expression
            .replace('×', '*')
            .replace('x', '*')
            .replace('X', '*')
            .replace('÷', '/')
            .replace(',', '.')
            .replace(" ", "")
        if (sanitized.isBlank()) return null

        return try {
            val tokens = tokenize(sanitized) ?: return null
            parseAddSub(tokens, IntArray(1))
        } catch (_: Exception) {
            null
        }
    }

    private fun tokenize(expr: String): List<String>? {
        val tokens = mutableListOf<String>()
        var i = 0
        while (i < expr.length) {
            val c = expr[i]
            when {
                c.isDigit() || c == '.' -> {
                    val start = i
                    var dots = 0
                    while (i < expr.length && (expr[i].isDigit() || expr[i] == '.')) {
                        if (expr[i] == '.') dots++
                        if (dots > 1) return null
                        i++
                    }
                    tokens.add(expr.substring(start, i))
                }
                c in charArrayOf('+', '-', '*', '/') -> {
                    tokens.add(c.toString())
                    i++
                }
                else -> return null
            }
        }
        return tokens.takeIf { it.isNotEmpty() }
    }

    private fun parseAddSub(tokens: List<String>, idx: IntArray): BigDecimal? {
        var left = parseMulDiv(tokens, idx) ?: return null
        while (idx[0] < tokens.size && (tokens[idx[0]] == "+" || tokens[idx[0]] == "-")) {
            val op = tokens[idx[0]++]
            val right = parseMulDiv(tokens, idx) ?: return null
            left = if (op == "+") left.add(right) else left.subtract(right)
        }
        return left
    }

    private fun parseMulDiv(tokens: List<String>, idx: IntArray): BigDecimal? {
        var left = parseNumber(tokens, idx) ?: return null
        while (idx[0] < tokens.size && (tokens[idx[0]] == "*" || tokens[idx[0]] == "/")) {
            val op = tokens[idx[0]++]
            val right = parseNumber(tokens, idx) ?: return null
            left = if (op == "*") {
                left.multiply(right)
            } else {
                if (right.compareTo(BigDecimal.ZERO) == 0) return null
                left.divide(right, 6, RoundingMode.HALF_UP)
            }
        }
        return left
    }

    private fun parseNumber(tokens: List<String>, idx: IntArray): BigDecimal? {
        if (idx[0] >= tokens.size) return null
        var sign = BigDecimal.ONE
        if (tokens[idx[0]] == "-") {
            sign = BigDecimal(-1)
            idx[0]++
        } else if (tokens[idx[0]] == "+") {
            idx[0]++
        }
        if (idx[0] >= tokens.size) return null
        val tok = tokens[idx[0]++]
        return tok.toBigDecimalOrNull()?.multiply(sign)
    }

    fun format(
        amountMinor: Long,
        currencyCode: String = "EUR",
        config: MoneyFormatConfig = MoneyFormatConfig(),
        showPlusSign: Boolean = false
    ): String {
        val info = CurrencyCatalog.get(currencyCode)
        if (config.hideAmounts) {
            return if (config.symbolPosition == CurrencySymbolPosition.BEFORE) {
                "${info.symbol}••••"
            } else {
                "•••• ${info.symbol}"
            }
        }
        val negative = amountMinor < 0L
        val absMinor = if (amountMinor == Long.MIN_VALUE) Long.MAX_VALUE else abs(amountMinor)
        val digits = info.minorDigits.coerceIn(0, 4)
        val factor = POW10[digits]
        val whole = absMinor / factor
        val frac = absMinor % factor

        val groupingSep = if (config.decimalSeparator == DecimalSeparatorChoice.COMMA) ' ' else ','
        val wholeFormatted = formatGrouping(whole, groupingSep)
        val numberText = if (digits == 0) {
            wholeFormatted
        } else {
            val fracStr = frac.toString().padStart(digits, '0')
            "$wholeFormatted${config.decimalSeparator.char}$fracStr"
        }

        val prefixSign = when {
            negative -> "-"
            showPlusSign && amountMinor > 0L -> "+"
            else -> ""
        }

        val spacedSymbol = info.symbol.length > 1
        return when (config.symbolPosition) {
            CurrencySymbolPosition.BEFORE -> {
                if (spacedSymbol) "$prefixSign${info.symbol} $numberText"
                else "$prefixSign${info.symbol}$numberText"
            }
            CurrencySymbolPosition.AFTER -> "$prefixSign$numberText ${info.symbol}"
        }
    }

    private fun formatGrouping(value: Long, sep: Char): String {
        val s = value.toString()
        if (s.length <= 3) return s
        val sb = StringBuilder(s.length + s.length / 3)
        val rem = s.length % 3
        for (i in s.indices) {
            if (i > 0 && (i - rem) % 3 == 0) sb.append(sep)
            sb.append(s[i])
        }
        return sb.toString()
    }
}
