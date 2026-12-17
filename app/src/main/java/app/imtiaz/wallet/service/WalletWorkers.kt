package app.imtiaz.wallet.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import app.imtiaz.wallet.MainActivity
import app.imtiaz.wallet.WalletApplication
import app.imtiaz.wallet.core.model.BackupSchedule
import app.imtiaz.wallet.core.model.CloudSyncMode
import app.imtiaz.wallet.core.model.UpdateCheckInterval
import app.imtiaz.wallet.data.repository.DriveAuthOutcome
import app.imtiaz.wallet.domain.BalanceAndBudgetEngine
import app.imtiaz.wallet.widget.WalletWidgetRefresher
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

object WalletNotifications {
    const val CHANNEL_CAPTURE = "wallet_capture"
    const val CHANNEL_BUDGETS = "wallet_budgets"
    const val CHANNEL_RECURRING = "wallet_recurring"
    const val CHANNEL_UPDATES = "wallet_updates"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_CAPTURE, "Auto Capture", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CHANNEL_BUDGETS, "Budget Alerts", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CHANNEL_RECURRING, "Recurring Reminders", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CHANNEL_UPDATES, "App Updates", NotificationManager.IMPORTANCE_LOW)
            )
        )
    }

    fun notifyAutoCaptured(context: Context, privateMode: Boolean, autoAdded: Boolean, detail: String) {
        val title = if (autoAdded) "Transaction auto-captured" else "Transaction ready for review"
        val body = if (privateMode) "Open Wallet to view details" else detail
        post(context, CHANNEL_CAPTURE, 2001, title, body, "wallet://open/autocapture")
    }

    fun notifyBudgetAlert(context: Context, privateMode: Boolean, budgetName: String, threshold: Int) {
        val title = if (privateMode) "Budget threshold reached" else "$budgetName reached $threshold%"
        val body = if (privateMode) "Open Wallet to check your budget progress" else "You have reached $threshold% of your budget limit."
        post(context, CHANNEL_BUDGETS, 3000 + budgetName.hashCode() % 500, title, body, "wallet://open/budgets")
    }

    fun notifyUpdateAvailable(context: Context, versionName: String) {
        post(
            context,
            CHANNEL_UPDATES,
            4001,
            "Wallet $versionName available",
            "Tap to inspect release notes and update safely.",
            "wallet://open/updates"
        )
    }

    private fun post(context: Context, channel: String, id: Int, title: String, body: String, deepLink: String) {
        ensureChannels(context)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(deepLink), context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(pi)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        runCatching { NotificationManagerCompat.from(context).notify(id, notif) }
    }
}

class RecurringTransactionsWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? WalletApplication ?: return Result.success()
        val posted = app.container.walletRepository.processDueRecurringRules()
        if (posted > 0) {
            WalletWidgetRefresher.refreshAll(applicationContext)
        }
        return Result.success()
    }
}

class BudgetAlertWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? WalletApplication ?: return Result.success()
        val prefs = app.container.preferencesRepository.current()
        val budgets = app.container.database.budgetDao().getActiveSync()
        if (budgets.isEmpty()) return Result.success()

        val allTx = app.container.database.transactionDao().getAllSync()
        val splitsByTxId = app.container.database.transactionSplitDao().getAllSync().groupBy { it.transactionId }
        val today = LocalDate.now()

        for (budget in budgets) {
            val status = BalanceAndBudgetEngine.evaluateBudget(
                budget = budget,
                transactions = allTx,
                today = today,
                weekStartsMonday = prefs.weekStartsMonday,
                financialMonthStartDay = prefs.financialMonthStartDay,
                splitsByTxId = splitsByTxId
            )
            val pct = (status.percentUsed * 100f).roundToInt()
            val thresholds = listOfNotNull(
                if (budget.alert100) 100 else null,
                if (budget.alert90) 90 else null,
                if (budget.alert75) 75 else null,
                if (budget.alert50) 50 else null
            )
            val triggered = thresholds.firstOrNull { pct >= it }
            if (triggered != null && triggered > budget.lastAlertedThreshold) {
                WalletNotifications.notifyBudgetAlert(applicationContext, prefs.privateNotifications, budget.name, triggered)
                app.container.database.budgetDao().update(budget.copy(lastAlertedThreshold = triggered))
            }
        }
        return Result.success()
    }
}

class ScheduledBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? WalletApplication ?: return Result.success()
        val prefs = app.container.preferencesRepository.current()
        if (prefs.backupSchedule == BackupSchedule.OFF) return Result.success()
        runCatching {
            app.container.backupRepository.createBackup(password = null, isAutomatic = true)
        }
        return Result.success()
    }
}

class AppUpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? WalletApplication ?: return Result.success()
        val prefs = app.container.preferencesRepository.current()
        if (!prefs.autoCheckUpdates || prefs.updateCheckInterval == UpdateCheckInterval.DISABLED) {
            return Result.success()
        }
        val info = app.container.updateRepository.checkForUpdates().getOrNull() ?: return Result.success()
        val now = System.currentTimeMillis()
        if (info.versionCode != prefs.skippedVersionCode && now >= prefs.remindLaterUntilEpochMs && prefs.notifyOnUpdate) {
            WalletNotifications.notifyUpdateAvailable(applicationContext, info.versionName)
        }
        return Result.success()
    }
}

class CloudSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? WalletApplication ?: return Result.success()
        val prefs = app.container.preferencesRepository.current()
        if (!prefs.cloudSyncEnabled) return Result.success()
        val passphrase = app.container.cloudSyncRepository.loadSyncPassphrase() ?: return Result.success()

        return when (val auth = app.container.cloudSyncRepository.requestDriveAuthorization()) {
            is DriveAuthOutcome.Ready -> {
                val res = app.container.cloudSyncRepository.syncWithGoogleDrive(auth.accessToken, passphrase)
                res.fold(
                    onSuccess = { stats ->
                        if (stats.pulledChanges > 0 || stats.deletedByTombstone > 0) {
                            WalletWidgetRefresher.refreshAll(applicationContext)
                        }
                        Result.success()
                    },
                    onFailure = {
                        if (runAttemptCount < 2) Result.retry() else Result.success()
                    }
                )
            }
            is DriveAuthOutcome.NeedsConsent, is DriveAuthOutcome.Error -> Result.success()
        }
    }
}

object WalletWorkScheduler {
    private const val WORK_RECURRING = "wallet_recurring_work"
    private const val WORK_BUDGETS = "wallet_budget_alerts_work"
    private const val WORK_BACKUP = "wallet_scheduled_backup_work"
    private const val WORK_UPDATE = "wallet_update_check_work"
    private const val WORK_CLOUD_SYNC_PERIODIC = "wallet_cloud_sync_periodic"
    private const val WORK_CLOUD_SYNC_DEBOUNCED = "wallet_cloud_sync_debounced"

    fun scheduleCoreJobs(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork(
            WORK_RECURRING,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<RecurringTransactionsWorker>(6, TimeUnit.HOURS).build()
        )
        wm.enqueueUniquePeriodicWork(
            WORK_BUDGETS,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<BudgetAlertWorker>(4, TimeUnit.HOURS).build()
        )
    }

    fun syncBackupSchedule(context: Context, schedule: BackupSchedule) {
        val wm = WorkManager.getInstance(context)
        if (schedule == BackupSchedule.OFF) {
            wm.cancelUniqueWork(WORK_BACKUP)
        } else {
            val req = PeriodicWorkRequestBuilder<ScheduledBackupWorker>(schedule.hours, TimeUnit.HOURS).build()
            wm.enqueueUniquePeriodicWork(WORK_BACKUP, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }

    fun syncUpdateSchedule(context: Context, interval: UpdateCheckInterval, allowMobileData: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (interval == UpdateCheckInterval.DISABLED) {
            wm.cancelUniqueWork(WORK_UPDATE)
        } else {
            val netType = if (allowMobileData) NetworkType.CONNECTED else NetworkType.UNMETERED
            val constraints = Constraints.Builder().setRequiredNetworkType(netType).build()
            val req = PeriodicWorkRequestBuilder<AppUpdateCheckWorker>(interval.hours, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(WORK_UPDATE, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }

    fun syncCloudSyncSchedule(context: Context, enabled: Boolean, mode: CloudSyncMode) {
        val wm = WorkManager.getInstance(context)
        if (!enabled || mode == CloudSyncMode.MANUAL) {
            wm.cancelUniqueWork(WORK_CLOUD_SYNC_PERIODIC)
            wm.cancelUniqueWork(WORK_CLOUD_SYNC_DEBOUNCED)
        } else {
            val netType = if (mode == CloudSyncMode.ANY_NETWORK) NetworkType.CONNECTED else NetworkType.UNMETERED
            val constraints = Constraints.Builder().setRequiredNetworkType(netType).build()
            val req = PeriodicWorkRequestBuilder<CloudSyncWorker>(1, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(WORK_CLOUD_SYNC_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }

    fun enqueueDebouncedCloudSync(context: Context, mode: CloudSyncMode) {
        if (mode == CloudSyncMode.MANUAL) return
        val wm = WorkManager.getInstance(context)
        val netType = if (mode == CloudSyncMode.ANY_NETWORK) NetworkType.CONNECTED else NetworkType.UNMETERED
        val constraints = Constraints.Builder().setRequiredNetworkType(netType).build()
        val req = OneTimeWorkRequestBuilder<CloudSyncWorker>()
            .setConstraints(constraints)
            .setInitialDelay(15, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniqueWork(WORK_CLOUD_SYNC_DEBOUNCED, ExistingWorkPolicy.REPLACE, req)
    }
}
