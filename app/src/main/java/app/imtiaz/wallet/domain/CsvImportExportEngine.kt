package app.imtiaz.wallet.domain

import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.database.entity.TransactionSplitEntity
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
    val targetAccountCol: Int = -1,
    val targetAmountCol: Int = -1,
    val targetCurrencyCol: Int = -1,
    val transferFeeCol: Int = -1,
    val paymentMethodCol: Int = -1,
    val merchantCol: Int = -1,
    val notesCol: Int = -1,
    val tagsCol: Int = -1,
    val referenceCol: Int = -1,
    val splitsCol: Int = -1
)

data class CsvSplitItem(
    val categoryName: String,
    val amountMinor: Long,
    val note: String = ""
)

data class CsvFieldDiagnostic(
    val column: String,
    val rawValue: String,
    val message: String,
    val suggestion: String = ""
)

data class CsvParsedRow(
    val rowNumber: Int, // 1-based CSV record number (row 2 = first transaction after header)
    val rawValues: List<String>,
    val date: LocalDate? = null,
    val time: LocalTime = LocalTime.of(12, 0),
    val type: TransactionType = TransactionType.EXPENSE,
    val amountMinor: Long = 0L, // Signed for ADJUSTMENT, positive for EXPENSE/INCOME/TRANSFER
    val currencyCode: String = "EUR",
    val categoryName: String = "",
    val accountName: String = "",
    val targetAccountName: String = "",
    val targetAmountMinor: Long? = null,
    val targetCurrencyCode: String = "",
    val transferFeeMinor: Long = 0L,
    val paymentMethod: PaymentMethod = PaymentMethod.CARD,
    val merchant: String = "",
    val notes: String = "",
    val tagsCsv: String = "",
    val externalReference: String? = null,
    val splits: List<CsvSplitItem> = emptyList(),
    val isDuplicate: Boolean = false,
    val duplicateSource: String = "", // "existing" or "in-file"
    val fieldErrors: Map<String, String> = emptyMap(),
    val diagnostics: List<CsvFieldDiagnostic> = emptyList()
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
    val acceptedCount: Int = rows.count { it.isValid && !it.isDuplicate },
    val includesOpeningBalances: Boolean = false
)

/**
 * RFC-4180 CSV importer/exporter supporting:
 * - Saldori CSV (`date,time,type,amount,category,account,payment_method,notes`)
 * - Wallet CSV v3 (backward-compatible interchange preserving transfers, target accounts/currencies/amounts,
 *   fees, signed adjustments, timestamps, external references, and split allocations)
 * - Generic European/International bank CSVs with column mapping
 */
object CsvImportExportEngine {

    const val WALLET_CSV_HEADER =
        "date,time,type,amount,currency,category,account,target_account,target_amount,target_currency,transfer_fee,payment_method,merchant,notes,tags,external_reference,splits"

    private val ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE
    private val YMD_SLASH = DateTimeFormatter.ofPattern("yyyy/MM/dd")
    private val DMY_DOT = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val DMY_SLASH = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val MDY_SLASH = DateTimeFormatter.ofPattern("MM/dd/yyyy")

    private val TIME_FORMATTERS = listOf(
        DateTimeFormatter.ofPattern("H:mm"),
        DateTimeFormatter.ofPattern("HH:mm"),
        DateTimeFormatter.ofPattern("H:mm:ss"),
        DateTimeFormatter.ofPattern("HH:mm:ss"),
        DateTimeFormatter.ofPattern("h:mm a")
    )

    /**
     * Parses RFC-4180 CSV with UTF-8 BOM stripping, quoted values, embedded commas/newlines,
     * escaped quotes (""), and automatic delimiter detection (comma or semicolon).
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
        fun findExactFirst(vararg candidates: String): Int {
            for (c in candidates) {
                val exact = norm.indexOfFirst { it == c }
                if (exact >= 0) return exact
            }
            return norm.indexOfFirst { h -> candidates.any { c -> h.contains(c) } }
        }

        val mapping = CsvColumnMapping(
            dateCol = findExactFirst("date", "kuupäev", "transaction_date", "booking_date"),
            timeCol = findExactFirst("time", "kellaaeg"),
            typeCol = findExactFirst("type", "tx_type", "direction", "d/c"),
            amountCol = findExactFirst("amount", "summa", "value", "total"),
            currencyCol = findExactFirst("currency", "valuuta", "curr"),
            categoryCol = findExactFirst("category", "kategooria"),
            accountCol = findExactFirst("account", "source_account", "konto", "wallet"),
            targetAccountCol = findExactFirst("target_account", "destination_account", "to_account"),
            targetAmountCol = findExactFirst("target_amount", "credited_amount", "destination_amount"),
            targetCurrencyCol = findExactFirst("target_currency", "destination_currency"),
            transferFeeCol = findExactFirst("transfer_fee", "fee"),
            paymentMethodCol = findExactFirst("payment_method", "payment", "method"),
            merchantCol = findExactFirst("merchant", "payee", "beneficiary", "counterparty", "description", "selgitus", "title"),
            notesCol = findExactFirst("notes", "note", "memo", "comment", "details"),
            tagsCol = findExactFirst("tags", "tag"),
            referenceCol = findExactFirst("external_reference", "reference", "ref"),
            splitsCol = findExactFirst("splits", "split_allocations")
        )

        val isWalletV3 = norm.contains("target_account") || norm.contains("splits") ||
            (norm.contains("merchant") && norm.contains("tags") && norm.contains("currency"))
        val isSaldori = norm.contains("date") && norm.contains("amount") &&
            norm.contains("category") && norm.contains("account") &&
            (norm.contains("payment_method") || norm.contains("payment"))

        val formatName = when {
            isWalletV3 -> "Wallet CSV"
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
                errorCount = 0,
                acceptedCount = 0
            )
        }

        val headers = rawRows.first().map { it.trim() }
        val (detectedFormat, autoMap) = autoDetectMapping(headers)
        val mapping = customMapping ?: autoMap

        val existingAccountByName = existingAccounts.associateBy { it.name.trim().lowercase() }
        val existingAccNameById = existingAccounts.associate { it.id to it.name.trim().lowercase() }
        val existingCatKeys = existingCategories.map { "${it.name.trim().lowercase()}|${it.type.name}" }.toSet()

        // Existing transaction signatures INCLUDE account name so identical purchases on different accounts are preserved!
        val existingSignatures = existingTransactions.map { tx ->
            val ldt = Instant.ofEpochMilli(tx.timestampEpochMs).atZone(zoneId).toLocalDateTime()
            txSignature(
                date = ldt.toLocalDate(),
                hour = ldt.hour,
                minute = ldt.minute,
                type = tx.type,
                amountMinor = tx.amountMinor,
                currency = tx.currencyCode,
                accountName = existingAccNameById[tx.accountId].orEmpty(),
                targetAccountName = tx.targetAccountId?.let { existingAccNameById[it] }.orEmpty(),
                merchant = tx.merchant,
                notes = tx.notes,
                reference = tx.externalReference
            )
        }.toSet()
        val seenInFileSignatures = mutableSetOf<String>()

        val missingAccounts = linkedSetOf<String>()
        val missingCategories = linkedSetOf<Pair<String, TransactionType>>()

        val parsedRows = rawRows.drop(1).mapIndexed { index, raw ->
            val rowNum = index + 2
            val errors = linkedMapOf<String, String>()
            val diagnostics = mutableListOf<CsvFieldDiagnostic>()

            fun addErr(col: String, rawVal: String, msg: String, fix: String = "") {
                errors[col] = msg
                diagnostics += CsvFieldDiagnostic(col, rawVal, msg, fix)
            }

            fun cell(col: Int): String = if (col in raw.indices) raw[col].trim() else ""

            // Date (with ambiguity check for slash formats like 03/04/2026)
            val dateRaw = cell(mapping.dateCol)
            val (parsedDate, dateAmbiguous) = parseDateWithAmbiguityCheck(dateRaw)
            if (parsedDate == null) {
                addErr(
                    "date",
                    dateRaw,
                    if (dateRaw.isBlank()) "Row $rowNum: Missing date" else "Row $rowNum: Unrecognised date '$dateRaw'",
                    "Use ISO format YYYY-MM-DD (e.g. 2026-11-02)"
                )
            } else if (dateAmbiguous) {
                addErr(
                    "date",
                    dateRaw,
                    "Row $rowNum: Ambiguous date '$dateRaw' (could be DD/MM or MM/DD)",
                    "Convert to unambiguous YYYY-MM-DD"
                )
            }

            // Time (optional, defaults to 12:00)
            val timeRaw = cell(mapping.timeCol)
            val parsedTime = if (timeRaw.isBlank()) LocalTime.of(12, 0) else parseTime(timeRaw) ?: run {
                addErr("time", timeRaw, "Row $rowNum: Invalid time '$timeRaw'", "Use 24-hour HH:mm (e.g. 14:30)")
                LocalTime.of(12, 0)
            }

            // Currency
            val currency = cell(mapping.currencyCol).uppercase().take(3).ifBlank { defaultCurrency }

            // Amount
            val amountRaw = cell(mapping.amountCol)
            val signedMinor = MoneyMath.parseToMinorUnits(amountRaw, currency)
            if (signedMinor == null || signedMinor == 0L) {
                addErr(
                    "amount",
                    amountRaw,
                    if (amountRaw.isBlank()) "Row $rowNum: Missing amount" else "Row $rowNum: Invalid amount '$amountRaw'",
                    "Provide a valid non-zero decimal number"
                )
            }

            // Type
            val typeRaw = cell(mapping.typeCol).lowercase()
            val txType = when {
                typeRaw in listOf("income", "credit", "cr", "c", "in", "laekumine", "+") -> TransactionType.INCOME
                typeRaw in listOf("expense", "debit", "dr", "d", "out", "makse", "-") -> TransactionType.EXPENSE
                typeRaw in listOf("transfer", "ülekanne") -> TransactionType.TRANSFER
                typeRaw in listOf("adjustment", "reconcile", "reconciliation", "korrigeerimine") -> TransactionType.ADJUSTMENT
                typeRaw.isNotBlank() -> {
                    addErr(
                        "type",
                        typeRaw,
                        "Row $rowNum: Unknown type '$typeRaw'",
                        "Use expense, income, transfer, or adjustment"
                    )
                    TransactionType.EXPENSE
                }
                signedMinor != null && signedMinor > 0L && mapping.typeCol < 0 -> TransactionType.INCOME
                else -> TransactionType.EXPENSE
            }

            // Preserve signed amount for ADJUSTMENT; use positive magnitude for EXPENSE/INCOME/TRANSFER
            val finalAmountMinor = if (txType == TransactionType.ADJUSTMENT) {
                signedMinor ?: 0L
            } else {
                abs(signedMinor ?: 0L)
            }

            val accountRaw = cell(mapping.accountCol)
            val accountName = accountRaw.ifBlank {
                if (mapping.accountCol >= 0) {
                    addErr("account", accountRaw, "Row $rowNum: Missing account name", "Specify an account or map one in preview")
                    ""
                } else {
                    existingAccounts.firstOrNull()?.name ?: "Main Bank"
                }
            }

            // Transfer target fields & strict validation (never silently use a fallback destination!)
            val targetAccountName = cell(mapping.targetAccountCol)
            val targetCurrency = cell(mapping.targetCurrencyCol).uppercase().take(3).ifBlank {
                existingAccountByName[targetAccountName.trim().lowercase()]?.currencyCode ?: currency
            }
            val targetAmountRaw = cell(mapping.targetAmountCol)
            val targetAmountMinor = if (targetAmountRaw.isNotBlank()) {
                val parsedTarget = MoneyMath.parseToMinorUnits(targetAmountRaw, targetCurrency)
                if (parsedTarget == null || parsedTarget <= 0L) {
                    addErr("target_amount", targetAmountRaw, "Row $rowNum: Invalid transfer credited amount '$targetAmountRaw'", "Enter a positive amount")
                    null
                } else parsedTarget
            } else if (txType == TransactionType.TRANSFER && targetCurrency.equals(currency, true)) {
                finalAmountMinor
            } else null

            val feeRaw = cell(mapping.transferFeeCol)
            val transferFeeMinor = if (feeRaw.isNotBlank()) {
                val parsedFee = MoneyMath.parseToMinorUnits(feeRaw, currency)
                if (parsedFee == null || parsedFee < 0L) {
                    addErr("transfer_fee", feeRaw, "Row $rowNum: Invalid transfer fee '$feeRaw'", "Fee must be zero or positive")
                    0L
                } else parsedFee
            } else 0L

            if (txType == TransactionType.TRANSFER) {
                if (targetAccountName.isBlank()) {
                    addErr(
                        "target_account",
                        targetAccountName,
                        "Row $rowNum: Transfer is missing destination account (target_account)",
                        "Provide target_account or edit row before importing"
                    )
                } else if (targetAccountName.equals(accountName, ignoreCase = true)) {
                    addErr(
                        "target_account",
                        targetAccountName,
                        "Row $rowNum: Transfer source and destination accounts are identical ('$accountName')",
                        "Choose two different accounts"
                    )
                }
                if (!targetCurrency.equals(currency, ignoreCase = true) && (targetAmountMinor == null || targetAmountMinor <= 0L)) {
                    addErr(
                        "target_amount",
                        targetAmountRaw,
                        "Row $rowNum: Cross-currency transfer ($currency -> $targetCurrency) requires target_amount",
                        "Provide the exact credited amount in $targetCurrency"
                    )
                }
            }

            val categoryName = cell(mapping.categoryCol)
            val paymentMethod = PaymentMethod.fromRaw(cell(mapping.paymentMethodCol))
            val notes = cell(mapping.notesCol)
            val merchant = cell(mapping.merchantCol).ifBlank {
                if (notes.isNotBlank() && notes.length <= 40 && !notes.contains('\n')) notes else categoryName
            }
            val tagsCsv = cell(mapping.tagsCol)
            val externalRef = cell(mapping.referenceCol).takeIf { it.isNotBlank() }

            // Parse optional split allocations (`Category:Amount;Category2:Amount2`)
            val splitsRaw = cell(mapping.splitsCol)
            val parsedSplits = if (splitsRaw.isNotBlank()) {
                val list = mutableListOf<CsvSplitItem>()
                var splitSum = 0L
                splitsRaw.split(";").filter { it.isNotBlank() }.forEach { part ->
                    val colon = part.lastIndexOf(':')
                    if (colon <= 0) {
                        addErr("splits", splitsRaw, "Row $rowNum: Malformed split token '$part'", "Use 'Category:Amount;Category2:Amount2'")
                    } else {
                        val spCat = part.substring(0, colon).trim()
                        val spAmtRaw = part.substring(colon + 1).trim()
                        val spAmt = MoneyMath.parseToMinorUnits(spAmtRaw, currency)
                        if (spCat.isBlank() || spAmt == null || spAmt <= 0L) {
                            addErr("splits", part, "Row $rowNum: Invalid split '$part'", "Provide category name and positive amount")
                        } else {
                            list += CsvSplitItem(spCat, spAmt)
                            splitSum += spAmt
                        }
                    }
                }
                if (list.isNotEmpty() && splitSum != finalAmountMinor) {
                    addErr(
                        "splits",
                        splitsRaw,
                        "Row $rowNum: Split amounts sum to ${MoneyMath.format(splitSum, currency)} instead of ${MoneyMath.format(finalAmountMinor, currency)}",
                        "Adjust split amounts to equal the row total"
                    )
                }
                list
            } else emptyList()

            if (accountName.isNotBlank() && accountName.trim().lowercase() !in existingAccountByName) {
                missingAccounts.add(accountName)
            }
            if (targetAccountName.isNotBlank() && targetAccountName.trim().lowercase() !in existingAccountByName) {
                missingAccounts.add(targetAccountName)
            }
            if (categoryName.isNotBlank() && (txType == TransactionType.EXPENSE || txType == TransactionType.INCOME)) {
                if ("${categoryName.trim().lowercase()}|${txType.name}" !in existingCatKeys) {
                    missingCategories.add(categoryName to txType)
                }
            }
            parsedSplits.forEach { sp ->
                if (txType == TransactionType.EXPENSE || txType == TransactionType.INCOME) {
                    if ("${sp.categoryName.trim().lowercase()}|${txType.name}" !in existingCatKeys) {
                        missingCategories.add(sp.categoryName to txType)
                    }
                }
            }

            var isDup = false
            var dupSource = ""
            if (parsedDate != null && finalAmountMinor != 0L && accountName.isNotBlank()) {
                val sig = txSignature(
                    date = parsedDate,
                    hour = parsedTime.hour,
                    minute = parsedTime.minute,
                    type = txType,
                    amountMinor = finalAmountMinor,
                    currency = currency,
                    accountName = accountName,
                    targetAccountName = targetAccountName,
                    merchant = merchant,
                    notes = notes,
                    reference = externalRef
                )
                when {
                    sig in existingSignatures -> {
                        isDup = true
                        dupSource = "existing"
                    }
                    sig in seenInFileSignatures -> {
                        isDup = true
                        dupSource = "in-file"
                    }
                    else -> seenInFileSignatures.add(sig)
                }
            }

            CsvParsedRow(
                rowNumber = rowNum,
                rawValues = raw,
                date = parsedDate,
                time = parsedTime,
                type = txType,
                amountMinor = finalAmountMinor,
                currencyCode = currency,
                categoryName = categoryName,
                accountName = accountName,
                targetAccountName = targetAccountName,
                targetAmountMinor = targetAmountMinor,
                targetCurrencyCode = targetCurrency,
                transferFeeMinor = transferFeeMinor,
                paymentMethod = paymentMethod,
                merchant = merchant,
                notes = notes,
                tagsCsv = tagsCsv,
                externalReference = externalRef,
                splits = parsedSplits,
                isDuplicate = isDup,
                duplicateSource = dupSource,
                fieldErrors = errors,
                diagnostics = diagnostics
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
            acceptedCount = parsedRows.count { it.isValid && !it.isDuplicate },
            includesOpeningBalances = false
        )
    }

    /**
     * Exports transactions in backward-compatible Wallet CSV v3 interchange format preserving:
     * transfers (both accounts, both amounts/currencies, fees), signed adjustments, splits,
     * timestamps, references, tags, and RFC-4180 escaped multiline notes.
     */
    fun exportToCsv(
        transactions: List<TransactionEntity>,
        accounts: Map<Long, AccountEntity>,
        categories: Map<Long, CategoryEntity>,
        splitsByTxId: Map<Long, List<TransactionSplitEntity>> = emptyMap(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val sb = StringBuilder()
        sb.appendLine(WALLET_CSV_HEADER)
        val dateFmt = DateTimeFormatter.ISO_LOCAL_DATE
        val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

        transactions.forEach { tx ->
            val ldt = Instant.ofEpochMilli(tx.timestampEpochMs).atZone(zoneId).toLocalDateTime()
            val amountStr = MoneyMath.minorToBigDecimal(tx.amountMinor, tx.currencyCode).toPlainString()
            val catName = tx.categoryId?.let { categories[it]?.name }.orEmpty()
            val accName = accounts[tx.accountId]?.name.orEmpty()
            val targetAccName = tx.targetAccountId?.let { accounts[it]?.name }.orEmpty()
            val targetCur = tx.targetCurrencyCode.orEmpty()
            val targetAmtStr = tx.targetAmountMinor?.let {
                MoneyMath.minorToBigDecimal(it, targetCur.ifBlank { tx.currencyCode }).toPlainString()
            }.orEmpty()
            val feeStr = if (tx.transferFeeMinor > 0L) {
                MoneyMath.minorToBigDecimal(tx.transferFeeMinor, tx.currencyCode).toPlainString()
            } else ""

            val splitsStr = splitsByTxId[tx.id].orEmpty().joinToString(";") { sp ->
                val spCat = categories[sp.categoryId]?.name ?: "Uncategorised"
                val spAmt = MoneyMath.minorToBigDecimal(sp.amountMinor, tx.currencyCode).toPlainString()
                "$spCat:$spAmt"
            }

            val cols = listOf(
                ldt.toLocalDate().format(dateFmt),
                ldt.toLocalTime().format(timeFmt),
                tx.type.name.lowercase(),
                amountStr,
                tx.currencyCode,
                catName,
                accName,
                targetAccName,
                targetAmtStr,
                targetCur,
                feeStr,
                tx.paymentMethod.name.lowercase(),
                tx.merchant,
                tx.notes,
                tx.tagsCsv,
                tx.externalReference.orEmpty(),
                splitsStr
            )
            sb.appendLine(cols.joinToString(",") { escapeCsvCell(it) })
        }
        return sb.toString()
    }

    private fun escapeCsvCell(value: String): String {
        return if (value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }

    private fun parseDateWithAmbiguityCheck(raw: String): Pair<LocalDate?, Boolean> {
        if (raw.isBlank()) return null to false
        val cleaned = raw.trim().substringBefore('T').substringBefore(' ')
        runCatching { return LocalDate.parse(cleaned, ISO_DATE) to false }
        runCatching { return LocalDate.parse(cleaned, YMD_SLASH) to false }
        runCatching { return LocalDate.parse(cleaned, DMY_DOT) to false }

        // Slash dates like 03/04/2026 are genuinely ambiguous when both parts <= 12 and differ!
        val slashMatch = Regex("^(\\d{2})/(\\d{2})/(\\d{4})$").matchEntire(cleaned)
        if (slashMatch != null) {
            val a = slashMatch.groupValues[1].toInt()
            val b = slashMatch.groupValues[2].toInt()
            if (a <= 12 && b <= 12 && a != b) {
                val parsed = runCatching { LocalDate.parse(cleaned, DMY_SLASH) }.getOrNull()
                return parsed to true
            }
            if (a > 12) runCatching { return LocalDate.parse(cleaned, DMY_SLASH) to false }
            if (b > 12) runCatching { return LocalDate.parse(cleaned, MDY_SLASH) to false }
            runCatching { return LocalDate.parse(cleaned, DMY_SLASH) to false }
        }
        return null to false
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
        accountName: String,
        targetAccountName: String,
        merchant: String,
        notes: String,
        reference: String?
    ): String {
        val refPart = reference?.trim()?.lowercase().orEmpty()
        return "${date}|${hour}:${minute}|${type.name}|$amountMinor|${currency.uppercase()}|${accountName.trim().lowercase()}|${targetAccountName.trim().lowercase()}|${merchant.trim().lowercase()}|${notes.trim().lowercase()}|$refPart"
    }
}
