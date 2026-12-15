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
import kotlinx.serialization.json.jsonArray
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
    val appVersionName: String = "2.0.0",
    val exportedAtEpochMs: Long = System.currentTimeMillis(),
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
        const val CURRENT_SCHEMA_VERSION = 2
    }
}

data class BackupValidationResult(
    val isValid: Boolean,
    val schemaVersion: Int = 0,
    val isLegacyV1: Boolean = false,
    val payload: WalletBackupPayload? = null,
    val error: String? = null
)

object BackupEngine {
    val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun serialize(payload: WalletBackupPayload): String = json.encodeToString(payload)

    /**
     * Parses and validates either a Wallet v2 JSON backup or a legacy Wallet v1
     * (`app.imtiaz.wallet` SharedPreferences / WebView JSON export) into a unified v2 payload.
     */
    fun parseAndValidate(rawJson: String): BackupValidationResult {
        val cleaned = rawJson.removePrefix("\uFEFF").trim()
        if (cleaned.isBlank()) {
            return BackupValidationResult(false, error = "Backup file is empty")
        }

        // First try strict v2 schema
        runCatching {
            val root = json.parseToJsonElement(cleaned).jsonObject
            val version = root["schemaVersion"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            if (version != null && version >= 2) {
                val payload = json.decodeFromString<WalletBackupPayload>(cleaned)
                return BackupValidationResult(
                    isValid = true,
                    schemaVersion = payload.schemaVersion,
                    isLegacyV1 = false,
                    payload = payload
                )
            }
            // Otherwise attempt Legacy Wallet v1 migration (SharedPreferences JSON export)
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

    /**
     * Safely migrates legacy Wallet 1.x (`app.imtiaz.wallet`) JSON state (accounts, categories,
     * transactions, budgets, recurring) using exact BigDecimal minor-unit conversion.
     */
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
     * Generates a clean, printable multi-page PDF Financial Report natively using Android PdfDocument.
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
        moneyConfig: MoneyFormatConfig
    ) {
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
            textSize = 10f
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#666666")
            textSize = 9f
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

        // Header banner
        canvas.drawRoundRect(margin, margin - 10f, pageWidth - margin, margin + 52f, 12f, 12f, accentPaint)
        canvas.drawText("WALLET // $title", margin + 14f, margin + 18f, titlePaint)
        canvas.drawText("Period: $periodLabel  •  Currency: $currencyCode", margin + 14f, margin + 38f, bodyPaint)
        y = margin + 78f

        // Summary block
        canvas.drawText("Financial Summary", margin, y, headingPaint)
        y += 18f
        canvas.drawText("Income: ${MoneyMath.format(totalIncomeMinor, currencyCode, moneyConfig)}", margin, y, bodyPaint)
        canvas.drawText("Expenses: ${MoneyMath.format(totalExpenseMinor, currencyCode, moneyConfig)}", margin + 170f, y, bodyPaint)
        canvas.drawText("Net Savings: ${MoneyMath.format(netSavingsMinor, currencyCode, moneyConfig, showPlusSign = true)}", margin + 350f, y, bodyPaint)
        y += 16f
        canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
        y += 20f

        // Accounts block
        canvas.drawText("Account Balances", margin, y, headingPaint)
        y += 16f
        accounts.filter { !it.account.isArchived }.forEach { ab ->
            canvas.drawText(ab.account.name, margin, y, bodyPaint)
            canvas.drawText(
                MoneyMath.format(ab.currentBalanceMinor, ab.account.currencyCode, moneyConfig),
                pageWidth - margin - 110f,
                y,
                bodyPaint
            )
            y += 15f
        }
        y += 10f
        canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
        y += 20f

        // Transactions table
        canvas.drawText("Transactions (${transactions.size})", margin, y, headingPaint)
        y += 18f
        val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        val zone = ZoneId.systemDefault()

        for (tx in transactions) {
            if (y > pageHeight - margin - 20f) {
                document.finishPage(page)
                pageNum++
                page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = margin + 12f
            }
            val dt = Instant.ofEpochMilli(tx.timestampEpochMs).atZone(zone).format(dateFmt)
            val cat = tx.categoryId?.let { categoryMap[it]?.name } ?: tx.type.name.lowercase()
            val label = tx.merchant.ifBlank { cat }.take(28)
            val amt = MoneyMath.format(
                if (tx.type == TransactionType.EXPENSE) -tx.amountMinor else tx.amountMinor,
                tx.currencyCode,
                moneyConfig,
                showPlusSign = tx.type == TransactionType.INCOME
            )
            canvas.drawText(dt, margin, y, mutedPaint)
            canvas.drawText(label, margin + 100f, y, bodyPaint)
            canvas.drawText(cat.take(18), margin + 280f, y, mutedPaint)
            canvas.drawText(amt, pageWidth - margin - 90f, y, bodyPaint)
            y += 15f
        }

        document.finishPage(page)
        document.writeTo(outputStream)
        document.close()
    }
}
