package app.imtiaz.wallet.feature.sync

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.BuildConfig
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletPalette
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.CloudSyncMode
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.feature.CloudSyncUiState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val RELEASE_SIGNING_SHA1 = "FF:9F:BC:61:C0:7B:92:BB:0E:25:49:AB:46:F0:3A:DE:E8:09:4C:8E"

@Composable
fun CloudSyncScreen(
    prefs: UserPreferences,
    uiState: CloudSyncUiState,
    onBack: () -> Unit,
    onSavePassphrase: (String) -> Unit,
    onSyncNow: () -> Unit,
    onConsumeConsentIntent: () -> Unit,
    onDriveConsentResult: (Intent?) -> Unit,
    onSetSyncMode: (CloudSyncMode) -> Unit,
    onDisconnect: (clearPassphrase: Boolean) -> Unit,
    onDeleteCloudCopy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing

    val hasPassphrase = prefs.cloudSyncSealedPassphrase.isNotBlank()
    var passDraft by remember { mutableStateOf("") }
    var passConfirm by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var passError by remember { mutableStateOf<String?>(null) }
    var showPassphraseEditor by remember(hasPassphrase) { mutableStateOf(!hasPassphrase) }
    var showOAuthGuide by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf<String?>(null) }

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            onDriveConsentResult(result.data)
        } else {
            onDriveConsentResult(null)
        }
    }

    LaunchedEffect(uiState.pendingConsentIntent) {
        val pending = uiState.pendingConsentIntent ?: return@LaunchedEffect
        onConsumeConsentIntent()
        runCatching {
            val req = IntentSenderRequest.Builder(pending.intentSender).build()
            consentLauncher.launch(req)
        }.onFailure {
            onDriveConsentResult(null)
        }
    }

    val lastSyncFormatted = remember(prefs.cloudSyncLastEpochMs, prefs.use24HourTime) {
        if (prefs.cloudSyncLastEpochMs <= 0L) "Never synced"
        else {
            val pattern = if (prefs.use24HourTime) "dd MMM yyyy, HH:mm" else "dd MMM yyyy, hh:mm a"
            Instant.ofEpochMilli(prefs.cloudSyncLastEpochMs)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern(pattern))
        }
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
                    Text("ZERO-KNOWLEDGE // GOOGLE DRIVE", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                    Text("Cloud Sync", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                }
            }
        }

        // Primary Status & Sync Action Card
        item {
            BentoCard(
                containerColor = if (prefs.cloudSyncEnabled) colors.accent else colors.card,
                borderColor = if (prefs.cloudSyncEnabled) null else colors.border.copy(alpha = 0.55f)
            ) {
                val fg = if (prefs.cloudSyncEnabled) WalletPalette.DarkOnBright else colors.textPrimary
                val fgSub = if (prefs.cloudSyncEnabled) WalletPalette.DarkOnBright.copy(alpha = 0.78f) else colors.textSecondary

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ENCRYPTED MULTI-DEVICE SYNC", style = WalletTextStyles.dotBadge, color = fgSub)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (prefs.cloudSyncEnabled) "Connected to Google Drive" else "Local-Only Mode",
                            style = MaterialTheme.typography.titleLarge,
                            color = fg
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    DotMatrixBadge(
                        text = if (prefs.cloudSyncEnabled) "E2EE ACTIVE" else "OFFLINE",
                        containerColor = if (prefs.cloudSyncEnabled) WalletPalette.DarkOnBright.copy(alpha = 0.14f) else colors.elevated,
                        contentColor = fg
                    )
                }

                Spacer(Modifier.height(8.dp))
                Text("Last synced: $lastSyncFormatted", style = MaterialTheme.typography.bodySmall, color = fgSub)
                if (prefs.cloudSyncLastStatus.isNotBlank()) {
                    Text(prefs.cloudSyncLastStatus, style = MaterialTheme.typography.bodySmall, color = fgSub)
                }

                uiState.statusMessage?.let { msg ->
                    Spacer(Modifier.height(8.dp))
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = if (prefs.cloudSyncEnabled) fg else colors.incomeText)
                }
                uiState.errorMessage?.let { err ->
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.expenseSurface)
                            .padding(10.dp)
                    ) {
                        Text(err, style = MaterialTheme.typography.bodySmall, color = colors.expenseText)
                    }
                }

                Spacer(Modifier.height(14.dp))
                if (uiState.syncing) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = fg
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Syncing encrypted ledger...", style = MaterialTheme.typography.titleSmall, color = fg)
                    }
                } else {
                    WalletActionButton(
                        text = if (prefs.cloudSyncEnabled) "Sync Now" else "Connect & Sync with Google Drive",
                        icon = Icons.Outlined.CloudSync,
                        containerColor = if (prefs.cloudSyncEnabled) WalletPalette.DarkOnBright else colors.accent,
                        contentColor = if (prefs.cloudSyncEnabled) colors.accent else WalletPalette.DarkOnBright,
                        onClick = onSyncNow,
                        enabled = hasPassphrase,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!hasPassphrase) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Set your Sync Passphrase below first so Wallet can encrypt your data locally.",
                            style = MaterialTheme.typography.labelSmall,
                            color = fgSub
                        )
                    }
                }
            }
        }

        // Step 1: Sync Passphrase (AES-256-GCM + Android Keystore)
        item {
            BentoCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("STEP 1 // ENCRYPTION KEY", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                        Spacer(Modifier.height(2.dp))
                        Text("Sync Passphrase", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                    }
                    DotMatrixBadge(
                        text = if (hasPassphrase) "SEALED" else "REQUIRED",
                        containerColor = if (hasPassphrase) colors.incomeSurface else colors.highlightSurface,
                        contentColor = if (hasPassphrase) colors.incomeText else colors.highlightText
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Enter the exact same passphrase on your phone and tablet. Wallet encrypts everything on-device with AES-256-GCM before uploading to your private Google Drive appDataFolder.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )

                if (hasPassphrase && !showPassphraseEditor) {
                    Spacer(Modifier.height(10.dp))
                    WalletActionButton(
                        text = "Change Sync Passphrase",
                        icon = Icons.Outlined.Key,
                        containerColor = colors.elevated,
                        contentColor = colors.textPrimary,
                        onClick = { showPassphraseEditor = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                AnimatedVisibility(visible = showPassphraseEditor) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                        OutlinedTextField(
                            value = passDraft,
                            onValueChange = { passDraft = it; passError = null },
                            label = { Text("Sync passphrase (min 6 chars)") },
                            visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPass = !showPass }) {
                                    Icon(
                                        if (showPass) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = "Toggle visibility",
                                        tint = colors.textSecondary
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = passConfirm,
                            onValueChange = { passConfirm = it; passError = null },
                            label = { Text("Confirm passphrase") },
                            visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        passError?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.expenseText)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (hasPassphrase) {
                                WalletActionButton(
                                    text = "Cancel",
                                    containerColor = colors.elevated,
                                    contentColor = colors.textPrimary,
                                    onClick = {
                                        showPassphraseEditor = false
                                        passDraft = ""
                                        passConfirm = ""
                                        passError = null
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            WalletActionButton(
                                text = "Save Passphrase",
                                icon = Icons.Outlined.Lock,
                                onClick = {
                                    when {
                                        passDraft.length < 6 -> passError = "Use at least 6 characters."
                                        passDraft != passConfirm -> passError = "Passphrases do not match."
                                        else -> {
                                            onSavePassphrase(passDraft)
                                            passDraft = ""
                                            passConfirm = ""
                                            passError = null
                                            showPassphraseEditor = false
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Step 2: Background Sync Schedule
        item {
            BentoCard {
                Text("STEP 2 // SYNC SCHEDULE", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(4.dp))
                Text("Automatic Sync Frequency", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                Spacer(Modifier.height(8.dp))
                WalletSegmentedControl(
                    options = CloudSyncMode.entries,
                    selected = prefs.cloudSyncMode,
                    labelOf = {
                        when (it) {
                            CloudSyncMode.MANUAL -> "Manual"
                            CloudSyncMode.WIFI_ONLY -> "Wi-Fi"
                            CloudSyncMode.ANY_NETWORK -> "Any net"
                        }
                    },
                    onSelect = onSetSyncMode
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    when (prefs.cloudSyncMode) {
                        CloudSyncMode.MANUAL -> "Sync only happens when you tap 'Sync Now'. Zero background network use."
                        CloudSyncMode.WIFI_ONLY -> "Syncs automatically 15s after changes and hourly whenever connected to Wi-Fi."
                        CloudSyncMode.ANY_NETWORK -> "Syncs automatically 15s after changes and hourly over Wi-Fi or mobile data."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }

        // Privacy Guarantees Bento Card
        item {
            BentoCard(containerColor = colors.incomeSurface, borderColor = null) {
                Text("HOW IT WORKS // ZERO-KNOWLEDGE", style = WalletTextStyles.dotBadge, color = colors.incomeText)
                Spacer(Modifier.height(8.dp))
                val points = listOf(
                    "100% Free Forever" to "Uses your own Google Drive quota (< 1 MB encrypted blob).",
                    "End-to-End Encrypted" to "AES-256-GCM + PBKDF2-SHA256 on device before upload.",
                    "Private Scope Only" to "drive.appdata only — Wallet cannot see your other Drive files.",
                    "Conflict-Safe Merge" to "Two-way Last-Write-Wins + delete tombstones across devices."
                )
                points.forEach { (k, v) ->
                    Column(modifier = Modifier.padding(vertical = 3.dp)) {
                        Text(k, style = MaterialTheme.typography.labelLarge, color = colors.incomeText)
                        Text(v, style = MaterialTheme.typography.bodySmall, color = colors.incomeText.copy(alpha = 0.85f))
                    }
                }
            }
        }

        // Disconnect / Delete Cloud Data controls
        if (prefs.cloudSyncEnabled || hasPassphrase) {
            item {
                BentoCard {
                    Text("CONNECTION CONTROLS", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        WalletActionButton(
                            text = "Pause Sync",
                            icon = Icons.Outlined.CloudOff,
                            containerColor = colors.elevated,
                            contentColor = colors.textPrimary,
                            onClick = { onDisconnect(false) },
                            modifier = Modifier.weight(1f)
                        )
                        WalletActionButton(
                            text = "Delete Cloud Copy",
                            icon = Icons.Outlined.DeleteOutline,
                            containerColor = colors.expenseSurface,
                            contentColor = colors.expenseText,
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Expandable Google Cloud OAuth Setup Reference (One-Time, Free)
        item {
            BentoCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showOAuthGuide = !showOAuthGuide },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("SELF-HOSTED OAUTH // FREE", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                        Spacer(Modifier.height(2.dp))
                        Text("Google Cloud OAuth Setup", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                    }
                    Icon(
                        imageVector = if (showOAuthGuide) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = colors.textSecondary
                    )
                }

                AnimatedVisibility(visible = showOAuthGuide) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                        Text(
                            "Google requires a free Android OAuth Client ID registered once in Google Cloud Console before Drive sign-in succeeds:",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                        Text(
                            "1. Open console.cloud.google.com → Create a free project.\n" +
                                "2. Enable 'Google Drive API' under APIs & Services.\n" +
                                "3. Configure OAuth Consent Screen → add scope drive.appdata and add your Gmail as a Test User.\n" +
                                "4. Create Credentials → OAuth Client ID → Android with the exact Package Name & SHA-1 below:",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textPrimary
                        )
                        CopyableIdRow("Package Name", BuildConfig.APPLICATION_ID) {
                            copyToClipboard(context, "Wallet Package Name", BuildConfig.APPLICATION_ID)
                            copiedNotice = "Copied package name"
                        }
                        CopyableIdRow("Release SHA-1", RELEASE_SIGNING_SHA1) {
                            copyToClipboard(context, "Wallet Release SHA-1", RELEASE_SIGNING_SHA1)
                            copiedNotice = "Copied SHA-1 fingerprint"
                        }
                        copiedNotice?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = colors.incomeText)
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = colors.card,
            title = { Text("Delete Cloud Sync Copy?", color = colors.textPrimary) },
            text = {
                Text(
                    "This deletes the encrypted sync file from your Google Drive appDataFolder and turns off sync on this device. All financial data stored locally on your phone stays completely untouched.",
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDeleteCloudCopy()
                }) {
                    Text("Delete Cloud Copy", color = colors.expenseText)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun CopyableIdRow(
    label: String,
    value: String,
    onCopy: () -> Unit
) {
    val colors = WalletTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgSecondary)
            .clickable(onClick = onCopy)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label.uppercase(), style = WalletTextStyles.dotBadge, color = colors.textSecondary)
            Spacer(Modifier.height(2.dp))
            Text(
                value,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = colors.textPrimary
            )
        }
        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
