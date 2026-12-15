package app.imtiaz.wallet.domain

import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.PaymentMethod
import app.imtiaz.wallet.core.model.TransactionType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

data class CsvColumnMapping(
    val dateCol: Int = -1,
    val timeCol: Int = -1,
    val typeCol: Int = -1,
    val amountCol: Int = -1,
    val currencyCol: Int = -1,
    val categoryCol: Int = -1,
    val accountCol: Int = -1,
    val paymentMethodCol: Int = -1,
    val merchantCol: Int = -1,
    val notesCol: Int = -1,
    val tagsCol: Int = -1
)

data class CsvParsedRow(
    val rowNumber: Int, // 1-based CSV line number (row 2 = first transaction after header)
    val rawValues: List<String>,
    val date: LocalDate? = null,
    val time: LocalTime = LocalTime.of(12, 0),
    val type: TransactionType = TransactionType.EXPENSE,
    val amountMinor: Long = 0L,
    val currencyCode: String = "EUR",
    val categoryName: String = "",
    val accountName: String = "",
    val paymentMethod: PaymentMethod = PaymentMethod.CARD,
    val merchant: String = "",
    val notes: String = "",
    val tagsCsv: String = "",
    val isDuplicate: Boolean = false,
    val fieldErrors: Map<String, String> = emptyMap()
) {
    val isValid: Boolean get() = fieldErrors.isEmpty()
}

data class CsvImportPreview(
    val headers: List<String>,
    val detectedFormat: String,
    val mapping: CsvColumnMapping,
    val rows: List<CsvParsedRow>,
    val missingAccounts: List<String>,
    val missingCategories: List<Pair<String, TransactionType>>,
    val duplicateCount: Int,
    val errorCount: Int,
    val includesOpeningBalances: Boolean = false
)

object CsvImportExportEngine {

    private val DATE_FORMATTERS = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE,
        DateTimeFormatter.ofPattern("dd.MM.yyyy"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy"),
        DateTimeFormatter.ofPattern("MM/dd/yyyy"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd")
    )

    private val TIME_FORMATTERS = listOf(
        DateTimeFormatter.ofPattern("H:mm"),
        DateTimeFormatter.ofPattern("HH:mm"),
        DateTimeFormatter.ofPattern("H:mm:ss"),
        DateTimeFormatter.ofPattern("HH:mm:ss"),
        DateTimeFormatter.ofPattern("h:mm a")
    )

    /**
     * Parses RFC-4180 CSV with UTF-8 BOM stripping, quoted values, escaped quotes (""),
     * and automatic delimiter detection (comma or semicolon).
     */
    fun parseRawCsv(content: String): List<List<String>> {
        val clean = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace("\r", "\n")
        if (clean.isBlank()) return emptyList()

        val firstLine = clean.substringBefore('\n')
        val delimiter = if (firstLine.count { it == ';' } > firstLine.count { it == ',' }) ';' else ','

        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < clean.length) {
            val c = clean[i]
            when {
                inQuotes -> {
                    if (c == '"') {
                        if (i + 1 < clean.length && clean[i + 1] == '"') {
                            cell.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        cell.append(c)
                    }
                }
                c == '"' -> inQuotes = true
                c == delimiter -> {
                    currentRow.add(cell.toString())
                    cell.clear()
                }
                c == '\n' -> {
                    currentRow.add(cell.toString())
                    cell.clear()
                    if (currentRow.any { it.isNotBlank() }) {
                        rows.add(currentRow.toList())
                    }
                    currentRow.clear()
                }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(cell.toString())
            if (currentRow.any { it.isNotBlank() }) {
                rows.add(currentRow.toList())
            }
        }
        return rows
    }

    fun autoDetectMapping(headers: List<String>): Pair<String, CsvColumnMapping> {
        val norm = headers.map { it.trim().lowercase().replace(" ", "_") }
        fun find(vararg candidates: String): Int =
            norm.indexOfFirst { h -> candidates.any { c -> h == c || h.contains(c) } }

        val mapping = CsvColumnMapping(
            dateCol = find("date", "kuupäev", "transaction_date", "booking_date"),
            timeCol = find("time", "kellaaeg"),
            typeCol = find("type", "tx_type", "direction", "d/c"),
            amountCol = find("amount", "summa", "value", "total"),
            currencyCol = find("currency", "valuuta", "curr"),
            categoryCol = find("category", "kategooria"),
            accountCol = find("account", "konto", "wallet"),
            paymentMethodCol = find("payment_method", "payment", "method"),
            merchantCol = find("merchant", "payee", "beneficiary", "counterparty", "description", "selgitus", "title"),
            notesCol = find("notes", "note", "memo", "comment", "details"),
            tagsCol = find("tags", "tag")
        )

        val isSaldori = norm.contains("date") && norm.contains("amount") &&
            norm.contains("category") && norm.contains("account") &&
            (norm.contains("payment_method") || norm.contains("payment"))

        val formatName = when {
            norm.contains("merchant") && norm.contains("tags") && norm.contains("currency") -> "Wallet CSV"
            isSaldori -> "Saldori CSV"
            else -> "Generic Bank CSV"
        }
        return formatName to mapping
    }

    fun buildPreview(
        csvContent: String,
        existingAccounts: List<AccountEntity>,
        existingCategories: List<CategoryEntity>,
        existingTransactions: List<TransactionEntity>,
        defaultCurrency: String = "EUR",
        customMapping: CsvColumnMapping? = null,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): CsvImportPreview {
        val rawRows = parseRawCsv(csvContent)
        if (rawRows.isEmpty()) {
            return CsvImportPreview(
                headers = emptyList(),
                detectedFormat = "Empty CSV",
                mapping = CsvColumnMapping(),
                rows = emptyList(),
                missingAccounts = emptyList(),
                missingCategories = emptyList(),
                duplicateCount = 0,
                errorCount = 0
            )
        }

        val headers = rawRows.first().map { it.trim() }
        val (detectedFormat, autoMap) = autoDetectMapping(headers)
        val mapping = customMapping ?: autoMap

        val existingAccountNames = existingAccounts.map { it.name.trim().lowercase() }.toSet()
        val existingCatKeys = existingCategories.map { "${it.name.trim().lowercase()}|${it.type.name}" }.toSet()

        // Duplicate signature set from existing transactions
        val existingSignatures = existingTransactions.map { tx ->
            val ldt = Instant.ofEpochMilli(tx.timestampEpochMs).atZone(zoneId).toLocalDateTime()
            txSignature(
                date = ldt.toLocalDate(),
                hour = ldt.hour,
                minute = ldt.minute,
                type = tx.type,
                amountMinor = tx.amountMinor,
                currency = tx.currencyCode,
                merchant = tx.merchant,
                notes = tx.notes
            )
        }.toMutableSet()

        val missingAccounts = linkedSetOf<String>()
        val missingCategories = linkedSetOf<Pair<String, TransactionType>>()

        val parsedRows = rawRows.drop(1).mapIndexed { index, raw ->
            val rowNum = index + 2
            val errors = linkedMapOf<String, String>()

            fun cell(col: Int): String = if (col in raw.indices) raw[col].trim() else ""

            // Date
            val dateRaw = cell(mapping.dateCol)
            val parsedDate = parseDate(dateRaw)
            if (parsedDate == null) {
                errors["date"] = if (dateRaw.isBlank()) "Missing date" else "Invalid date '$dateRaw'"
            }

            // Time (optional, defaults to 12:00)
            val timeRaw = cell(mapping.timeCol)
            val parsedTime = if (timeRaw.isBlank()) LocalTime.of(12, 0) else parseTime(timeRaw) ?: LocalTime.of(12, 0)

            // Currency
            val currency = cell(mapping.currencyCol).uppercase().take(3).ifBlank { defaultCurrency }

            // Amount
            val amountRaw = cell(mapping.amountCol)
            val signedMinor = MoneyMath.parseToMinorUnits(amountRaw, currency)
            if (signedMinor == null || signedMinor == 0L) {
                errors["amount"] = if (amountRaw.isBlank()) "Missing amount" else "Invalid amount '$amountRaw'"
            }

            // Type (supports explicit column or amount sign for bank CSVs)
            val typeRaw = cell(mapping.typeCol).lowercase()
            val txType = when {
                typeRaw in listOf("income", "credit", "cr", "c", "in", "laekumine", "+") -> TransactionType.INCOME
                typeRaw in listOf("expense", "debit", "dr", "d", "out", "makse", "-") -> TransactionType.EXPENSE
                typeRaw in listOf("transfer", "ülekanne") -> TransactionType.TRANSFER
                typeRaw.isNotBlank() -> {
                    errors["type"] = "Unknown type '$typeRaw' (expected expense, income, or transfer)"
                    TransactionType.EXPENSE
                }
                signedMinor != null && signedMinor > 0L && mapping.typeCol < 0 -> TransactionType.INCOME
                else -> TransactionType.EXPENSE
            }

            val absMinor = abs(signedMinor ?: 0L)
            val accountName = cell(mapping.accountCol).ifBlank { existingAccounts.firstOrNull()?.name ?: "Main Bank" }
            val categoryName = cell(mapping.categoryCol)
            val paymentMethod = PaymentMethod.fromRaw(cell(mapping.paymentMethodCol))
            val notes = cell(mapping.notesCol)
            val merchant = cell(mapping.merchantCol).ifBlank {
                if (notes.isNotBlank() && notes.length <= 40) notes else categoryName
            }
            val tagsCsv = cell(mapping.tagsCol)

            if (accountName.trim().lowercase() !in existingAccountNames) {
                missingAccounts.add(accountName)
            }
            if (categoryName.isNotBlank() && txType != TransactionType.TRANSFER) {
                val catType = if (txType == TransactionType.INCOME) TransactionType.INCOME else TransactionType.EXPENSE
                if ("${categoryName.trim().lowercase()}|${catType.name}" !in existingCatKeys) {
                    missingCategories.add(categoryName to catType)
                }
            }

            val isDup = if (parsedDate != null && absMinor > 0L) {
                val sig = txSignature(parsedDate, parsedTime.hour, parsedTime.minute, txType, absMinor, currency, merchant, notes)
                sig in existingSignatures
            } else false

            CsvParsedRow(
                rowNumber = rowNum,
                rawValues = raw,
                date = parsedDate,
                time = parsedTime,
                type = txType,
                amountMinor = absMinor,
                currencyCode = currency,
                categoryName = categoryName,
                accountName = accountName,
                paymentMethod = paymentMethod,
                merchant = merchant,
                notes = notes,
                tagsCsv = tagsCsv,
                isDuplicate = isDup,
                fieldErrors = errors
            )
        }

        return CsvImportPreview(
            headers = headers,
            detectedFormat = detectedFormat,
            mapping = mapping,
            rows = parsedRows,
            missingAccounts = missingAccounts.toList(),
            missingCategories = missingCategories.toList(),
            duplicateCount = parsedRows.count { it.isDuplicate },
            errorCount = parsedRows.count { !it.isValid },
            includesOpeningBalances = false
        )
    }

    fun exportToCsv(
        transactions: List<TransactionEntity>,
        accounts: Map<Long, AccountEntity>,
        categories: Map<Long, CategoryEntity>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val sb = StringBuilder()
        sb.appendLine("date,time,type,amount,currency,category,account,payment_method,merchant,notes,tags")
        val dateFmt = DateTimeFormatter.ISO_LOCAL_DATE
        val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

        transactions.forEach { tx ->
            val ldt = Instant.ofEpochMilli(tx.timestampEpochMs).atZone(zoneId).toLocalDateTime()
            val amountStr = MoneyMath.minorToBigDecimal(tx.amountMinor, tx.currencyCode).toPlainString()
            val catName = tx.categoryId?.let { categories[it]?.name }.orEmpty()
            val accName = accounts[tx.accountId]?.name.orEmpty()
            val cols = listOf(
                ldt.toLocalDate().format(dateFmt),
                ldt.toLocalTime().format(timeFmt),
                tx.type.name.lowercase(),
                amountStr,
                tx.currencyCode,
                catName,
                accName,
                tx.paymentMethod.name.lowercase(),
                tx.merchant,
                tx.notes,
                tx.tagsCsv
            )
            sb.appendLine(cols.joinToString(",") { escapeCsvCell(it) })
        }
        return sb.toString()
    }

    private fun escapeCsvCell(value: String): String {
        return if (value.contains(',') || value.contains('"') || value.contains('\n')) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }

    private fun parseDate(raw: String): LocalDate? {
        if (raw.isBlank()) return null
        val cleaned = raw.trim().substringBefore('T').substringBefore(' ')
        for (fmt in DATE_FORMATTERS) {
            runCatching { return LocalDate.parse(cleaned, fmt) }
        }
        return null
    }

    private fun parseTime(raw: String): LocalTime? {
        val cleaned = raw.trim()
        for (fmt in TIME_FORMATTERS) {
            runCatching { return LocalTime.parse(cleaned, fmt) }
        }
        return null
    }

    private fun txSignature(
        date: LocalDate,
        hour: Int,
        minute: Int,
        type: TransactionType,
        amountMinor: Long,
        currency: String,
        merchant: String,
        notes: String
    ): String = "${date}|${hour}:${minute}|${type.name}|$amountMinor|${currency.uppercase()}|${merchant.trim().lowercase()}|${notes.trim().lowercase()}"
}
