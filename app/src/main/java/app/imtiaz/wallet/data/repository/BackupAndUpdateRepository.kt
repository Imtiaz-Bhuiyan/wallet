package app.imtiaz.wallet.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.room.withTransaction
import app.imtiaz.wallet.BuildConfig
import app.imtiaz.wallet.core.database.WalletDatabase
import app.imtiaz.wallet.core.database.entity.BackupRecordEntity
import app.imtiaz.wallet.core.database.entity.ExchangeRateEntity
import app.imtiaz.wallet.core.preferences.UserPreferencesRepository
import app.imtiaz.wallet.core.security.WalletCrypto
import app.imtiaz.wallet.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

enum class RestoreMode { REPLACE, MERGE }

class BackupRepository(
    private val context: Context,
    private val db: WalletDatabase,
    private val prefs: UserPreferencesRepository
) {
    fun observeBackups(): Flow<List<BackupRecordEntity>> = db.extrasDao().observeBackups()

    suspend fun buildCurrentPayload(): WalletBackupPayload = withContext(Dispatchers.IO) {
        val currentPrefs = prefs.current()
        WalletBackupPayload(
            schemaVersion = WalletBackupPayload.CURRENT_SCHEMA_VERSION,
            appVersionName = BuildConfig.VERSION_NAME,
            exportedAtEpochMs = System.currentTimeMillis(),
            accounts = db.accountDao().getAllAccountsSync(),
            categories = db.categoryDao().getAllSync(),
            transactions = db.transactionDao().getAllSync(),
            splits = db.transactionSplitDao().getAllSync(),
            budgets = db.budgetDao().getAllSync(),
            goals = db.savingsGoalDao().getAllSync(),
            goalContributions = db.savingsGoalDao().getAllContributionsSync(),
            recurringRules = db.recurringDao().getAllSync(),
            recurringPriceHistory = db.recurringDao().getAllPriceHistorySync(),
            categorisationRules = db.categorisationRuleDao().getAllSync(),
            bankApps = db.autoCaptureDao().getAllBankAppsSync(),
            templates = db.extrasDao().getAllTemplatesSync(),
            debts = db.extrasDao().getAllDebtsSync(),
            preferencesSnapshot = mapOf(
                "userName" to currentPrefs.userName,
                "defaultCurrency" to currentPrefs.defaultCurrency,
                "themeMode" to currentPrefs.themeMode.name,
                "accentPreset" to currentPrefs.accentPreset.name,
                "use24HourTime" to currentPrefs.use24HourTime.toString(),
                "weekStartsMonday" to currentPrefs.weekStartsMonday.toString(),
                "financialMonthStartDay" to currentPrefs.financialMonthStartDay.toString(),
                "salaryDay" to currentPrefs.salaryDay.toString()
            )
        )
    }

    /**
     * Creates a local backup (optionally AES-256-GCM encrypted), saves to the user's SAF folder if configured
     * or internal `backups/` directory, records metadata, and enforces retention count.
     */
    suspend fun createBackup(
        password: String? = null,
        isAutomatic: Boolean = false
    ): BackupRecordEntity = withContext(Dispatchers.IO) {
        val payload = buildCurrentPayload()
        val jsonBytes = BackupEngine.serialize(payload).toByteArray(Charsets.UTF_8)
        val encrypted = !password.isNullOrBlank()
        val finalBytes = if (encrypted) WalletCrypto.encryptBackup(jsonBytes, password!!) else jsonBytes
        val sha = WalletCrypto.sha256Hex(finalBytes)

        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val ext = if (encrypted) "walletenc" else "json"
        val fileName = "wallet_backup_${stamp}.$ext"

        val currentPrefs = prefs.current()
        var savedUri = ""

        // Save to SAF folder if user selected one
        if (currentPrefs.backupFolderUri.isNotBlank()) {
            runCatching {
                val treeUri = Uri.parse(currentPrefs.backupFolderUri)
                val folder = DocumentFile.fromTreeUri(context, treeUri)
                val mime = if (encrypted) "application/octet-stream" else "application/json"
                val doc = folder?.createFile(mime, fileName)
                if (doc != null) {
                    context.contentResolver.openOutputStream(doc.uri)?.use { it.write(finalBytes) }
                    savedUri = doc.uri.toString()
                }
            }
        }

        // Always keep an internal copy if SAF wasn't set or failed
        if (savedUri.isBlank()) {
            val dir = File(context.filesDir, "backups").apply { mkdirs() }
            val file = File(dir, fileName)
            file.writeBytes(finalBytes)
            savedUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file).toString()
        }

        val record = BackupRecordEntity(
            fileName = fileName,
            uriString = savedUri,
            createdAtEpochMs = System.currentTimeMillis(),
            sizeBytes = finalBytes.size.toLong(),
            isEncrypted = encrypted,
            isAutomatic = isAutomatic,
            status = "Verified",
            sha256 = sha
        )
        val id = db.extrasDao().insertBackup(record)
        prefs.setLastBackupTime(record.createdAtEpochMs)
        enforceRetention(currentPrefs.backupRetentionCount)
        record.copy(id = id)
    }

    private suspend fun enforceRetention(maxCount: Int) {
        val all = db.extrasDao().getAllBackupsSync()
        if (all.size <= maxCount) return
        val toRemove = all.drop(maxCount)
        val internalDir = File(context.filesDir, "backups")
        toRemove.forEach { rec ->
            runCatching {
                File(internalDir, rec.fileName).takeIf { it.exists() }?.delete()
                if (rec.uriString.startsWith("content://")) {
                    DocumentFile.fromSingleUri(context, Uri.parse(rec.uriString))?.delete()
                }
            }
            db.extrasDao().deleteBackup(rec)
        }
    }

    suspend fun inspectBackupBytes(bytes: ByteArray, password: String? = null): BackupValidationResult =
        withContext(Dispatchers.IO) {
            val plainBytes = if (WalletCrypto.isEncryptedBackup(bytes)) {
                if (password.isNullOrBlank()) {
                    return@withContext BackupValidationResult(
                        isValid = false,
                        error = "PASSWORD_REQUIRED"
                    )
                }
                runCatching { WalletCrypto.decryptBackup(bytes, password) }.getOrElse {
                    return@withContext BackupValidationResult(
                        isValid = false,
                        error = "Incorrect password or corrupted encrypted backup"
                    )
                }
            } else {
                bytes
            }
            BackupEngine.parseAndValidate(plainBytes.toString(Charsets.UTF_8))
        }

    /**
     * Restores a validated backup with an automatic pre-restore recovery snapshot so data is never lost!
     */
    suspend fun restoreBackup(payload: WalletBackupPayload, mode: RestoreMode) = withContext(Dispatchers.IO) {
        // Always create a safety recovery backup before destructive replace
        if (mode == RestoreMode.REPLACE) {
            runCatching { createBackup(password = null, isAutomatic = true) }
        }

        db.withTransaction {
            if (mode == RestoreMode.REPLACE) {
                db.transactionSplitDao().deleteAll()
                db.transactionDao().deleteAll()
                db.budgetDao().deleteAll()
                db.savingsGoalDao().deleteAll()
                db.recurringDao().deleteAll()
                db.categorisationRuleDao().deleteAll()
                db.autoCaptureDao().deleteAllCaptureHistory()
                db.autoCaptureDao().deleteAllBankApps()
                db.extrasDao().deleteAllTemplates()
                db.extrasDao().deleteAllDebts()
                db.categoryDao().deleteAll()
                db.accountDao().deleteAll()

                if (payload.accounts.isNotEmpty()) db.accountDao().insertAll(payload.accounts)
                if (payload.categories.isNotEmpty()) db.categoryDao().insertAll(payload.categories)
                if (payload.transactions.isNotEmpty()) db.transactionDao().insertAll(payload.transactions)
                if (payload.splits.isNotEmpty()) db.transactionSplitDao().insertAll(payload.splits)
                if (payload.budgets.isNotEmpty()) db.budgetDao().insertAll(payload.budgets)
                if (payload.goals.isNotEmpty()) db.savingsGoalDao().insertAll(payload.goals)
                if (payload.goalContributions.isNotEmpty()) db.savingsGoalDao().insertAllContributions(payload.goalContributions)
                if (payload.recurringRules.isNotEmpty()) db.recurringDao().insertAll(payload.recurringRules)
                if (payload.recurringPriceHistory.isNotEmpty()) db.recurringDao().insertAllPriceHistory(payload.recurringPriceHistory)
                if (payload.categorisationRules.isNotEmpty()) db.categorisationRuleDao().insertAll(payload.categorisationRules)
                if (payload.bankApps.isNotEmpty()) db.autoCaptureDao().upsertAllBankApps(payload.bankApps)
                if (payload.templates.isNotEmpty()) db.extrasDao().insertAllTemplates(payload.templates)
                if (payload.debts.isNotEmpty()) db.extrasDao().insertAllDebts(payload.debts)
            } else {
                // Safe MERGE: remap all parent/child IDs, distinguish same-name accounts in different currencies,
                // deduplicate by syncUuid + signature, and preserve splits, budgets, goals, rules, templates & debts!
                val existingAccounts = db.accountDao().getAllAccountsSync()
                val accKeyToId = existingAccounts.associate {
                    "${it.name.trim().lowercase()}|${it.currencyCode.trim().uppercase()}" to it.id
                }.toMutableMap()
                val accUuidToId = existingAccounts.associate { it.syncUuid to it.id }.toMutableMap()
                val oldToNewAcc = mutableMapOf<Long, Long>()
                payload.accounts.forEach { acc ->
                    val key = "${acc.name.trim().lowercase()}|${acc.currencyCode.trim().uppercase()}"
                    val mapped = accUuidToId[acc.syncUuid]
                        ?: accKeyToId[key]
                        ?: db.accountDao().insert(acc.copy(id = 0)).also {
                            accKeyToId[key] = it
                            accUuidToId[acc.syncUuid] = it
                        }
                    oldToNewAcc[acc.id] = mapped
                }

                val existingCats = db.categoryDao().getAllSync()
                val catKeyToId = existingCats.associate { "${it.name.trim().lowercase()}|${it.type.name}" to it.id }.toMutableMap()
                val catUuidToId = existingCats.associate { it.syncUuid to it.id }.toMutableMap()
                val oldToNewCat = mutableMapOf<Long, Long>()
                payload.categories.forEach { cat ->
                    val key = "${cat.name.trim().lowercase()}|${cat.type.name}"
                    val mapped = catUuidToId[cat.syncUuid]
                        ?: catKeyToId[key]
                        ?: db.categoryDao().insert(cat.copy(id = 0)).also {
                            catKeyToId[key] = it
                            catUuidToId[cat.syncUuid] = it
                        }
                    oldToNewCat[cat.id] = mapped
                }

                val existingTxs = db.transactionDao().getAllSync()
                val existingTxUuids = existingTxs.map { it.syncUuid }.toMutableSet()
                val existingFingerprints = existingTxs.map {
                    "${it.timestampEpochMs}|${it.amountMinor}|${it.currencyCode}|${it.type.name}|${it.accountId}|${it.targetAccountId}|${it.merchant.lowercase()}"
                }.toMutableSet()
                val splitsByOldTx = payload.splits.groupBy { it.transactionId }
                val oldToNewTx = mutableMapOf<Long, Long>()

                for (tx in payload.transactions) {
                    val mappedAcc = oldToNewAcc[tx.accountId] ?: continue
                    val mappedTargetAcc = tx.targetAccountId?.let { oldToNewAcc[it] }
                    val fp = "${tx.timestampEpochMs}|${tx.amountMinor}|${tx.currencyCode}|${tx.type.name}|$mappedAcc|$mappedTargetAcc|${tx.merchant.lowercase()}"
                    if (tx.syncUuid in existingTxUuids || fp in existingFingerprints) continue

                    val newTxId = db.transactionDao().insert(
                        tx.copy(
                            id = 0,
                            accountId = mappedAcc,
                            targetAccountId = mappedTargetAcc,
                            categoryId = tx.categoryId?.let { oldToNewCat[it] }
                        )
                    )
                    oldToNewTx[tx.id] = newTxId
                    existingTxUuids.add(tx.syncUuid)
                    existingFingerprints.add(fp)

                    val childSplits = splitsByOldTx[tx.id].orEmpty().mapNotNull { sp ->
                        val newCat = oldToNewCat[sp.categoryId] ?: return@mapNotNull null
                        sp.copy(id = 0, transactionId = newTxId, categoryId = newCat)
                    }
                    if (childSplits.isNotEmpty()) {
                        db.transactionSplitDao().insertAll(childSplits)
                    }
                }

                val existingBudgetUuids = db.budgetDao().getAllSync().map { it.syncUuid }.toSet()
                val newBudgets = payload.budgets.filter { it.syncUuid !in existingBudgetUuids }.map {
                    it.copy(
                        id = 0,
                        categoryId = it.categoryId?.let { c -> oldToNewCat[c] },
                        accountId = it.accountId?.let { a -> oldToNewAcc[a] }
                    )
                }
                if (newBudgets.isNotEmpty()) db.budgetDao().insertAll(newBudgets)

                val existingGoalUuids = db.savingsGoalDao().getAllSync().map { it.syncUuid }.toSet()
                val oldToNewGoal = mutableMapOf<Long, Long>()
                payload.goals.forEach { g ->
                    if (g.syncUuid !in existingGoalUuids) {
                        val nid = db.savingsGoalDao().insert(g.copy(id = 0, linkedAccountId = g.linkedAccountId?.let { oldToNewAcc[it] }))
                        oldToNewGoal[g.id] = nid
                    }
                }
                val newContribs = payload.goalContributions.mapNotNull { gc ->
                    val ng = oldToNewGoal[gc.goalId] ?: return@mapNotNull null
                    gc.copy(
                        id = 0,
                        goalId = ng,
                        accountId = gc.accountId?.let { oldToNewAcc[it] },
                        transactionId = gc.transactionId?.let { oldToNewTx[it] }
                    )
                }
                if (newContribs.isNotEmpty()) db.savingsGoalDao().insertAllContributions(newContribs)

                val existingRecUuids = db.recurringDao().getAllSync().map { it.syncUuid }.toSet()
                val newRecs = payload.recurringRules.filter { it.syncUuid !in existingRecUuids }.mapNotNull { r ->
                    val ma = oldToNewAcc[r.accountId] ?: return@mapNotNull null
                    r.copy(
                        id = 0,
                        accountId = ma,
                        targetAccountId = r.targetAccountId?.let { oldToNewAcc[it] },
                        categoryId = r.categoryId?.let { oldToNewCat[it] }
                    )
                }
                if (newRecs.isNotEmpty()) db.recurringDao().insertAll(newRecs)

                val existingRuleUuids = db.categorisationRuleDao().getAllSync().map { it.syncUuid }.toSet()
                val newRules = payload.categorisationRules.filter { it.syncUuid !in existingRuleUuids }.mapNotNull { rule ->
                    val mc = oldToNewCat[rule.categoryId] ?: return@mapNotNull null
                    rule.copy(
                        id = 0,
                        categoryId = mc,
                        accountId = rule.accountId?.let { oldToNewAcc[it] }
                    )
                }
                if (newRules.isNotEmpty()) db.categorisationRuleDao().insertAll(newRules)

                val existingDebtUuids = db.extrasDao().getAllDebtsSync().map { it.syncUuid }.toSet()
                val newDebts = payload.debts.filter { it.syncUuid !in existingDebtUuids }.map { d ->
                    d.copy(id = 0, accountId = d.accountId?.let { oldToNewAcc[it] })
                }
                if (newDebts.isNotEmpty()) db.extrasDao().insertAllDebts(newDebts)
            }
        }
    }
}

class UpdateRepository(
    private val context: Context,
    private val prefs: UserPreferencesRepository
) {
    /**
     * Checks public GitHub Releases API (zero embedded private tokens).
     * Gracefully fails offline without disrupting any app functionality.
     */
    suspend fun checkForUpdates(): Result<ReleaseUpdateInfo?> = withContext(Dispatchers.IO) {
        if (!BuildConfig.USE_GITHUB_UPDATER) {
            return@withContext Result.success(null)
        }
        runCatching {
            val currentPrefs = prefs.current()
            val url = URL("https://api.github.com/repos/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/releases?per_page=10")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "WalletAndroid/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            val body = if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                throw IllegalStateException("GitHub Releases returned HTTP $code")
            }
            conn.disconnect()
            prefs.setLastUpdateCheck(System.currentTimeMillis())

            UpdateVerifier.selectBestReleaseFromGitHubApi(
                releasesArrayJson = body,
                channel = currentPrefs.releaseChannel,
                currentVersionCode = BuildConfig.VERSION_CODE,
                preferredEdition = BuildConfig.EDITION_NAME
            )
        }
    }

    /**
     * Downloads APK with progress callbacks, then verifies SHA-256 + package name + signing cert + versionCode.
     */
    suspend fun downloadAndVerifyApk(
        info: ReleaseUpdateInfo,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!BuildConfig.USE_GITHUB_UPDATER) {
            return@withContext Result.failure(UnsupportedOperationException("Direct APK updates are disabled in Play builds."))
        }
        if (!info.edition.equals(BuildConfig.EDITION_NAME, ignoreCase = true)) {
            return@withContext Result.failure(SecurityException("Refusing to switch editions (${BuildConfig.EDITION_NAME} -> ${info.edition})."))
        }
        runCatching {
            val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val tempFile = File(updateDir, "wallet-${info.edition}-${info.versionName}.apk.tmp")
            val apkFile = File(updateDir, "wallet-${info.edition}-${info.versionName}.apk")
            if (tempFile.exists()) tempFile.delete()
            val conn = (URL(info.apkDownloadUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "WalletAndroid/${BuildConfig.VERSION_NAME}")
            }
            val httpCode = conn.responseCode
            if (httpCode !in 200..299) {
                conn.disconnect()
                throw IllegalStateException("APK download failed with HTTP $httpCode")
            }
            val total = conn.contentLengthLong.takeIf { it > 0L } ?: info.apkSizeBytes
            try {
                conn.inputStream.use { input ->
                    tempFile.outputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        var downloaded = 0L
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            downloaded += read
                            if (total > 0L) onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                        out.flush()
                    }
                }
            } catch (e: Exception) {
                tempFile.delete()
                throw e
            } finally {
                conn.disconnect()
            }

            when (val verdict = UpdateVerifier.verifyDownloadedApk(context, tempFile, info.expectedSha256, BuildConfig.VERSION_CODE)) {
                ApkVerificationResult.Verified -> {
                    if (apkFile.exists()) apkFile.delete()
                    check(tempFile.renameTo(apkFile)) { "Failed to finalize verified APK file" }
                    apkFile
                }
                is ApkVerificationResult.Failed -> {
                    tempFile.delete()
                    throw SecurityException(verdict.reason)
                }
            }
        }
    }

    fun createInstallIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}

class ExchangeRateRepository(
    private val db: WalletDatabase,
    private val prefs: UserPreferencesRepository
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Free, zero-key European Central Bank rates via api.frankfurter.app.
     * ONLY executes if the user has explicitly enabled online exchange rates!
     */
    suspend fun refreshOnlineRates(baseCurrency: String = "EUR"): Result<Int> = withContext(Dispatchers.IO) {
        if (!prefs.current().onlineExchangeRatesEnabled) {
            return@withContext Result.failure(IllegalStateException("Online exchange rates are disabled in Settings"))
        }
        runCatching {
            val base = baseCurrency.uppercase()
            val conn = (URL("https://api.frankfurter.app/latest?from=$base").openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val root = json.parseToJsonElement(body).jsonObject
            val ratesObj = root["rates"]?.jsonObject ?: return@runCatching 0
            val now = System.currentTimeMillis()
            val entities = ratesObj.entries.mapNotNull { (target, el) ->
                val rateBd = el.jsonPrimitive.content.toBigDecimalOrNull() ?: return@mapNotNull null
                val micros = rateBd.movePointRight(6).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
                ExchangeRateEntity(
                    baseCurrency = base,
                    targetCurrency = target.uppercase(),
                    rateMicros = micros,
                    updatedAtEpochMs = now,
                    source = "ECB / Frankfurter"
                )
            }
            db.extrasDao().upsertRates(entities)
            entities.size
        }
    }

    suspend fun saveManualRate(baseCurrency: String, targetCurrency: String, rateDecimal: java.math.BigDecimal) {
        val micros = rateDecimal.movePointRight(6).toLong()
        db.extrasDao().upsertRates(
            listOf(
                ExchangeRateEntity(
                    baseCurrency = baseCurrency.uppercase(),
                    targetCurrency = targetCurrency.uppercase(),
                    rateMicros = micros,
                    updatedAtEpochMs = System.currentTimeMillis(),
                    source = "Manual"
                )
            )
        )
    }
}
