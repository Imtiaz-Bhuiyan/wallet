package app.imtiaz.wallet.core.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import app.imtiaz.wallet.core.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

val Context.walletDataStore: DataStore<Preferences> by preferencesDataStore(name = "wallet_prefs")

data class UserPreferences(
    val userName: String = "Friend",
    val greetingOverride: String = "",
    val defaultCurrency: String = "EUR",
    val defaultAccountId: Long? = null,
    val lastSelectedAccountId: Long? = null,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentPreset: AccentPreset = AccentPreset.LIME,
    val customAccentHex: Long? = null,
    val dynamicColors: Boolean = false,
    val densityMode: DensityMode = DensityMode.COMFORTABLE,
    val appIconChoice: AppIconChoice = AppIconChoice.DEFAULT,
    val use24HourTime: Boolean = true,
    val weekStartsMonday: Boolean = true,
    val financialMonthStartDay: Int = 1,
    val salaryDay: Int = 1,
    val currencySymbolPosition: CurrencySymbolPosition = CurrencySymbolPosition.BEFORE,
    val decimalSeparator: DecimalSeparatorChoice = DecimalSeparatorChoice.DOT,
    val hapticsEnabled: Boolean = true,
    val animationIntensity: AnimationIntensity = AnimationIntensity.FULL,
    val privacyHideBalances: Boolean = false,
    val hideWidgetAmounts: Boolean = false,
    val screenshotProtection: Boolean = false,
    val privateNotifications: Boolean = true,
    val biometricLockEnabled: Boolean = false,
    val pinLockEnabled: Boolean = false,
    val pinHash: String = "",
    val pinSalt: String = "",
    val autoLockMinutes: Int = 1,
    val dashboardSectionOrder: List<DashboardSection> = DEFAULT_DASHBOARD_ORDER,
    val hiddenDashboardSections: Set<DashboardSection> = setOf(DashboardSection.UPCOMING_BILLS),
    val primaryBudgetId: Long? = null,
    val pixelMascotEnabled: Boolean = false,
    val dailySpendingLimitMinor: Long = 0L,
    val enableOptionalExtras: Boolean = true,
    // Backup preferences
    val backupSchedule: BackupSchedule = BackupSchedule.OFF,
    val backupFolderUri: String = "",
    val backupRetentionCount: Int = 10,
    val lastBackupEpochMs: Long = 0L,
    // Update preferences
    val autoCheckUpdates: Boolean = true,
    val updateCheckInterval: UpdateCheckInterval = UpdateCheckInterval.DAILY,
    val checkUpdatesOnOpen: Boolean = true,
    val autoDownloadWifi: Boolean = false,
    val allowMobileDataUpdate: Boolean = false,
    val notifyOnUpdate: Boolean = true,
    val releaseChannel: ReleaseChannel = ReleaseChannel.STABLE,
    val skippedVersionCode: Int = 0,
    val remindLaterUntilEpochMs: Long = 0L,
    val lastUpdateCheckEpochMs: Long = 0L,
    val lastSeenVersionCode: Int = 0,
    val onlineExchangeRatesEnabled: Boolean = false,
    val storeNotificationTextForDebug: Boolean = false,
    // Optional End-to-End Encrypted Google Drive Sync (appDataFolder)
    val cloudSyncEnabled: Boolean = false,
    val cloudSyncMode: CloudSyncMode = CloudSyncMode.WIFI_ONLY,
    val cloudSyncLastEpochMs: Long = 0L,
    val cloudSyncLastStatus: String = "Not connected",
    val cloudSyncDeviceId: String = "",
    val cloudSyncSealedPassphrase: String = ""
) {
    fun moneyFormatConfig(respectPrivacy: Boolean = true): MoneyFormatConfig = MoneyFormatConfig(
        symbolPosition = currencySymbolPosition,
        decimalSeparator = decimalSeparator,
        hideAmounts = respectPrivacy && privacyHideBalances
    )

    companion object {
        val DEFAULT_DASHBOARD_ORDER: List<DashboardSection> = listOf(
            DashboardSection.BALANCE_CARD,
            DashboardSection.QUICK_ACTIONS,
            DashboardSection.BENTO_SUMMARY,
            DashboardSection.RECENT_ACTIVITY,
            DashboardSection.INSIGHTS,
            DashboardSection.UPCOMING_BILLS
        )
        val DEFAULT_HIDDEN_SECTIONS: Set<DashboardSection> = setOf(DashboardSection.UPCOMING_BILLS)
    }
}

class UserPreferencesRepository(private val dataStore: DataStore<Preferences>) {

    private object Keys {
        val USER_NAME = stringPreferencesKey("user_name")
        val GREETING = stringPreferencesKey("greeting_override")
        val DEFAULT_CURRENCY = stringPreferencesKey("default_currency")
        val DEFAULT_ACCOUNT_ID = longPreferencesKey("default_account_id")
        val LAST_SELECTED_ACCOUNT_ID = longPreferencesKey("last_selected_account_id")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_PRESET = stringPreferencesKey("accent_preset")
        val CUSTOM_ACCENT_HEX = longPreferencesKey("custom_accent_hex")
        val DYNAMIC_COLORS = booleanPreferencesKey("dynamic_colors")
        val DENSITY_MODE = stringPreferencesKey("density_mode")
        val APP_ICON = stringPreferencesKey("app_icon")
        val USE_24H = booleanPreferencesKey("use_24h")
        val WEEK_STARTS_MONDAY = booleanPreferencesKey("week_starts_monday")
        val FIN_MONTH_START = intPreferencesKey("fin_month_start")
        val SALARY_DAY = intPreferencesKey("salary_day")
        val SYMBOL_POS = stringPreferencesKey("symbol_pos")
        val DECIMAL_SEP = stringPreferencesKey("decimal_sep")
        val HAPTICS = booleanPreferencesKey("haptics")
        val ANIMATION = stringPreferencesKey("animation")
        val PRIVACY_HIDE = booleanPreferencesKey("privacy_hide")
        val HIDE_WIDGET_AMOUNTS = booleanPreferencesKey("hide_widget_amounts")
        val SCREENSHOT_PROTECTION = booleanPreferencesKey("screenshot_protection")
        val PRIVATE_NOTIFICATIONS = booleanPreferencesKey("private_notifications")
        val BIOMETRIC_LOCK = booleanPreferencesKey("biometric_lock")
        val PIN_LOCK = booleanPreferencesKey("pin_lock")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val AUTO_LOCK_MIN = intPreferencesKey("auto_lock_min")
        val DASHBOARD_ORDER = stringPreferencesKey("dashboard_order")
        val DASHBOARD_HIDDEN = stringSetPreferencesKey("dashboard_hidden")
        val PRIMARY_BUDGET_ID = longPreferencesKey("primary_budget_id")
        val PIXEL_MASCOT = booleanPreferencesKey("pixel_mascot")
        val DAILY_LIMIT_MINOR = longPreferencesKey("daily_limit_minor")
        val ENABLE_EXTRAS = booleanPreferencesKey("enable_extras")
        val BACKUP_SCHEDULE = stringPreferencesKey("backup_schedule")
        val BACKUP_FOLDER_URI = stringPreferencesKey("backup_folder_uri")
        val BACKUP_RETENTION = intPreferencesKey("backup_retention")
        val LAST_BACKUP_MS = longPreferencesKey("last_backup_ms")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val UPDATE_INTERVAL = stringPreferencesKey("update_interval")
        val CHECK_ON_OPEN = booleanPreferencesKey("check_on_open")
        val AUTO_DL_WIFI = booleanPreferencesKey("auto_dl_wifi")
        val ALLOW_MOBILE_UPDATE = booleanPreferencesKey("allow_mobile_update")
        val NOTIFY_UPDATE = booleanPreferencesKey("notify_update")
        val RELEASE_CHANNEL = stringPreferencesKey("release_channel")
        val SKIPPED_VERSION = intPreferencesKey("skipped_version")
        val REMIND_LATER_MS = longPreferencesKey("remind_later_ms")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
        val LAST_SEEN_VERSION = intPreferencesKey("last_seen_version")
        val ONLINE_RATES = booleanPreferencesKey("online_rates")
        val CLOUD_SYNC_ENABLED = booleanPreferencesKey("cloud_sync_enabled")
        val CLOUD_SYNC_MODE = stringPreferencesKey("cloud_sync_mode")
        val CLOUD_SYNC_LAST_MS = longPreferencesKey("cloud_sync_last_ms")
        val CLOUD_SYNC_LAST_STATUS = stringPreferencesKey("cloud_sync_last_status")
        val CLOUD_SYNC_DEVICE_ID = stringPreferencesKey("cloud_sync_device_id")
        val CLOUD_SYNC_SEALED_PASS = stringPreferencesKey("cloud_sync_sealed_pass")
    }

    val preferencesFlow: Flow<UserPreferences> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            val orderRaw = p[Keys.DASHBOARD_ORDER].orEmpty()
            val parsedOrder = if (orderRaw.isBlank()) {
                UserPreferences.DEFAULT_DASHBOARD_ORDER
            } else {
                val list = orderRaw.split(",").mapNotNull { runCatching { DashboardSection.valueOf(it) }.getOrNull() }
                (list + DashboardSection.entries).distinct()
            }
            val hidden = if (p.contains(Keys.DASHBOARD_HIDDEN)) {
                p[Keys.DASHBOARD_HIDDEN].orEmpty()
                    .mapNotNull { runCatching { DashboardSection.valueOf(it) }.getOrNull() }
                    .toSet()
            } else {
                UserPreferences.DEFAULT_HIDDEN_SECTIONS
            }

            UserPreferences(
                userName = p[Keys.USER_NAME] ?: "Friend",
                greetingOverride = p[Keys.GREETING] ?: "",
                defaultCurrency = p[Keys.DEFAULT_CURRENCY] ?: "EUR",
                defaultAccountId = p[Keys.DEFAULT_ACCOUNT_ID]?.takeIf { it > 0L },
                lastSelectedAccountId = p[Keys.LAST_SELECTED_ACCOUNT_ID]?.takeIf { it > 0L },
                themeMode = p[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
                accentPreset = p[Keys.ACCENT_PRESET]?.let { runCatching { AccentPreset.valueOf(it) }.getOrNull() } ?: AccentPreset.LIME,
                customAccentHex = p[Keys.CUSTOM_ACCENT_HEX]?.takeIf { it != 0L },
                dynamicColors = p[Keys.DYNAMIC_COLORS] ?: false,
                densityMode = p[Keys.DENSITY_MODE]?.let { runCatching { DensityMode.valueOf(it) }.getOrNull() } ?: DensityMode.COMFORTABLE,
                appIconChoice = p[Keys.APP_ICON]?.let { runCatching { AppIconChoice.valueOf(it) }.getOrNull() } ?: AppIconChoice.DEFAULT,
                use24HourTime = p[Keys.USE_24H] ?: true,
                weekStartsMonday = p[Keys.WEEK_STARTS_MONDAY] ?: true,
                financialMonthStartDay = (p[Keys.FIN_MONTH_START] ?: 1).coerceIn(1, 28),
                salaryDay = (p[Keys.SALARY_DAY] ?: 1).coerceIn(1, 31),
                currencySymbolPosition = p[Keys.SYMBOL_POS]?.let { runCatching { CurrencySymbolPosition.valueOf(it) }.getOrNull() } ?: CurrencySymbolPosition.BEFORE,
                decimalSeparator = p[Keys.DECIMAL_SEP]?.let { runCatching { DecimalSeparatorChoice.valueOf(it) }.getOrNull() } ?: DecimalSeparatorChoice.DOT,
                hapticsEnabled = p[Keys.HAPTICS] ?: true,
                animationIntensity = p[Keys.ANIMATION]?.let { runCatching { AnimationIntensity.valueOf(it) }.getOrNull() } ?: AnimationIntensity.FULL,
                privacyHideBalances = p[Keys.PRIVACY_HIDE] ?: false,
                hideWidgetAmounts = p[Keys.HIDE_WIDGET_AMOUNTS] ?: false,
                screenshotProtection = p[Keys.SCREENSHOT_PROTECTION] ?: false,
                privateNotifications = p[Keys.PRIVATE_NOTIFICATIONS] ?: true,
                biometricLockEnabled = p[Keys.BIOMETRIC_LOCK] ?: false,
                pinLockEnabled = p[Keys.PIN_LOCK] ?: false,
                pinHash = p[Keys.PIN_HASH] ?: "",
                pinSalt = p[Keys.PIN_SALT] ?: "",
                autoLockMinutes = p[Keys.AUTO_LOCK_MIN] ?: 1,
                dashboardSectionOrder = parsedOrder,
                hiddenDashboardSections = hidden,
                primaryBudgetId = p[Keys.PRIMARY_BUDGET_ID]?.takeIf { it > 0L },
                pixelMascotEnabled = p[Keys.PIXEL_MASCOT] ?: false,
                dailySpendingLimitMinor = p[Keys.DAILY_LIMIT_MINOR] ?: 0L,
                enableOptionalExtras = p[Keys.ENABLE_EXTRAS] ?: true,
                backupSchedule = p[Keys.BACKUP_SCHEDULE]?.let { runCatching { BackupSchedule.valueOf(it) }.getOrNull() } ?: BackupSchedule.OFF,
                backupFolderUri = p[Keys.BACKUP_FOLDER_URI] ?: "",
                backupRetentionCount = (p[Keys.BACKUP_RETENTION] ?: 10).coerceIn(1, 100),
                lastBackupEpochMs = p[Keys.LAST_BACKUP_MS] ?: 0L,
                autoCheckUpdates = p[Keys.AUTO_CHECK_UPDATES] ?: true,
                updateCheckInterval = p[Keys.UPDATE_INTERVAL]?.let { runCatching { UpdateCheckInterval.valueOf(it) }.getOrNull() } ?: UpdateCheckInterval.DAILY,
                checkUpdatesOnOpen = p[Keys.CHECK_ON_OPEN] ?: true,
                autoDownloadWifi = p[Keys.AUTO_DL_WIFI] ?: false,
                allowMobileDataUpdate = p[Keys.ALLOW_MOBILE_UPDATE] ?: false,
                notifyOnUpdate = p[Keys.NOTIFY_UPDATE] ?: true,
                releaseChannel = p[Keys.RELEASE_CHANNEL]?.let { runCatching { ReleaseChannel.valueOf(it) }.getOrNull() } ?: ReleaseChannel.STABLE,
                skippedVersionCode = p[Keys.SKIPPED_VERSION] ?: 0,
                remindLaterUntilEpochMs = p[Keys.REMIND_LATER_MS] ?: 0L,
                lastUpdateCheckEpochMs = p[Keys.LAST_UPDATE_CHECK_MS] ?: 0L,
                lastSeenVersionCode = p[Keys.LAST_SEEN_VERSION] ?: 0,
                onlineExchangeRatesEnabled = p[Keys.ONLINE_RATES] ?: false,
                cloudSyncEnabled = p[Keys.CLOUD_SYNC_ENABLED] ?: false,
                cloudSyncMode = p[Keys.CLOUD_SYNC_MODE]?.let { runCatching { CloudSyncMode.valueOf(it) }.getOrNull() } ?: CloudSyncMode.WIFI_ONLY,
                cloudSyncLastEpochMs = p[Keys.CLOUD_SYNC_LAST_MS] ?: 0L,
                cloudSyncLastStatus = p[Keys.CLOUD_SYNC_LAST_STATUS] ?: "Not connected",
                cloudSyncDeviceId = p[Keys.CLOUD_SYNC_DEVICE_ID] ?: "",
                cloudSyncSealedPassphrase = p[Keys.CLOUD_SYNC_SEALED_PASS] ?: ""
            )
        }

    suspend fun current(): UserPreferences = preferencesFlow.first()

    suspend fun update(block: (MutablePreferences) -> Unit) {
        dataStore.edit(block)
    }

    suspend fun setUserName(name: String) = update { it[Keys.USER_NAME] = name.trim().ifBlank { "Friend" } }
    suspend fun setGreeting(greeting: String) = update { it[Keys.GREETING] = greeting.trim() }
    suspend fun setDefaultCurrency(code: String) = update { it[Keys.DEFAULT_CURRENCY] = code.uppercase() }
    suspend fun setDefaultAccountId(id: Long?) = update { it[Keys.DEFAULT_ACCOUNT_ID] = id ?: 0L }
    suspend fun setLastSelectedAccountId(id: Long) = update { it[Keys.LAST_SELECTED_ACCOUNT_ID] = id }
    suspend fun setThemeMode(mode: ThemeMode) = update { it[Keys.THEME_MODE] = mode.name }
    suspend fun setAccentPreset(preset: AccentPreset) = update {
        it[Keys.ACCENT_PRESET] = preset.name
        it[Keys.CUSTOM_ACCENT_HEX] = 0L
    }
    suspend fun setCustomAccentHex(hex: Long?) = update { it[Keys.CUSTOM_ACCENT_HEX] = hex ?: 0L }
    suspend fun setDynamicColors(enabled: Boolean) = update { it[Keys.DYNAMIC_COLORS] = enabled }
    suspend fun setDensityMode(mode: DensityMode) = update { it[Keys.DENSITY_MODE] = mode.name }
    suspend fun setAppIcon(choice: AppIconChoice) = update { it[Keys.APP_ICON] = choice.name }
    suspend fun setUse24Hour(use24h: Boolean) = update { it[Keys.USE_24H] = use24h }
    suspend fun setWeekStartsMonday(monday: Boolean) = update { it[Keys.WEEK_STARTS_MONDAY] = monday }
    suspend fun setFinancialMonthStart(day: Int) = update { it[Keys.FIN_MONTH_START] = day.coerceIn(1, 28) }
    suspend fun setSalaryDay(day: Int) = update { it[Keys.SALARY_DAY] = day.coerceIn(1, 31) }
    suspend fun setCurrencySymbolPosition(pos: CurrencySymbolPosition) = update { it[Keys.SYMBOL_POS] = pos.name }
    suspend fun setDecimalSeparator(sep: DecimalSeparatorChoice) = update { it[Keys.DECIMAL_SEP] = sep.name }
    suspend fun setHapticsEnabled(enabled: Boolean) = update { it[Keys.HAPTICS] = enabled }
    suspend fun setAnimationIntensity(intensity: AnimationIntensity) = update { it[Keys.ANIMATION] = intensity.name }
    suspend fun togglePrivacyHideBalances() = update { it[Keys.PRIVACY_HIDE] = !(it[Keys.PRIVACY_HIDE] ?: false) }
    suspend fun setPrivacyHideBalances(hide: Boolean) = update { it[Keys.PRIVACY_HIDE] = hide }
    suspend fun setHideWidgetAmounts(hide: Boolean) = update { it[Keys.HIDE_WIDGET_AMOUNTS] = hide }
    suspend fun setScreenshotProtection(enabled: Boolean) = update { it[Keys.SCREENSHOT_PROTECTION] = enabled }
    suspend fun setPrivateNotifications(enabled: Boolean) = update { it[Keys.PRIVATE_NOTIFICATIONS] = enabled }
    suspend fun setBiometricLock(enabled: Boolean) = update { it[Keys.BIOMETRIC_LOCK] = enabled }
    suspend fun setPin(hash: String, salt: String) = update {
        it[Keys.PIN_HASH] = hash
        it[Keys.PIN_SALT] = salt
        it[Keys.PIN_LOCK] = hash.isNotBlank()
    }
    suspend fun clearPin() = update {
        it[Keys.PIN_HASH] = ""
        it[Keys.PIN_SALT] = ""
        it[Keys.PIN_LOCK] = false
    }
    suspend fun setAutoLockMinutes(min: Int) = update { it[Keys.AUTO_LOCK_MIN] = min }
    suspend fun setDashboardOrder(order: List<DashboardSection>) = update {
        it[Keys.DASHBOARD_ORDER] = order.joinToString(",") { s -> s.name }
    }
    suspend fun setHiddenDashboardSections(hidden: Set<DashboardSection>) = update {
        it[Keys.DASHBOARD_HIDDEN] = hidden.map { s -> s.name }.toSet()
    }
    suspend fun resetDashboardLayout() = update {
        it.remove(Keys.DASHBOARD_ORDER)
        it.remove(Keys.DASHBOARD_HIDDEN)
    }
    suspend fun setPrimaryBudgetId(id: Long?) = update { it[Keys.PRIMARY_BUDGET_ID] = id ?: 0L }
    suspend fun setPixelMascotEnabled(enabled: Boolean) = update { it[Keys.PIXEL_MASCOT] = enabled }
    suspend fun setDailySpendingLimit(minor: Long) = update { it[Keys.DAILY_LIMIT_MINOR] = minor.coerceAtLeast(0L) }
    suspend fun setEnableExtras(enabled: Boolean) = update { it[Keys.ENABLE_EXTRAS] = enabled }
    suspend fun setBackupSchedule(schedule: BackupSchedule) = update { it[Keys.BACKUP_SCHEDULE] = schedule.name }
    suspend fun setBackupFolderUri(uri: String) = update { it[Keys.BACKUP_FOLDER_URI] = uri }
    suspend fun setBackupRetention(count: Int) = update { it[Keys.BACKUP_RETENTION] = count.coerceIn(1, 100) }
    suspend fun setLastBackupTime(ms: Long) = update { it[Keys.LAST_BACKUP_MS] = ms }
    suspend fun setAutoCheckUpdates(enabled: Boolean) = update { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    suspend fun setUpdateCheckInterval(interval: UpdateCheckInterval) = update { it[Keys.UPDATE_INTERVAL] = interval.name }
    suspend fun setCheckUpdatesOnOpen(enabled: Boolean) = update { it[Keys.CHECK_ON_OPEN] = enabled }
    suspend fun setAutoDownloadWifi(enabled: Boolean) = update { it[Keys.AUTO_DL_WIFI] = enabled }
    suspend fun setAllowMobileDataUpdate(enabled: Boolean) = update { it[Keys.ALLOW_MOBILE_UPDATE] = enabled }
    suspend fun setNotifyOnUpdate(enabled: Boolean) = update { it[Keys.NOTIFY_UPDATE] = enabled }
    suspend fun setReleaseChannel(channel: ReleaseChannel) = update { it[Keys.RELEASE_CHANNEL] = channel.name }
    suspend fun setSkippedVersionCode(code: Int) = update { it[Keys.SKIPPED_VERSION] = code }
    suspend fun setRemindLaterUntil(ms: Long) = update { it[Keys.REMIND_LATER_MS] = ms }
    suspend fun setLastUpdateCheck(ms: Long) = update { it[Keys.LAST_UPDATE_CHECK_MS] = ms }
    suspend fun setLastSeenVersionCode(code: Int) = update { it[Keys.LAST_SEEN_VERSION] = code }
    suspend fun setOnlineExchangeRatesEnabled(enabled: Boolean) = update { it[Keys.ONLINE_RATES] = enabled }
    suspend fun setCloudSyncEnabled(enabled: Boolean) = update { it[Keys.CLOUD_SYNC_ENABLED] = enabled }
    suspend fun setCloudSyncMode(mode: CloudSyncMode) = update { it[Keys.CLOUD_SYNC_MODE] = mode.name }
    suspend fun setCloudSyncResult(epochMs: Long, status: String) = update {
        if (epochMs > 0L) it[Keys.CLOUD_SYNC_LAST_MS] = epochMs
        it[Keys.CLOUD_SYNC_LAST_STATUS] = status
    }
    suspend fun setCloudSyncSealedPassphrase(sealed: String) = update { it[Keys.CLOUD_SYNC_SEALED_PASS] = sealed }
    suspend fun ensureCloudSyncDeviceId(): String {
        val existing = current().cloudSyncDeviceId
        if (existing.isNotBlank()) return existing
        val generated = java.util.UUID.randomUUID().toString()
        update { it[Keys.CLOUD_SYNC_DEVICE_ID] = generated }
        return generated
    }
}
