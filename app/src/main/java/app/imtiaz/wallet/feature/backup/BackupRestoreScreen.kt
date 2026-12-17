package app.imtiaz.wallet.feature.backup

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.BackupRecordEntity
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.BackupSchedule
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.data.repository.RestoreMode
import app.imtiaz.wallet.domain.BackupValidationResult
import app.imtiaz.wallet.domain.WalletBackupPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun BackupRestoreScreen(
    backups: List<BackupRecordEntity>,
    prefs: UserPreferences,
    onBack: () -> Unit,
    onCreateBackup: (password: String?) -> Unit,
    onInspectBackupBytes: suspend (ByteArray, String?) -> BackupValidationResult,
    onRestoreBackup: (WalletBackupPayload, RestoreMode) -> Unit,
    onSetSchedule: (BackupSchedule) -> Unit,
    onSetFolderUri: (String) -> Unit,
    onSetRetention: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing

    var showCreateDialog by remember { mutableStateOf(false) }
    var pendingRestoreBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pendingValidation by remember { mutableStateOf<BackupValidationResult?>(null) }
    var passwordPromptError by remember { mutableStateOf<String?>(null) }
    var needsPasswordForRestore by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            onSetFolderUri(uri.toString())
            statusBanner = "Backup folder linked via Android Storage Access Framework."
        }
    }

    val restoreFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }
                if (bytes != null) {
                    pendingRestoreBytes = bytes
                    val res = onInspectBackupBytes(bytes, null)
                    if (res.error == "PASSWORD_REQUIRED") {
                        needsPasswordForRestore = true
                        passwordPromptError = null
                    } else if (res.isValid) {
                        pendingValidation = res
                    } else {
                        statusBanner = res.error ?: "Invalid backup file."
                    }
                }
            }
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
                IconButton(onClick = onBack) {
                    Icon(Icons.Outlined.ArrowBack, "Back", tint = colors.textPrimary)
                }
                Column {
                    Text("AES-256-GCM // LOCAL VAULT", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                    Text("Local Backups", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                }
            }
        }

        if (statusBanner != null) {
            item {
                BentoCard(containerColor = colors.infoSurface, borderColor = null) {
                    Text(statusBanner!!, style = MaterialTheme.typography.bodyMedium, color = colors.infoText)
                }
            }
        }

        // Manual Backup & Restore Card
        item {
            BentoCard(containerColor = colors.accent, borderColor = null) {
                val fg = colors.onAccent
                Text("LOCAL-FIRST BACKUP", style = WalletTextStyles.dotBadge, color = fg.copy(alpha = 0.72f))
                Spacer(Modifier.height(6.dp))
                Text(
                    "Backups include all accounts, categories, transactions, split allocations, budgets, goals, rules, and preferences. Receipt image files stay on this device (links only are stored). Passwords are never saved.",
                    style = MaterialTheme.typography.bodySmall,
                    color = fg.copy(alpha = 0.85f)
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    WalletActionButton(
                        text = "Backup Now",
                        icon = Icons.Outlined.Backup,
                        containerColor = fg,
                        contentColor = colors.accent,
                        onClick = { showCreateDialog = true },
                        modifier = Modifier.weight(1f)
                    )
                    WalletActionButton(
                        text = "Restore File",
                        icon = Icons.Outlined.Restore,
                        containerColor = fg.copy(alpha = 0.16f),
                        contentColor = fg,
                        onClick = { restoreFilePicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Automatic Schedule & SAF Folder
        item {
            BentoCard {
                Text("AUTOMATIC SCHEDULE", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(8.dp))
                WalletSegmentedControl(
                    options = BackupSchedule.entries,
                    selected = prefs.backupSchedule,
                    labelOf = { it.label.replace("Manual only", "Off") },
                    onSelect = onSetSchedule
                )
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Backup Folder", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                        Text(
                            if (prefs.backupFolderUri.isBlank()) "Internal app backups folder" else "Custom device folder linked",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                    TextButton(onClick = { folderPicker.launch(null) }) {
                        Text("Choose", color = if (colors.isDark) colors.accent else colors.textPrimary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Keep last ${prefs.backupRetentionCount} backups", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                    Row {
                        IconButton(onClick = { onSetRetention((prefs.backupRetentionCount - 1).coerceAtLeast(1)) }) {
                            Icon(Icons.Outlined.Remove, "Decrease", tint = colors.textPrimary)
                        }
                        IconButton(onClick = { onSetRetention((prefs.backupRetentionCount + 1).coerceAtMost(50)) }) {
                            Icon(Icons.Outlined.Add, "Increase", tint = colors.textPrimary)
                        }
                    }
                }
            }
        }

        // Backup History
        item { WalletSectionHeader(title = "Backup History", badge = "${backups.size}") }

        if (backups.isEmpty()) {
            item {
                WalletEmptyState(
                    title = "No backups created yet",
                    subtitle = "Create a manual or encrypted backup to keep a safe recovery copy.",
                    icon = Icons.Outlined.CloudOff
                )
            }
        } else {
            items(backups, key = { it.id }) { rec ->
                val dt = Instant.ofEpochMilli(rec.createdAtEpochMs).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("d MMM yyyy HH:mm"))
                BentoCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(rec.fileName, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                                if (rec.isEncrypted) DotMatrixBadge("AES-256")
                                if (rec.isAutomatic) DotMatrixBadge("AUTO")
                            }
                            Text(
                                "$dt • ${rec.sizeBytes / 1024} KB • SHA ${rec.sha256.take(8)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                        DotMatrixBadge(rec.status, containerColor = colors.incomeSurface, contentColor = colors.incomeText)
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var useEncryption by remember { mutableStateOf(false) }
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = colors.card,
            title = { Text("Create Backup", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Encrypt with password (AES-256-GCM)", color = colors.textPrimary)
                        Switch(checked = useEncryption, onCheckedChange = { useEncryption = it })
                    }
                    if (useEncryption) {
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Backup password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true
                        )
                        Text(
                            "Remember this password — Wallet never stores it and cannot recover encrypted backups without it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.highlightText
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (!useEncryption || password.length >= 4) {
                        onCreateBackup(if (useEncryption) password else null)
                        statusBanner = if (useEncryption) "Encrypted backup created." else "Local backup created."
                        showCreateDialog = false
                    }
                }) { Text("Create", color = if (colors.isDark) colors.accent else colors.textPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel", color = colors.textSecondary) }
            }
        )
    }

    if (needsPasswordForRestore && pendingRestoreBytes != null) {
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { needsPasswordForRestore = false },
            containerColor = colors.card,
            title = { Text("Decrypt Backup", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("Backup password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    passwordPromptError?.let { Text(it, color = colors.expenseText) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val res = onInspectBackupBytes(pendingRestoreBytes!!, pass)
                        if (res.isValid) {
                            needsPasswordForRestore = false
                            pendingValidation = res
                        } else {
                            passwordPromptError = res.error ?: "Decryption failed"
                        }
                    }
                }) { Text("Unlock", color = if (colors.isDark) colors.accent else colors.textPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { needsPasswordForRestore = false }) { Text("Cancel", color = colors.textSecondary) }
            }
        )
    }

    pendingValidation?.payload?.let { payload ->
        AlertDialog(
            onDismissRequest = { pendingValidation = null },
            containerColor = colors.card,
            title = {
                Text(
                    if (pendingValidation?.isLegacyV1 == true) "Migrate Legacy Wallet v1 Backup" else "Restore Preview",
                    color = colors.textPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Schema v${payload.schemaVersion} • App ${payload.appVersionName}", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                    Text("• Accounts: ${payload.accounts.size}", color = colors.textPrimary)
                    Text("• Categories: ${payload.categories.size}", color = colors.textPrimary)
                    Text("• Transactions: ${payload.transactions.size}", color = colors.textPrimary)
                    Text("• Budgets: ${payload.budgets.size} • Goals: ${payload.goals.size}", color = colors.textPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Replace creates an automatic recovery snapshot before overwriting. Merge safely adds non-duplicate records.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.highlightText
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        onRestoreBackup(payload, RestoreMode.MERGE)
                        pendingValidation = null
                        statusBanner = "Backup merged safely."
                    }) { Text("Merge", color = colors.infoText) }
                    TextButton(onClick = {
                        onRestoreBackup(payload, RestoreMode.REPLACE)
                        pendingValidation = null
                        statusBanner = "Backup restored (recovery snapshot saved)."
                    }) { Text("Replace", color = colors.expenseText) }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingValidation = null }) { Text("Cancel", color = colors.textSecondary) }
            }
        )
    }
}
