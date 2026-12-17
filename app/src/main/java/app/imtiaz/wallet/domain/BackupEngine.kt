package app.imtiaz.wallet.domain

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.AccountType
import app.imtiaz.wallet.core.model.MoneyFormatConfig
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.PaymentMethod
import app.imtiaz.wallet.core.model.TransactionType
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
data class WalletBackupPayload(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val appVersionName: String = "3.0.0",
    val exportedAtEpochMs: Long = System.currentTimeMillis(),
    val includesAttachments: Boolean = false,
    val accounts: List<AccountEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val transactions: List<TransactionEntity> = emptyList(),
    val splits: List<TransactionSplitEntity> = emptyList(),
    val budgets: List<BudgetEntity> = emptyList(),
    val goals: List<SavingsGoalEntity> = emptyList(),
    val goalContributions: List<GoalContributionEntity> = emptyList(),
    val recurringRules: List<RecurringRuleEntity> = emptyList(),
    val recurringPriceHistory: List<RecurringPriceHistoryEntity> = emptyList(),
    val categorisationRules: List<CategorisationRuleEntity> = emptyList(),
    val bankApps: List<BankAppConfigEntity> = emptyList(),
    val templates: List<TransactionTemplateEntity> = emptyList(),
    val debts: List<DebtEntryEntity> = emptyList(),
    val preferencesSnapshot: Map<String, String> = emptyMap()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 3
    }
}

data class BackupValidationResult(
    val isValid: Boolean,
    val schemaVersion: Int = 0,
    val isLegacyV1: Boolean = false,
    val payload: WalletBackupPayload? = null,
    val error: String? = null
)

data class PdfCurrencyTotals(
    val currencyCode: String,
    val incomeMinor: Long,
    val expenseMinor: Long,
    val netMinor: Long,
    val transactionCount: Int
)

data class PdfExportResult(
    val transactionCount: Int,
    val pageCount: Int,
    val totalsByCurrency: List<PdfCurrencyTotals>
)

data class PdfTransactionRow(
    val transactionId: Long,
    val dateTimeLabel: String,
    val merchantLabel: String,
    val categoryLabel: String,
    val formattedAmount: String,
    val pageNumber: Int
)

data class PdfReportPlan(
    val title: String,
    val periodLabel: String,
    val totalsByCurrency: List<PdfCurrencyTotals>,
    val activeAccounts: List<AccountWithBalance>,
    val rows: List<PdfTransactionRow>,
    val pageCount: Int
)

object BackupEngine {
    val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun serialize(payload: WalletBackupPayload): String = json.encodeToString(payload)

    /**
     * Parses and validates Wallet v2/v3 JSON backups or legacy Wallet v1 exports.
     * Explicitly rejects unsupported future schemas (> CURRENT_SCHEMA_VERSION).
     */
    fun parseAndValidate(rawJson: String): BackupValidationResult {
        val cleaned = rawJson.removePrefix("\uFEFF").trim()
        if (cleaned.isBlank()) {
            return BackupValidationResult(false, error = "Backup file is empty")
        }

        runCatching {
            val root = json.parseToJsonElement(cleaned).jsonObject
            val version = root["schemaVersion"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            if (version != null) {
                if (version > WalletBackupPayload.CURRENT_SCHEMA_VERSION) {
                    return BackupValidationResult(
                        isValid = false,
                        schemaVersion = version,
                        error = "Unsupported future backup schema v$version (this app supports up to v${WalletBackupPayload.CURRENT_SCHEMA_VERSION}). Please update Wallet before restoring."
                    )
                }
                if (version >= 2) {
                    val payload = json.decodeFromString<WalletBackupPayload>(cleaned)
                    return BackupValidationResult(
                        isValid = true,
                        schemaVersion = payload.schemaVersion,
                        isLegacyV1 = false,
                        payload = payload
                    )
                }
            }
            val migrated = migrateLegacyV1Json(root)
            if (migrated != null) {
                return BackupValidationResult(
                    isValid = true,
                    schemaVersion = 1,
                    isLegacyV1 = true,
                    payload = migrated
                )
            }
        }.onFailure { err ->
            return BackupValidationResult(false, error = "Corrupted or unsupported JSON: ${err.message}")
        }

        return BackupValidationResult(false, error = "Unrecognised Wallet backup structure")
    }

    fun migrateLegacyV1Json(root: JsonObject): WalletBackupPayload? {
        val rawAccounts = root["accounts"] as? JsonArray
        val rawTx = root["transactions"] as? JsonArray
        if (rawAccounts == null && rawTx == null) return null

        val accountIdMap = mutableMapOf<String, Long>()
        var nextAccId = 1L
        val accounts = rawAccounts.orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val legacyId = obj["id"]?.jsonPrimitive?.contentOrNull ?: nextAccId.toString()
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Account $nextAccId" }
            val currency = obj["currency"]?.jsonPrimitive?.contentOrNull?.uppercase() ?: "EUR"
            val openingStr = obj["openingBalance"]?.jsonPrimitive?.contentOrNull
                ?: obj["balance"]?.jsonPrimitive?.contentOrNull ?: "0"
            val openingMinor = MoneyMath.parseToMinorUnits(openingStr, currency) ?: 0L
            val assignedId = nextAccId++
            accountIdMap[legacyId] = assignedId
            accountIdMap[name.lowercase()] = assignedId
            AccountEntity(
                id = assignedId,
                name = name,
                type = AccountType.BANK,
                currencyCode = currency,
                openingBalanceMinor = openingMinor
            )
        }

        val catKeyMap = mutableMapOf<String, Long>()
        var nextCatId = 1L
        val rawCats = root["categories"] as? JsonArray
        val categories = rawCats.orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { return@mapNotNull null }
            val typeStr = obj["type"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: "expense"
            val type = if (typeStr == "income") TransactionType.INCOME else TransactionType.EXPENSE
            val assignedId = nextCatId++
            val legacyId = obj["id"]?.jsonPrimitive?.contentOrNull
            if (legacyId != null) catKeyMap[legacyId] = assignedId
            catKeyMap["${name.lowercase()}|${type.name}"] = assignedId
            CategoryEntity(id = assignedId, name = name, type = type)
        }.toMutableList()

        val defaultAccId = accounts.firstOrNull()?.id ?: 1L
        val zone = ZoneId.systemDefault()
        val transactions = rawTx.orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val typeStr = obj["type"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: "expense"
            val type = when (typeStr) {
                "income" -> TransactionType.INCOME
                "transfer" -> TransactionType.TRANSFER
                else -> TransactionType.EXPENSE
            }
            val currency = obj["currency"]?.jsonPrimitive?.contentOrNull?.uppercase() ?: "EUR"
            val amtStr = obj["amount"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val amountMinor = kotlin.math.abs(MoneyMath.parseToMinorUnits(amtStr, currency) ?: return@mapNotNull null)
            val dateStr = obj["date"]?.jsonPrimitive?.contentOrNull
            val timeStr = obj["time"]?.jsonPrimitive?.contentOrNull
            val timestamp = runCatching {
                val d = LocalDate.parse(dateStr ?: LocalDate.now().toString())
                val t = if (!timeStr.isNullOrBlank()) LocalTime.parse(timeStr.take(5)) else LocalTime.of(12, 0)
                LocalDateTime.of(d, t).atZone(zone).toInstant().toEpochMilli()
            }.getOrDefault(System.currentTimeMillis())

            val accRef = obj["accountId"]?.jsonPrimitive?.contentOrNull
                ?: obj["account"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase()
            val accId = accountIdMap[accRef] ?: defaultAccId

            val catName = obj["category"]?.jsonPrimitive?.contentOrNull?.trim()
            val catRef = obj["categoryId"]?.jsonPrimitive?.contentOrNull
            val catId = when {
                catRef != null && catKeyMap.containsKey(catRef) -> catKeyMap[catRef]
                !catName.isNullOrBlank() -> {
                    val key = "${catName.lowercase()}|${if (type == TransactionType.INCOME) "INCOME" else "EXPENSE"}"
                    catKeyMap[key] ?: run {
                        val newId = nextCatId++
                        categories += CategoryEntity(
                            id = newId,
                            name = catName,
                            type = if (type == TransactionType.INCOME) TransactionType.INCOME else TransactionType.EXPENSE
                        )
                        catKeyMap[key] = newId
                        newId
                    }
                }
                else -> null
            }

            TransactionEntity(
                type = type,
                amountMinor = amountMinor,
                currencyCode = currency,
                accountId = accId,
                categoryId = catId,
                merchant = obj["merchant"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?: obj["title"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?: catName.orEmpty(),
                notes = obj["notes"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                paymentMethod = PaymentMethod.fromRaw(
                    obj["payment_method"]?.jsonPrimitive?.contentOrNull
                        ?: obj["payment"]?.jsonPrimitive?.contentOrNull
                ),
                timestampEpochMs = timestamp
            )
        }

        return WalletBackupPayload(
            schemaVersion = 1,
            appVersionName = "1.x-migrated",
            accounts = accounts.ifEmpty { listOf(AccountEntity(id = 1L, name = "Migrated Account")) },
            categories = categories,
            transactions = transactions
        )
    }

    /**
     * Builds the exact deterministic multi-page A4 layout plan for PDF export so pagination,
     * row coverage, and per-currency reconciled totals are shared and directly testable.
     */
    fun buildPdfReportPlan(
        title: String,
        periodLabel: String,
        currencyCode: String,
        totalIncomeMinor: Long,
        totalExpenseMinor: Long,
        netSavingsMinor: Long,
        accounts: List<AccountWithBalance>,
        transactions: List<TransactionEntity>,
        categoryMap: Map<Long, CategoryEntity>,
        moneyConfig: MoneyFormatConfig,
        splitsByTxId: Map<Long, List<TransactionSplitEntity>> = emptyMap(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): PdfReportPlan {
        val currencyTotals = transactions
            .groupBy { it.currencyCode.uppercase() }
            .map { (cur, list) ->
                val inc = list.sumOf { AccountingEngine.incomeForTransaction(it) }
                val exp = list.sumOf { AccountingEngine.spendingForTransaction(it) }
                PdfCurrencyTotals(cur, inc, exp, inc - exp, list.size)
            }
            .ifEmpty {
                listOf(PdfCurrencyTotals(currencyCode.uppercase(), totalIncomeMinor, totalExpenseMinor, netSavingsMinor, 0))
            }

        val activeAccounts = accounts.filter { !it.account.isArchived }
        val pageHeight = 842f
        val margin = 40f
        var pageNum = 1
        var y = margin + 76f + 18f // banner + summary heading

        currencyTotals.forEach { _ ->
            if (y > pageHeight - margin - 24f) {
                pageNum++
                y = margin + 12f
            }
            y += 15f
        }
        y += 24f + 16f // divider + accounts heading
        activeAccounts.forEach { _ ->
            if (y > pageHeight - margin - 24f) {
                pageNum++
                y = margin + 12f
            }
            y += 14f
        }
        y += 26f + 18f // divider + transactions heading

        val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        val plannedRows = ArrayList<PdfTransactionRow>(transactions.size)
        for (tx in transactions) {
            if (y > pageHeight - margin - 28f) {
                pageNum++
                y = margin + 12f
            }
            val dt = Instant.ofEpochMilli(tx.timestampEpochMs).atZone(zoneId).format(dateFmt)
            val txSplits = splitsByTxId[tx.id].orEmpty()
            val catLabel = when {
                txSplits.isNotEmpty() -> "Split (${txSplits.size})"
                tx.type == TransactionType.TRANSFER -> if (tx.transferFeeMinor > 0L) "Transfer+Fee" else "Transfer"
                else -> tx.categoryId?.let { categoryMap[it]?.name } ?: "Uncategorised"
            }
            val label = tx.merchant.ifBlank { catLabel }.take(28)
            val signedAmt = when (tx.type) {
                TransactionType.EXPENSE -> -tx.amountMinor
                TransactionType.INCOME -> tx.amountMinor
                TransactionType.TRANSFER -> tx.amountMinor
                TransactionType.ADJUSTMENT -> tx.amountMinor
            }
            val amt = MoneyMath.format(
                signedAmt,
                tx.currencyCode,
                moneyConfig,
                showPlusSign = tx.type == TransactionType.INCOME || tx.type == TransactionType.ADJUSTMENT
            )
            plannedRows += PdfTransactionRow(
                transactionId = tx.id,
                dateTimeLabel = dt,
                merchantLabel = label,
                categoryLabel = catLabel.take(18),
                formattedAmount = amt,
                pageNumber = pageNum
            )
            y += 14f
        }

        return PdfReportPlan(
            title = title,
            periodLabel = periodLabel,
            totalsByCurrency = currencyTotals,
            activeAccounts = activeAccounts,
            rows = plannedRows,
            pageCount = pageNum
        )
    }

    /**
     * Generates a complete, uncapped, multi-page A4 PDF financial report reconciling every listed
     * transaction per currency (including transfer fees counted once in spending and split labels).
     */
    fun writePdfReport(
        outputStream: OutputStream,
        title: String,
        periodLabel: String,
        currencyCode: String,
        totalIncomeMinor: Long,
        totalExpenseMinor: Long,
        netSavingsMinor: Long,
        accounts: List<AccountWithBalance>,
        transactions: List<TransactionEntity>,
        categoryMap: Map<Long, CategoryEntity>,
        moneyConfig: MoneyFormatConfig,
        splitsByTxId: Map<Long, List<TransactionSplitEntity>> = emptyMap(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): PdfExportResult {
        val plan = buildPdfReportPlan(
            title = title,
            periodLabel = periodLabel,
            currencyCode = currencyCode,
            totalIncomeMinor = totalIncomeMinor,
            totalExpenseMinor = totalExpenseMinor,
            netSavingsMinor = netSavingsMinor,
            accounts = accounts,
            transactions = transactions,
            categoryMap = categoryMap,
            moneyConfig = moneyConfig,
            splitsByTxId = splitsByTxId,
            zoneId = zoneId
        )
        val currencyTotals = plan.totalsByCurrency

        val document = PdfDocument()
        val pageWidth = 595 // A4 @ 72dpi
        val pageHeight = 842
        val margin = 40f

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#171717")
            textSize = 20f
            isFakeBoldText = true
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#171717")
            textSize = 13f
            isFakeBoldText = true
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#333333")
            textSize = 9.5f
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#666666")
            textSize = 8.5f
        }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C7EF59")
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E0E0E0")
            strokeWidth = 1f
        }

        var pageNum = 1
        var page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas: Canvas = page.canvas
        var y = margin + 10f

        fun nextPage() {
            canvas.drawText("Page $pageNum of ${plan.pageCount}", pageWidth - margin - 68f, pageHeight - 18f, mutedPaint)
            document.finishPage(page)
            pageNum++
            page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            canvas = page.canvas
            y = margin + 12f
        }

        // Header banner
        canvas.drawRoundRect(margin, margin - 10f, pageWidth - margin, margin + 52f, 12f, 12f, accentPaint)
        canvas.drawText("WALLET // $title", margin + 14f, margin + 18f, titlePaint)
        canvas.drawText("Scope: $periodLabel  •  ${transactions.size} transactions", margin + 14f, margin + 38f, bodyPaint)
        y = margin + 76f

        // Per-currency reconciled summary (never mixes currencies!)
        canvas.drawText("Reconciled Summary (Transfer fees counted once in spending)", margin, y, headingPaint)
        y += 18f
        currencyTotals.forEach { ct ->
            if (y > pageHeight - margin - 24f) nextPage()
            canvas.drawText(
                "${ct.currencyCode} (${ct.transactionCount}):  In ${MoneyMath.format(ct.incomeMinor, ct.currencyCode, moneyConfig)}  |  Out ${MoneyMath.format(ct.expenseMinor, ct.currencyCode, moneyConfig)}  |  Net ${MoneyMath.format(ct.netMinor, ct.currencyCode, moneyConfig, showPlusSign = true)}",
                margin,
                y,
                bodyPaint
            )
            y += 15f
        }
        y += 6f
        canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
        y += 18f

        // Accounts block
        canvas.drawText("Account Balances", margin, y, headingPaint)
        y += 16f
        plan.activeAccounts.forEach { ab ->
            if (y > pageHeight - margin - 24f) nextPage()
            canvas.drawText("${ab.account.name} (${ab.account.currencyCode})", margin, y, bodyPaint)
            canvas.drawText(
                MoneyMath.format(ab.currentBalanceMinor, ab.account.currencyCode, moneyConfig),
                pageWidth - margin - 110f,
                y,
                bodyPaint
            )
            y += 14f
        }
        y += 8f
        canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
        y += 18f

        // Full uncapped paginated transactions table
        canvas.drawText("Transactions (${plan.rows.size})", margin, y, headingPaint)
        y += 18f

        for (row in plan.rows) {
            if (y > pageHeight - margin - 28f) nextPage()
            canvas.drawText(row.dateTimeLabel, margin, y, mutedPaint)
            canvas.drawText(row.merchantLabel, margin + 96f, y, bodyPaint)
            canvas.drawText(row.categoryLabel, margin + 278f, y, mutedPaint)
            canvas.drawText(row.formattedAmount, pageWidth - margin - 95f, y, bodyPaint)
            y += 14f
        }

        canvas.drawText("Page $pageNum of ${plan.pageCount}", pageWidth - margin - 68f, pageHeight - 18f, mutedPaint)
        document.finishPage(page)
        try {
            document.writeTo(outputStream)
            outputStream.flush()
        } finally {
            document.close()
        }
        return PdfExportResult(
            transactionCount = plan.rows.size,
            pageCount = pageNum,
            totalsByCurrency = currencyTotals
        )
    }
}
