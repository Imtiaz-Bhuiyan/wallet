package app.imtiaz.wallet.data.repository

import android.content.Context
import androidx.room.withTransaction
import app.imtiaz.wallet.core.database.WalletDatabase
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.preferences.UserPreferencesRepository
import app.imtiaz.wallet.core.security.WalletCrypto
import app.imtiaz.wallet.domain.*
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Pure HTTPS REST v3 client scoped strictly to Google Drive's private `appDataFolder`.
 * Wallet cannot see or touch any normal user files in Google Drive — only its own encrypted sync blob.
 */
object GoogleDriveAppDataClient {
    const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
    const val SYNC_FILE_NAME = "wallet_sync_v3.walletenc"
    private val json = Json { ignoreUnknownKeys = true }

    fun findSyncFileId(accessToken: String): String? {
        val q = URLEncoder.encode("name='$SYNC_FILE_NAME' and trashed=false", "UTF-8")
        val url = URL("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&fields=files(id,name,modifiedTime)&q=$q")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        val code = conn.responseCode
        val body = if (code in 200..299) {
            conn.inputStream.bufferedReader().use { it.readText() }
        } else {
            val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            throw IllegalStateException("Drive list failed (HTTP $code): ${err.take(180)}")
        }
        conn.disconnect()
        val files = json.parseToJsonElement(body).jsonObject["files"]?.jsonArray.orEmpty()
        return files.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
    }

    fun downloadFile(accessToken: String, fileId: String): ByteArray {
        val url = URL("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            throw IllegalStateException("Drive download failed (HTTP $code)")
        }
        val bytes = conn.inputStream.use { it.readBytes() }
        conn.disconnect()
        return bytes
    }

    fun uploadOrUpdateFile(accessToken: String, existingFileId: String?, encryptedPayload: ByteArray): String {
        if (existingFileId != null) {
            val url = URL("https://www.googleapis.com/upload/drive/v3/files/$existingFileId?uploadType=media")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "PATCH"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Authorization", "Bearer $accessToken")
                setRequestProperty("Content-Type", "application/octet-stream")
            }
            conn.outputStream.use { it.write(encryptedPayload) }
            val code = conn.responseCode
            val body = if (code in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else ""
            conn.disconnect()
            if (code !in 200..299) throw IllegalStateException("Drive update failed (HTTP $code)")
            return existingFileId
        } else {
            val boundary = "wallet_sync_boundary_${System.currentTimeMillis()}"
            val url = URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Authorization", "Bearer $accessToken")
                setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            }
            conn.outputStream.use { out ->
                val writer = OutputStreamWriter(out, Charsets.UTF_8)
                writer.write("--$boundary\r\n")
                writer.write("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                writer.write("""{"name":"$SYNC_FILE_NAME","parents":["appDataFolder"]}""")
                writer.write("\r\n--$boundary\r\n")
                writer.write("Content-Type: application/octet-stream\r\n\r\n")
                writer.flush()
                out.write(encryptedPayload)
                writer.write("\r\n--$boundary--\r\n")
                writer.flush()
            }
            val code = conn.responseCode
            val body = if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                conn.disconnect()
                throw IllegalStateException("Drive upload failed (HTTP $code): ${err.take(180)}")
            }
            conn.disconnect()
            return json.parseToJsonElement(body).jsonObject["id"]?.jsonPrimitive?.contentOrNull ?: ""
        }
    }

    fun deleteFile(accessToken: String, fileId: String) {
        val url = URL("https://www.googleapis.com/drive/v3/files/$fileId")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "DELETE"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        conn.responseCode
        conn.disconnect()
    }
}

sealed class DriveAuthOutcome {
    data class Ready(val accessToken: String) : DriveAuthOutcome()
    data class NeedsConsent(val pendingIntent: android.app.PendingIntent) : DriveAuthOutcome()
    data class Error(val message: String) : DriveAuthOutcome()
}

class CloudSyncRepository(
    private val context: Context,
    private val db: WalletDatabase,
    private val prefs: UserPreferencesRepository
) {
    /**
     * Requests a Google OAuth token scoped ONLY to `drive.appdata`.
     * If the user has already granted consent, returns Ready(accessToken) silently for background sync.
     * If first-time consent is needed, returns NeedsConsent(pendingIntent) for the Activity to launch.
     */
    suspend fun requestDriveAuthorization(): DriveAuthOutcome = withContext(Dispatchers.IO) {
        runCatching {
            val req = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(GoogleDriveAppDataClient.DRIVE_APPDATA_SCOPE)))
                .build()
            val result: AuthorizationResult = suspendCancellableCoroutine { cont ->
                Identity.getAuthorizationClient(context)
                    .authorize(req)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                    .addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
            }
            val pending = result.pendingIntent
            val token = result.accessToken
            when {
                result.hasResolution() && pending != null -> DriveAuthOutcome.NeedsConsent(pending)
                !token.isNullOrBlank() -> DriveAuthOutcome.Ready(token)
                else -> DriveAuthOutcome.Error("Google Drive authorization did not return an access token.")
            }
        }.getOrElse { err ->
            DriveAuthOutcome.Error(
                "Google Drive OAuth setup required or unavailable (${err.message}). See Cloud Sync setup guide below."
            )
        }
    }

    suspend fun saveSyncPassphrase(passphrase: String): Boolean {
        val sealed = WalletCrypto.sealWithKeystore(passphrase) ?: return false
        prefs.setCloudSyncSealedPassphrase(sealed)
        return true
    }

    suspend fun loadSyncPassphrase(): String? {
        val sealed = prefs.current().cloudSyncSealedPassphrase
        if (sealed.isBlank()) return null
        return WalletCrypto.unsealWithKeystore(sealed)
    }

    suspend fun exportLocalEnvelope(): CloudSyncEnvelope = withContext(Dispatchers.IO) {
        val deviceId = prefs.ensureCloudSyncDeviceId()
        val accounts = db.accountDao().getAllAccountsSync()
        val categories = db.categoryDao().getAllSync()
        val accUuidById = accounts.associate { it.id to it.syncUuid }
        val catUuidById = categories.associate { it.id to it.syncUuid }
        val splitsByTxId = db.transactionSplitDao().getAllSync().groupBy { it.transactionId }

        val txs = db.transactionDao().getAllSync().mapNotNull { tx ->
            val accUuid = accUuidById[tx.accountId] ?: return@mapNotNull null
            val syncSplits = splitsByTxId[tx.id].orEmpty().mapNotNull { sp ->
                val spCatUuid = catUuidById[sp.categoryId] ?: return@mapNotNull null
                SyncSplitDto(categorySyncUuid = spCatUuid, amountMinor = sp.amountMinor, note = sp.note)
            }
            SyncTransactionDto(
                syncUuid = tx.syncUuid,
                updatedAtEpochMs = tx.updatedAtEpochMs,
                type = tx.type,
                amountMinor = tx.amountMinor,
                currencyCode = tx.currencyCode,
                accountSyncUuid = accUuid,
                targetAccountSyncUuid = tx.targetAccountId?.let { accUuidById[it] },
                targetAmountMinor = tx.targetAmountMinor,
                targetCurrencyCode = tx.targetCurrencyCode,
                transferFeeMinor = tx.transferFeeMinor,
                transferGroupId = tx.transferGroupId,
                categorySyncUuid = tx.categoryId?.let { catUuidById[it] },
                splits = syncSplits,
                merchant = tx.merchant,
                notes = tx.notes,
                paymentMethod = tx.paymentMethod,
                timestampEpochMs = tx.timestampEpochMs,
                tagsCsv = tx.tagsCsv,
                isReimbursable = tx.isReimbursable,
                isReimbursed = tx.isReimbursed,
                isFavorite = tx.isFavorite,
                isAutoCaptured = tx.isAutoCaptured,
                sourcePackage = tx.sourcePackage,
                externalReference = tx.externalReference,
                createdAtEpochMs = tx.createdAtEpochMs
            )
        }

        CloudSyncEnvelope(
            deviceId = deviceId,
            syncedAtEpochMs = System.currentTimeMillis(),
            accounts = accounts.map {
                SyncAccountDto(
                    syncUuid = it.syncUuid,
                    updatedAtEpochMs = it.updatedAtEpochMs,
                    name = it.name,
                    type = it.type,
                    iconKey = it.iconKey,
                    colorHex = it.colorHex,
                    currencyCode = it.currencyCode,
                    openingBalanceMinor = it.openingBalanceMinor,
                    linkedPackageName = it.linkedPackageName,
                    maskedCardLast4 = it.maskedCardLast4,
                    includeInTotal = it.includeInTotal,
                    isArchived = it.isArchived,
                    isPinned = it.isPinned,
                    sortOrder = it.sortOrder,
                    createdAtEpochMs = it.createdAtEpochMs
                )
            },
            categories = categories.map {
                SyncCategoryDto(
                    syncUuid = it.syncUuid,
                    updatedAtEpochMs = it.updatedAtEpochMs,
                    name = it.name,
                    type = it.type,
                    iconKey = it.iconKey,
                    colorHex = it.colorHex,
                    isSystem = it.isSystem,
                    isArchived = it.isArchived,
                    sortOrder = it.sortOrder
                )
            },
            transactions = txs,
            budgets = db.budgetDao().getAllSync().map { b ->
                SyncBudgetDto(
                    syncUuid = b.syncUuid,
                    updatedAtEpochMs = b.updatedAtEpochMs,
                    name = b.name,
                    amountMinor = b.amountMinor,
                    currencyCode = b.currencyCode,
                    period = b.period,
                    categorySyncUuid = b.categoryId?.let { catUuidById[it] },
                    accountSyncUuid = b.accountId?.let { accUuidById[it] },
                    startEpochDay = b.startEpochDay,
                    endEpochDay = b.endEpochDay,
                    rolloverEnabled = b.rolloverEnabled,
                    alert50 = b.alert50,
                    alert75 = b.alert75,
                    alert90 = b.alert90,
                    alert100 = b.alert100,
                    isActive = b.isActive,
                    createdAtEpochMs = b.createdAtEpochMs
                )
            },
            goals = db.savingsGoalDao().getAllSync().map { g ->
                SyncGoalDto(
                    syncUuid = g.syncUuid,
                    updatedAtEpochMs = g.updatedAtEpochMs,
                    name = g.name,
                    targetAmountMinor = g.targetAmountMinor,
                    currentAmountMinor = g.currentAmountMinor,
                    currencyCode = g.currencyCode,
                    targetDateEpochDay = g.targetDateEpochDay,
                    iconKey = g.iconKey,
                    colorHex = g.colorHex,
                    linkedAccountSyncUuid = g.linkedAccountId?.let { accUuidById[it] },
                    isCompleted = g.isCompleted,
                    createdAtEpochMs = g.createdAtEpochMs
                )
            },
            recurringRules = db.recurringDao().getAllSync().mapNotNull { r ->
                val accUuid = accUuidById[r.accountId] ?: return@mapNotNull null
                SyncRecurringDto(
                    syncUuid = r.syncUuid,
                    updatedAtEpochMs = r.updatedAtEpochMs,
                    title = r.title,
                    type = r.type,
                    amountMinor = r.amountMinor,
                    currencyCode = r.currencyCode,
                    accountSyncUuid = accUuid,
                    targetAccountSyncUuid = r.targetAccountId?.let { accUuidById[it] },
                    categorySyncUuid = r.categoryId?.let { catUuidById[it] },
                    paymentMethod = r.paymentMethod,
                    merchant = r.merchant,
                    notes = r.notes,
                    frequency = r.frequency,
                    intervalCount = r.intervalCount,
                    nextDueEpochDay = r.nextDueEpochDay,
                    endEpochDay = r.endEpochDay,
                    autoPost = r.autoPost,
                    isPaused = r.isPaused,
                    isSubscription = r.isSubscription,
                    createdAtEpochMs = r.createdAtEpochMs
                )
            },
            categorisationRules = db.categorisationRuleDao().getAllSync().mapNotNull { rule ->
                val catUuid = catUuidById[rule.categoryId] ?: return@mapNotNull null
                SyncRuleDto(
                    syncUuid = rule.syncUuid,
                    updatedAtEpochMs = rule.updatedAtEpochMs,
                    name = rule.name,
                    matchType = rule.matchType,
                    pattern = rule.pattern,
                    categorySyncUuid = catUuid,
                    transactionType = rule.transactionType,
                    sourcePackage = rule.sourcePackage,
                    accountSyncUuid = rule.accountId?.let { accUuidById[it] },
                    minAmountMinor = rule.minAmountMinor,
                    maxAmountMinor = rule.maxAmountMinor,
                    priority = rule.priority,
                    isEnabled = rule.isEnabled
                )
            },
            debts = db.extrasDao().getAllDebtsSync().map { d ->
                SyncDebtDto(
                    syncUuid = d.syncUuid,
                    updatedAtEpochMs = d.updatedAtEpochMs,
                    personName = d.personName,
                    direction = d.direction,
                    amountMinor = d.amountMinor,
                    settledAmountMinor = d.settledAmountMinor,
                    currencyCode = d.currencyCode,
                    accountSyncUuid = d.accountId?.let { accUuidById[it] },
                    dueEpochDay = d.dueEpochDay,
                    note = d.note,
                    isSettled = d.isSettled,
                    createdAtEpochMs = d.createdAtEpochMs
                )
            },
            tombstones = db.extrasDao().getAllTombstonesSync()
        )
    }

    /**
     * Atomically applies a merged CloudSyncEnvelope into Room while preserving existing local IDs
     * where possible and cleanly resolving all foreign keys via syncUuid.
     */
    suspend fun applyMergedEnvelope(merged: CloudSyncEnvelope) = withContext(Dispatchers.IO) {
        db.withTransaction {
            val existingAccByUuid = db.accountDao().getAllAccountsSync().associateBy { it.syncUuid }
            val existingCatByUuid = db.categoryDao().getAllSync().associateBy { it.syncUuid }
            val existingTxByUuid = db.transactionDao().getAllSync().associateBy { it.syncUuid }
            val existingBudgetByUuid = db.budgetDao().getAllSync().associateBy { it.syncUuid }
            val existingGoalByUuid = db.savingsGoalDao().getAllSync().associateBy { it.syncUuid }
            val existingRecByUuid = db.recurringDao().getAllSync().associateBy { it.syncUuid }
            val existingRuleByUuid = db.categorisationRuleDao().getAllSync().associateBy { it.syncUuid }
            val existingDebtByUuid = db.extrasDao().getAllDebtsSync().associateBy { it.syncUuid }

            val mergedAccUuids = merged.accounts.map { it.syncUuid }.toSet()
            val mergedCatUuids = merged.categories.map { it.syncUuid }.toSet()
            val mergedTxUuids = merged.transactions.map { it.syncUuid }.toSet()
            val mergedBudgetUuids = merged.budgets.map { it.syncUuid }.toSet()
            val mergedGoalUuids = merged.goals.map { it.syncUuid }.toSet()
            val mergedRecUuids = merged.recurringRules.map { it.syncUuid }.toSet()
            val mergedRuleUuids = merged.categorisationRules.map { it.syncUuid }.toSet()
            val mergedDebtUuids = merged.debts.map { it.syncUuid }.toSet()

            // Upsert accounts and map syncUuid -> localId
            val accIdByUuid = mutableMapOf<String, Long>()
            merged.accounts.forEach { dto ->
                val localId = existingAccByUuid[dto.syncUuid]?.id ?: 0L
                val id = db.accountDao().insert(
                    AccountEntity(
                        id = localId,
                        name = dto.name,
                        type = dto.type,
                        iconKey = dto.iconKey,
                        colorHex = dto.colorHex,
                        currencyCode = dto.currencyCode,
                        openingBalanceMinor = dto.openingBalanceMinor,
                        linkedPackageName = dto.linkedPackageName,
                        maskedCardLast4 = dto.maskedCardLast4,
                        includeInTotal = dto.includeInTotal,
                        isArchived = dto.isArchived,
                        isPinned = dto.isPinned,
                        sortOrder = dto.sortOrder,
                        createdAtEpochMs = dto.createdAtEpochMs,
                        syncUuid = dto.syncUuid,
                        updatedAtEpochMs = dto.updatedAtEpochMs
                    )
                )
                accIdByUuid[dto.syncUuid] = id
            }
            existingAccByUuid.values.filter { it.syncUuid !in mergedAccUuids }.forEach { db.accountDao().delete(it) }

            // Upsert categories and map syncUuid -> localId
            val catIdByUuid = mutableMapOf<String, Long>()
            merged.categories.forEach { dto ->
                val localId = existingCatByUuid[dto.syncUuid]?.id ?: 0L
                val id = db.categoryDao().insert(
                    CategoryEntity(
                        id = localId,
                        name = dto.name,
                        type = dto.type,
                        iconKey = dto.iconKey,
                        colorHex = dto.colorHex,
                        isSystem = dto.isSystem,
                        isArchived = dto.isArchived,
                        sortOrder = dto.sortOrder,
                        syncUuid = dto.syncUuid,
                        updatedAtEpochMs = dto.updatedAtEpochMs
                    )
                )
                catIdByUuid[dto.syncUuid] = id
            }
            existingCatByUuid.values.filter { it.syncUuid !in mergedCatUuids }.forEach { db.categoryDao().delete(it) }

            val fallbackAccId = accIdByUuid.values.firstOrNull() ?: 1L

            // Upsert transactions AND their split allocations atomically
            merged.transactions.forEach { dto ->
                val localId = existingTxByUuid[dto.syncUuid]?.id ?: 0L
                val accId = accIdByUuid[dto.accountSyncUuid] ?: fallbackAccId
                val txId = db.transactionDao().insert(
                    TransactionEntity(
                        id = localId,
                        type = dto.type,
                        amountMinor = dto.amountMinor,
                        currencyCode = dto.currencyCode,
                        accountId = accId,
                        targetAccountId = dto.targetAccountSyncUuid?.let { accIdByUuid[it] },
                        targetAmountMinor = dto.targetAmountMinor,
                        targetCurrencyCode = dto.targetCurrencyCode,
                        transferFeeMinor = dto.transferFeeMinor,
                        transferGroupId = dto.transferGroupId,
                        categoryId = dto.categorySyncUuid?.let { catIdByUuid[it] },
                        merchant = dto.merchant,
                        notes = dto.notes,
                        paymentMethod = dto.paymentMethod,
                        timestampEpochMs = dto.timestampEpochMs,
                        tagsCsv = dto.tagsCsv,
                        isReimbursable = dto.isReimbursable,
                        isReimbursed = dto.isReimbursed,
                        isFavorite = dto.isFavorite,
                        isAutoCaptured = dto.isAutoCaptured,
                        sourcePackage = dto.sourcePackage,
                        externalReference = dto.externalReference,
                        createdAtEpochMs = dto.createdAtEpochMs,
                        updatedAtEpochMs = dto.updatedAtEpochMs,
                        syncUuid = dto.syncUuid
                    )
                )
                db.transactionSplitDao().deleteForTransaction(txId)
                val restoredSplits = dto.splits.mapNotNull { sp ->
                    val cid = catIdByUuid[sp.categorySyncUuid] ?: return@mapNotNull null
                    TransactionSplitEntity(transactionId = txId, categoryId = cid, amountMinor = sp.amountMinor, note = sp.note)
                }
                if (restoredSplits.isNotEmpty()) {
                    db.transactionSplitDao().insertAll(restoredSplits)
                }
            }
            existingTxByUuid.values.filter { it.syncUuid !in mergedTxUuids }.forEach {
                db.transactionSplitDao().deleteForTransaction(it.id)
                db.transactionDao().delete(it)
            }

            // Budgets
            merged.budgets.forEach { dto ->
                val localId = existingBudgetByUuid[dto.syncUuid]?.id ?: 0L
                db.budgetDao().insert(
                    BudgetEntity(
                        id = localId,
                        name = dto.name,
                        amountMinor = dto.amountMinor,
                        currencyCode = dto.currencyCode,
                        period = dto.period,
                        categoryId = dto.categorySyncUuid?.let { catIdByUuid[it] },
                        accountId = dto.accountSyncUuid?.let { accIdByUuid[it] },
                        startEpochDay = dto.startEpochDay,
                        endEpochDay = dto.endEpochDay,
                        rolloverEnabled = dto.rolloverEnabled,
                        alert50 = dto.alert50,
                        alert75 = dto.alert75,
                        alert90 = dto.alert90,
                        alert100 = dto.alert100,
                        isActive = dto.isActive,
                        createdAtEpochMs = dto.createdAtEpochMs,
                        syncUuid = dto.syncUuid,
                        updatedAtEpochMs = dto.updatedAtEpochMs
                    )
                )
            }
            existingBudgetByUuid.values.filter { it.syncUuid !in mergedBudgetUuids }.forEach { db.budgetDao().delete(it) }

            // Goals
            merged.goals.forEach { dto ->
                val localId = existingGoalByUuid[dto.syncUuid]?.id ?: 0L
                db.savingsGoalDao().insert(
                    SavingsGoalEntity(
                        id = localId,
                        name = dto.name,
                        targetAmountMinor = dto.targetAmountMinor,
                        currentAmountMinor = dto.currentAmountMinor,
                        currencyCode = dto.currencyCode,
                        targetDateEpochDay = dto.targetDateEpochDay,
                        iconKey = dto.iconKey,
                        colorHex = dto.colorHex,
                        linkedAccountId = dto.linkedAccountSyncUuid?.let { accIdByUuid[it] },
                        isCompleted = dto.isCompleted,
                        createdAtEpochMs = dto.createdAtEpochMs,
                        syncUuid = dto.syncUuid,
                        updatedAtEpochMs = dto.updatedAtEpochMs
                    )
                )
            }
            existingGoalByUuid.values.filter { it.syncUuid !in mergedGoalUuids }.forEach { db.savingsGoalDao().delete(it) }

            // Recurring rules
            merged.recurringRules.forEach { dto ->
                val localId = existingRecByUuid[dto.syncUuid]?.id ?: 0L
                db.recurringDao().insert(
                    RecurringRuleEntity(
                        id = localId,
                        title = dto.title,
                        type = dto.type,
                        amountMinor = dto.amountMinor,
                        currencyCode = dto.currencyCode,
                        accountId = accIdByUuid[dto.accountSyncUuid] ?: fallbackAccId,
                        targetAccountId = dto.targetAccountSyncUuid?.let { accIdByUuid[it] },
                        categoryId = dto.categorySyncUuid?.let { catIdByUuid[it] },
                        paymentMethod = dto.paymentMethod,
                        merchant = dto.merchant,
                        notes = dto.notes,
                        frequency = dto.frequency,
                        intervalCount = dto.intervalCount,
                        nextDueEpochDay = dto.nextDueEpochDay,
                        endEpochDay = dto.endEpochDay,
                        autoPost = dto.autoPost,
                        isPaused = dto.isPaused,
                        isSubscription = dto.isSubscription,
                        createdAtEpochMs = dto.createdAtEpochMs,
                        syncUuid = dto.syncUuid,
                        updatedAtEpochMs = dto.updatedAtEpochMs
                    )
                )
            }
            existingRecByUuid.values.filter { it.syncUuid !in mergedRecUuids }.forEach { db.recurringDao().delete(it) }

            // Categorisation rules
            merged.categorisationRules.forEach { dto ->
                val catId = catIdByUuid[dto.categorySyncUuid] ?: return@forEach
                val localId = existingRuleByUuid[dto.syncUuid]?.id ?: 0L
                db.categorisationRuleDao().insert(
                    CategorisationRuleEntity(
                        id = localId,
                        name = dto.name,
                        matchType = dto.matchType,
                        pattern = dto.pattern,
                        categoryId = catId,
                        transactionType = dto.transactionType,
                        sourcePackage = dto.sourcePackage,
                        accountId = dto.accountSyncUuid?.let { accIdByUuid[it] },
                        minAmountMinor = dto.minAmountMinor,
                        maxAmountMinor = dto.maxAmountMinor,
                        priority = dto.priority,
                        isEnabled = dto.isEnabled,
                        syncUuid = dto.syncUuid,
                        updatedAtEpochMs = dto.updatedAtEpochMs
                    )
                )
            }
            existingRuleByUuid.values.filter { it.syncUuid !in mergedRuleUuids }.forEach { db.categorisationRuleDao().delete(it) }

            // Debts
            merged.debts.forEach { dto ->
                val localId = existingDebtByUuid[dto.syncUuid]?.id ?: 0L
                db.extrasDao().insertDebt(
                    DebtEntryEntity(
                        id = localId,
                        personName = dto.personName,
                        direction = dto.direction,
                        amountMinor = dto.amountMinor,
                        settledAmountMinor = dto.settledAmountMinor,
                        currencyCode = dto.currencyCode,
                        accountId = dto.accountSyncUuid?.let { accIdByUuid[it] },
                        dueEpochDay = dto.dueEpochDay,
                        note = dto.note,
                        isSettled = dto.isSettled,
                        createdAtEpochMs = dto.createdAtEpochMs,
                        syncUuid = dto.syncUuid,
                        updatedAtEpochMs = dto.updatedAtEpochMs
                    )
                )
            }
            existingDebtByUuid.values.filter { it.syncUuid !in mergedDebtUuids }.forEach { db.extrasDao().deleteDebt(it) }

            // Tombstones
            if (merged.tombstones.isNotEmpty()) {
                db.extrasDao().upsertAllTombstones(merged.tombstones)
            }
        }
    }

    /**
     * Full end-to-end encrypted two-way sync with Google Drive `appDataFolder`.
     */
    suspend fun syncWithGoogleDrive(accessToken: String, passphrase: String): Result<CloudSyncMergeStats> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(passphrase.length >= 6) { "Sync passphrase must be at least 6 characters." }
                val deviceId = prefs.ensureCloudSyncDeviceId()
                val localEnvelope = exportLocalEnvelope()
                val remoteFileId = GoogleDriveAppDataClient.findSyncFileId(accessToken)

                val finalMerge: CloudSyncMergeResult = if (remoteFileId != null) {
                    val encryptedRemote = GoogleDriveAppDataClient.downloadFile(accessToken, remoteFileId)
                    val remoteEnvelope = runCatching {
                        CloudSyncEngine.decryptEnvelope(encryptedRemote, passphrase)
                    }.getOrElse {
                        throw SecurityException("Unable to decrypt cloud sync file. Make sure you entered the exact same Sync Passphrase used on your other device.")
                    }
                    val merged = CloudSyncEngine.mergeEnvelopes(localEnvelope, remoteEnvelope, deviceId)
                    applyMergedEnvelope(merged.merged)
                    merged
                } else {
                    CloudSyncMergeResult(
                        merged = localEnvelope,
                        stats = CloudSyncMergeStats(
                            accountsTotal = localEnvelope.accounts.size,
                            categoriesTotal = localEnvelope.categories.size,
                            transactionsTotal = localEnvelope.transactions.size,
                            pulledChanges = 0,
                            deletedByTombstone = 0
                        )
                    )
                }

                val encryptedMerged = CloudSyncEngine.encryptEnvelope(finalMerge.merged, passphrase)
                GoogleDriveAppDataClient.uploadOrUpdateFile(accessToken, remoteFileId, encryptedMerged)

                val now = System.currentTimeMillis()
                prefs.setCloudSyncEnabled(true)
                prefs.setCloudSyncResult(
                    now,
                    "Synced ${finalMerge.stats.transactionsTotal} tx (${finalMerge.stats.pulledChanges} pulled)"
                )
                finalMerge.stats
            }.onFailure { err ->
                prefs.setCloudSyncResult(0L, "Sync error: ${err.message?.take(120)}")
            }
        }

    suspend fun deleteCloudSyncData(accessToken: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val fileId = GoogleDriveAppDataClient.findSyncFileId(accessToken)
            if (fileId != null) GoogleDriveAppDataClient.deleteFile(accessToken, fileId)
            prefs.setCloudSyncEnabled(false)
            prefs.setCloudSyncResult(0L, "Cloud copy deleted & disconnected")
        }
    }
}
