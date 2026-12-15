package app.imtiaz.wallet.feature.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.*
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.core.security.WalletCrypto
import app.imtiaz.wallet.service.WalletNotificationListenerService

@Composable
fun AppearanceScreen(
    prefs: UserPreferences,
    onBack: () -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAccent: (AccentPreset) -> Unit,
    onSetDynamicColors: (Boolean) -> Unit,
    onSetDensity: (DensityMode) -> Unit,
    onSetAppIcon: (AppIconChoice) -> Unit,
    onSetAnimation: (AnimationIntensity) -> Unit,
    onSetHaptics: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing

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
                    Text("THEME // EXPRESSION", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                    Text("Appearance", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                }
            }
        }

        item {
            BentoCard {
                Text("THEME MODE", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(8.dp))
                WalletSegmentedControl(
                    options = ThemeMode.entries,
                    selected = prefs.themeMode,
                    labelOf = { it.label.replace("AMOLED Black", "AMOLED").replace("Follow system", "System") },
                    onSelect = onSetThemeMode
                )
            }
        }

        item {
            BentoCard {
                Text("ACCENT COLOUR", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(AccentPreset.entries) { preset ->
                        val active = prefs.accentPreset == preset && !prefs.dynamicColors
                        val swatchColor = Color(if (colors.isDark) preset.darkHex else preset.lightHex)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                onSetDynamicColors(false)
                                onSetAccent(preset)
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(if (active) 3.dp else 1.dp, if (active) colors.textPrimary else colors.border, CircleShape)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(preset.label.substringAfter(" "), style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                        }
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dynamic Android Colours", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                            Text("Match system Material You wallpaper palette", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        }
                        Switch(checked = prefs.dynamicColors, onCheckedChange = onSetDynamicColors)
                    }
                }
            }
        }

        item {
            BentoCard {
                Text("LAYOUT DENSITY", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(8.dp))
                WalletSegmentedControl(
                    options = DensityMode.entries,
                    selected = prefs.densityMode,
                    labelOf = { it.label },
                    onSelect = onSetDensity
                )
                Spacer(Modifier.height(14.dp))
                Text("ANIMATION INTENSITY", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(8.dp))
                WalletSegmentedControl(
                    options = AnimationIntensity.entries,
                    selected = prefs.animationIntensity,
                    labelOf = { it.label },
                    onSelect = onSetAnimation
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Haptic feedback", style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                    Switch(checked = prefs.hapticsEnabled, onCheckedChange = onSetHaptics)
                }
            }
        }

        item {
            BentoCard {
                Text("APP ICON", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(8.dp))
                WalletSegmentedControl(
                    options = AppIconChoice.entries,
                    selected = prefs.appIconChoice,
                    labelOf = { it.label.substringBefore(" ") },
                    onSelect = { choice ->
                        onSetAppIcon(choice)
                        applyAppIcon(context, choice)
                    }
                )
                Spacer(Modifier.height(6.dp))
                Text("Android may refresh your home screen launcher briefly when switching icons.", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            }
        }
    }
}

private fun applyAppIcon(context: Context, choice: AppIconChoice) {
    runCatching {
        val pm = context.packageManager
        val pkg = context.packageName
        val mainComp = ComponentName(pkg, "app.imtiaz.wallet.MainActivity")
        pm.setComponentEnabledSetting(
            mainComp,
            if (choice == AppIconChoice.DEFAULT) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
        AppIconChoice.entries.filter { it.aliasName != null }.forEach { item ->
            val comp = ComponentName(pkg, item.aliasName!!)
            pm.setComponentEnabledSetting(
                comp,
                if (choice == item) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }
}

@Composable
fun SettingsScreen(
    prefs: UserPreferences,
    onBack: () -> Unit,
    onSetName: (String) -> Unit,
    onSetGreeting: (String) -> Unit,
    onSetCurrency: (String) -> Unit,
    onSetSymbolPos: (CurrencySymbolPosition) -> Unit,
    onSetDecimalSep: (DecimalSeparatorChoice) -> Unit,
    onSetUse24h: (Boolean) -> Unit,
    onSetWeekStartsMonday: (Boolean) -> Unit,
    onSetFinMonthStart: (Int) -> Unit,
    onSetSalaryDay: (Int) -> Unit,
    onSetOnlineRates: (Boolean) -> Unit,
    onOpenCloudSync: () -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenPrivacy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    var nameDraft by remember(prefs.userName) { mutableStateOf(prefs.userName) }
    var greetingDraft by remember(prefs.greetingOverride) { mutableStateOf(prefs.greetingOverride) }
    var showCurrencySheet by remember { mutableStateOf(false) }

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
                    Text("PREFERENCES // LOCAL", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                    Text("Settings", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                }
            }
        }

        item {
            BentoCard {
                Text("PROFILE & GREETING", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    label = { Text("Preferred name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = greetingDraft,
                    onValueChange = { greetingDraft = it },
                    label = { Text("Custom greeting (leave blank for time-based)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                WalletActionButton(
                    text = "Save Profile",
                    onClick = {
                        onSetName(nameDraft)
                        onSetGreeting(greetingDraft)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        item {
            BentoCard {
                Text("CURRENCY & NUMBERS", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(10.dp))
                WalletPickerField(
                    label = "Default Currency",
                    value = "${prefs.defaultCurrency} (${CurrencyCatalog.symbolOf(prefs.defaultCurrency)})",
                    onClick = { showCurrencySheet = true }
                )
                Spacer(Modifier.height(10.dp))
                WalletSegmentedControl(
                    options = CurrencySymbolPosition.entries,
                    selected = prefs.currencySymbolPosition,
                    labelOf = { it.label },
                    onSelect = onSetSymbolPos
                )
                Spacer(Modifier.height(10.dp))
                WalletSegmentedControl(
                    options = DecimalSeparatorChoice.entries,
                    selected = prefs.decimalSeparator,
                    labelOf = { it.label },
                    onSelect = onSetDecimalSep
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Optional Online Exchange Rates", style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                        Text("Uses free ECB/Frankfurter rates only when enabled", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    }
                    Switch(checked = prefs.onlineExchangeRatesEnabled, onCheckedChange = onSetOnlineRates)
                }
            }
        }

        item {
            BentoCard {
                Text("CALENDAR & TIME", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("24-hour clock", color = colors.textPrimary)
                    Switch(checked = prefs.use24HourTime, onCheckedChange = onSetUse24h)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Week starts on Monday", color = colors.textPrimary)
                    Switch(checked = prefs.weekStartsMonday, onCheckedChange = onSetWeekStartsMonday)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Financial month start: Day ${prefs.financialMonthStartDay}", color = colors.textPrimary)
                    Row {
                        IconButton(onClick = { onSetFinMonthStart((prefs.financialMonthStartDay - 1).coerceAtLeast(1)) }) { Icon(Icons.Outlined.Remove, null, tint = colors.textPrimary) }
                        IconButton(onClick = { onSetFinMonthStart((prefs.financialMonthStartDay + 1).coerceAtMost(28)) }) { Icon(Icons.Outlined.Add, null, tint = colors.textPrimary) }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Salary day: Day ${prefs.salaryDay}", color = colors.textPrimary)
                    Row {
                        IconButton(onClick = { onSetSalaryDay((prefs.salaryDay - 1).coerceAtLeast(1)) }) { Icon(Icons.Outlined.Remove, null, tint = colors.textPrimary) }
                        IconButton(onClick = { onSetSalaryDay((prefs.salaryDay + 1).coerceAtMost(31)) }) { Icon(Icons.Outlined.Add, null, tint = colors.textPrimary) }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                WalletActionButton(
                    text = if (prefs.cloudSyncEnabled) "Cloud Sync (Encrypted Drive Active)" else "Cloud Sync (Optional Google Drive)",
                    icon = Icons.Outlined.CloudSync,
                    containerColor = colors.card,
                    contentColor = colors.textPrimary,
                    onClick = onOpenCloudSync,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    WalletActionButton(
                        text = "Security & Privacy",
                        icon = Icons.Outlined.Security,
                        containerColor = colors.elevated,
                        contentColor = colors.textPrimary,
                        onClick = onOpenPrivacy,
                        modifier = Modifier.weight(1f)
                    )
                    WalletActionButton(
                        text = "App Updates",
                        icon = Icons.Outlined.SystemUpdate,
                        onClick = onOpenUpdates,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (showCurrencySheet) {
        WalletOptionSheet(
            title = "Default Currency",
            items = CurrencyCatalog.supported,
            selected = CurrencyCatalog.get(prefs.defaultCurrency),
            labelOf = { "${it.code} (${it.symbol})" },
            subtitleOf = { it.name },
            onSelect = { onSetCurrency(it.code) },
            onDismiss = { showCurrencySheet = false }
        )
    }
}

@Composable
fun SecurityPrivacyScreen(
    prefs: UserPreferences,
    onBack: () -> Unit,
    onSetBiometric: (Boolean) -> Unit,
    onSetPin: (hash: String, salt: String) -> Unit,
    onClearPin: () -> Unit,
    onSetAutoLockMinutes: (Int) -> Unit,
    onSetHideBalances: (Boolean) -> Unit,
    onSetHideWidgetAmounts: (Boolean) -> Unit,
    onSetScreenshotProtection: (Boolean) -> Unit,
    onSetPrivateNotifications: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    var showPinDialog by remember { mutableStateOf(false) }

    val listenerGranted = remember { WalletNotificationListenerService.isPermissionGranted(context) }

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
                    Text("ZERO TRACKING // KEYSTORE", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                    Text("Security & Privacy", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                }
            }
        }

        item {
            BentoCard {
                Text("APP LOCK", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Biometric Unlock", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                        Text("Fingerprint or Face unlock via Android BiometricPrompt", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    }
                    Switch(checked = prefs.biometricLockEnabled, onCheckedChange = onSetBiometric)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("PIN Lock", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                        Text(
                            if (prefs.pinLockEnabled) "Salted PBKDF2-SHA256 hash active" else "Not configured",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { showPinDialog = true }) {
                            Text(if (prefs.pinLockEnabled) "Change" else "Set PIN", color = if (colors.isDark) colors.accent else colors.textPrimary)
                        }
                        if (prefs.pinLockEnabled) {
                            TextButton(onClick = onClearPin) { Text("Remove", color = colors.expenseText) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("AUTO-LOCK AFTER INACTIVITY", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                WalletSegmentedControl(
                    options = listOf(0, 1, 5, 15),
                    selected = prefs.autoLockMinutes,
                    labelOf = { if (it == 0) "Instant" else "${it}m" },
                    onSelect = onSetAutoLockMinutes
                )
            }
        }

        item {
            BentoCard {
                Text("VISUAL PRIVACY", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Spacer(Modifier.height(8.dp))
                PrivacyToggleRow("Hide balances on dashboard", "Mask figures with ••••", prefs.privacyHideBalances, onSetHideBalances)
                PrivacyToggleRow("Hide amounts in home widgets", "Keep Glance widgets private", prefs.hideWidgetAmounts, onSetHideWidgetAmounts)
                PrivacyToggleRow("Screenshot & Recents protection", "Applies Android FLAG_SECURE", prefs.screenshotProtection, onSetScreenshotProtection)
                PrivacyToggleRow("Private notification content", "Hide amounts & merchants on lock screen", prefs.privateNotifications, onSetPrivateNotifications)
            }
        }

        // Privacy Audit Dashboard
        item {
            BentoCard(containerColor = colors.incomeSurface, borderColor = null) {
                Text("PRIVACY DASHBOARD", style = WalletTextStyles.dotBadge, color = colors.incomeText)
                Spacer(Modifier.height(8.dp))
                val audits = listOf(
                    "Financial Database" to if (prefs.cloudSyncEnabled) "Room SQLite + E2EE Google Drive appDataFolder" else "100% On-Device Room SQLite (No cloud sync)",
                    "Analytics & Ads" to "0 third-party SDKs, 0 trackers, free forever",
                    "SMS & Accessibility" to "Never requested",
                    "Notification Access" to if (listenerGranted) "Enabled (approved apps only)" else "Disabled",
                    "Online Exchange Rates" to if (prefs.onlineExchangeRatesEnabled) "Opted-in (ECB/Frankfurter)" else "Disabled (Offline)",
                    "Automatic Update Checks" to if (prefs.autoCheckUpdates) "Enabled (Public GitHub Releases)" else "Disabled (Offline)"
                )
                audits.forEach { (k, v) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(k, style = MaterialTheme.typography.labelLarge, color = colors.incomeText)
                        Text(v, style = MaterialTheme.typography.bodySmall, color = colors.incomeText.copy(alpha = 0.85f))
                    }
                }
            }
        }
    }

    if (showPinDialog) {
        var pin1 by remember { mutableStateOf("") }
        var pin2 by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            containerColor = colors.card,
            title = { Text("Set 4–8 Digit PIN", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pin1,
                        onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pin1 = it },
                        label = { Text("Enter PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = pin2,
                        onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pin2 = it },
                        label = { Text("Confirm PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    err?.let { Text(it, color = colors.expenseText) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when {
                        pin1.length < 4 -> err = "PIN must be at least 4 digits."
                        pin1 != pin2 -> err = "PINs do not match."
                        else -> {
                            val (hash, salt) = WalletCrypto.hashPin(pin1)
                            onSetPin(hash, salt)
                            showPinDialog = false
                        }
                    }
                }) { Text("Save PIN", color = if (colors.isDark) colors.accent else colors.textPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) { Text("Cancel", color = colors.textSecondary) }
            }
        )
    }
}

@Composable
private fun PrivacyToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = WalletTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun AppLockScreen(
    biometricEnabled: Boolean,
    pinEnabled: Boolean,
    onVerifyPin: (String) -> Boolean,
    onRequestBiometric: () -> Unit,
    onUnlocked: () -> Unit
) {
    val colors = WalletTheme.colors
    var pinInput by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }

    LaunchedEffect(biometricEnabled) {
        if (biometricEnabled) onRequestBiometric()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgPrimary)
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.accent),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text("WALLET LOCKED", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
        Text("Unlock your vault", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
        Spacer(Modifier.height(20.dp))

        if (pinEnabled) {
            OutlinedTextField(
                value = pinInput,
                onValueChange = {
                    if (it.length <= 8 && it.all(Char::isDigit)) {
                        pinInput = it
                        error = false
                    }
                },
                label = { Text("Enter PIN") },
                visualTransformation = PasswordVisualTransformation(),
                isError = error,
                singleLine = true,
                modifier = Modifier.width(220.dp)
            )
            if (error) {
                Spacer(Modifier.height(6.dp))
                Text("Incorrect PIN", color = colors.expenseText)
            }
            Spacer(Modifier.height(14.dp))
            WalletActionButton(
                text = "Unlock with PIN",
                onClick = {
                    if (onVerifyPin(pinInput)) onUnlocked() else {
                        error = true
                        pinInput = ""
                    }
                },
                modifier = Modifier.width(220.dp)
            )
        }

        if (biometricEnabled) {
            Spacer(Modifier.height(12.dp))
            WalletActionButton(
                text = "Use Biometrics",
                icon = Icons.Outlined.Fingerprint,
                containerColor = colors.elevated,
                contentColor = colors.textPrimary,
                onClick = onRequestBiometric,
                modifier = Modifier.width(220.dp)
            )
        }
    }
}
