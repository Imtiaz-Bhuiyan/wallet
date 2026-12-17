package app.imtiaz.wallet.feature.updates

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.BuildConfig
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.ReleaseChannel
import app.imtiaz.wallet.core.model.UpdateCheckInterval
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.ReleaseUpdateInfo
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class AppUpdatesUiState(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val latestRelease: ReleaseUpdateInfo? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

@Composable
fun AppUpdatesScreen(
    prefs: UserPreferences,
    uiState: AppUpdatesUiState,
    onBack: () -> Unit,
    onCheckNow: () -> Unit,
    onDownloadAndInstall: (ReleaseUpdateInfo) -> Unit,
    onSkipVersion: (Int) -> Unit,
    onRemindLater: () -> Unit,
    onSetAutoCheck: (Boolean) -> Unit,
    onSetInterval: (UpdateCheckInterval) -> Unit,
    onSetCheckOnOpen: (Boolean) -> Unit,
    onSetAutoDownloadWifi: (Boolean) -> Unit,
    onSetAllowMobileData: (Boolean) -> Unit,
    onSetNotifyOnUpdate: (Boolean) -> Unit,
    onSetReleaseChannel: (ReleaseChannel) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val lastChecked = remember(prefs.lastUpdateCheckEpochMs) {
        if (prefs.lastUpdateCheckEpochMs <= 0L) "Never"
        else Instant.ofEpochMilli(prefs.lastUpdateCheckEpochMs).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("d MMM yyyy HH:mm"))
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = spacing.md, end = spacing.md, top = spacing.sm, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, "Back", tint = colors.textPrimary) }
                Column {
                    Text(
                        if (BuildConfig.USE_GITHUB_UPDATER) "GITHUB RELEASES // SHA-256 VERIFIED" else "GOOGLE PLAY // MANAGED UPDATES",
                        style = WalletTextStyles.dotLabel,
                        color = colors.textSecondary
                    )
                    Text("App Updates", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                }
            }
        }

        // Version Status Hero Card
        item {
            BentoCard(containerColor = colors.card) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("INSTALLED VERSION", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                        Text("v${BuildConfig.VERSION_NAME}", style = WalletTextStyles.mainBalance, color = colors.textPrimary)
                        Text(
                            "Build ${BuildConfig.VERSION_CODE} • ${BuildConfig.EDITION_NAME.replaceFirstChar { it.uppercase() }} • ${prefs.releaseChannel.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                    DotMatrixBadge(if (uiState.latestRelease != null) "UPDATE READY" else "CURRENT")
                }
                Spacer(Modifier.height(6.dp))
                Text("Last checked: $lastChecked", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)

                uiState.statusMessage?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.incomeText)
                }
                uiState.errorMessage?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.expenseText)
                }

                Spacer(Modifier.height(12.dp))
                if (BuildConfig.USE_GITHUB_UPDATER) {
                    WalletActionButton(
                        text = if (uiState.checking) "Checking GitHub Releases..." else "Check for Updates",
                        icon = Icons.Outlined.Refresh,
                        enabled = !uiState.checking && !uiState.downloading,
                        onClick = onCheckNow,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        "Updates for the Google Play edition are delivered and verified directly by Google Play. GitHub APK self-updates and installer permissions are omitted from this build.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.infoText
                    )
                }
            }
        }

        // Available Release Card
        uiState.latestRelease?.let { rel ->
            item {
                BentoCard(containerColor = colors.accent, borderColor = null) {
                    val fg = colors.onAccent
                    Text("NEW VERSION AVAILABLE", style = WalletTextStyles.dotBadge, color = fg.copy(alpha = 0.72f))
                    Spacer(Modifier.height(4.dp))
                    Text("Wallet v${rel.versionName} (Build ${rel.versionCode})", style = MaterialTheme.typography.titleLarge, color = fg)
                    val mb = rel.apkSizeBytes / (1024f * 1024f)
                    Text(
                        "Size: ${"%.1f".format(mb)} MB • SHA-256 & signing certificate verified before install",
                        style = MaterialTheme.typography.bodySmall,
                        color = fg.copy(alpha = 0.8f)
                    )
                    val cleanNotes = remember(rel.releaseNotes) {
                        rel.releaseNotes.substringBefore("### Verification Metadata").trim()
                    }
                    if (cleanNotes.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(cleanNotes, style = MaterialTheme.typography.bodySmall, color = fg)
                    }
                    if (uiState.downloading) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { uiState.downloadProgress },
                            color = fg,
                            trackColor = fg.copy(alpha = 0.2f),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    WalletActionButton(
                        text = if (uiState.downloading) "Downloading ${(uiState.downloadProgress * 100).toInt()}%..." else "Download, Verify & Install",
                        icon = Icons.Outlined.Download,
                        containerColor = fg,
                        contentColor = colors.accent,
                        enabled = !uiState.downloading,
                        onClick = { onDownloadAndInstall(rel) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        WalletActionButton(
                            text = "Remind Later",
                            containerColor = fg.copy(alpha = 0.14f),
                            contentColor = fg,
                            onClick = onRemindLater,
                            modifier = Modifier.weight(1f)
                        )
                        WalletActionButton(
                            text = "Skip v${rel.versionName}",
                            containerColor = fg.copy(alpha = 0.14f),
                            contentColor = fg,
                            onClick = { onSkipVersion(rel.versionCode) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Update Preferences Card
        item {
            BentoCard {
                Text("UPDATE PREFERENCES", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(8.dp))
                Text("RELEASE CHANNEL", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                WalletSegmentedControl(
                    options = ReleaseChannel.entries,
                    selected = prefs.releaseChannel,
                    labelOf = { it.label },
                    onSelect = onSetReleaseChannel
                )
                Spacer(Modifier.height(12.dp))
                Text("BACKGROUND CHECK FREQUENCY", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                WalletSegmentedControl(
                    options = UpdateCheckInterval.entries,
                    selected = prefs.updateCheckInterval,
                    labelOf = { it.label },
                    onSelect = onSetInterval
                )
                Spacer(Modifier.height(10.dp))
                UpdateToggle("Automatically check for updates", prefs.autoCheckUpdates, onSetAutoCheck)
                UpdateToggle("Check when opening app (rate-limited)", prefs.checkUpdatesOnOpen, onSetCheckOnOpen)
                UpdateToggle("Auto-download over Wi-Fi", prefs.autoDownloadWifi, onSetAutoDownloadWifi)
                UpdateToggle("Allow downloads over mobile data", prefs.allowMobileDataUpdate, onSetAllowMobileData)
                UpdateToggle("Notify when a new version is available", prefs.notifyOnUpdate, onSetNotifyOnUpdate)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Android will always ask for your confirmation before installing an update. Your database and settings are preserved safely across upgrades.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }
    }
}

@Composable
private fun UpdateToggle(label: String, checked: Boolean, onChanged: (Boolean) -> Unit) {
    val colors = WalletTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChanged)
    }
}
