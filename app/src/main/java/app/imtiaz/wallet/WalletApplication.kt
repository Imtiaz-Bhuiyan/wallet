package app.imtiaz.wallet

import android.app.Application
import androidx.work.Configuration
import app.imtiaz.wallet.core.database.WalletDatabase
import app.imtiaz.wallet.core.preferences.UserPreferencesRepository
import app.imtiaz.wallet.core.preferences.walletDataStore
import app.imtiaz.wallet.data.repository.*
import app.imtiaz.wallet.service.WalletNotifications
import app.imtiaz.wallet.service.WalletWorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(application: Application) {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val database: WalletDatabase = WalletDatabase.create(application, applicationScope)
    val preferencesRepository: UserPreferencesRepository = UserPreferencesRepository(application.walletDataStore)
    val walletRepository: WalletRepository = WalletRepository(database)
    val captureRepository: CaptureRepository = CaptureRepository(database)
    val backupRepository: BackupRepository = BackupRepository(application, database, preferencesRepository)
    val updateRepository: UpdateRepository = UpdateRepository(application, preferencesRepository)
    val exchangeRateRepository: ExchangeRateRepository = ExchangeRateRepository(database, preferencesRepository)
    val cloudSyncRepository: CloudSyncRepository = CloudSyncRepository(application, database, preferencesRepository)
}

class WalletApplication : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        WalletNotifications.ensureChannels(this)
        runCatching { WalletWorkScheduler.scheduleCoreJobs(this) }

        // Ensure default seed data & catch up any missed recurring transactions off the main thread
        container.applicationScope.launch(Dispatchers.IO) {
            WalletDatabase.seedDefaultsIfNeeded(container.database)
            container.walletRepository.processDueRecurringRules()
            val prefs = container.preferencesRepository.current()
            runCatching {
                WalletWorkScheduler.syncBackupSchedule(this@WalletApplication, prefs.backupSchedule)
                WalletWorkScheduler.syncUpdateSchedule(
                    this@WalletApplication,
                    if (prefs.autoCheckUpdates) prefs.updateCheckInterval else app.imtiaz.wallet.core.model.UpdateCheckInterval.DISABLED,
                    prefs.allowMobileDataUpdate
                )
                WalletWorkScheduler.syncCloudSyncSchedule(
                    this@WalletApplication,
                    prefs.cloudSyncEnabled,
                    prefs.cloudSyncMode
                )
            }
        }
    }
}
