package app.imtiaz.wallet.feature.importexport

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
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun ImportExportScreen(
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    allTransactions: List<TransactionEntity>,
    importBatches: List<ImportBatchEntity>,
    prefs: UserPreferences,
    onBack: () -> Unit,
    onCommitCsvImport: (
        fileName: String,
        preview: CsvImportPreview,
        accountOverrides: Map<String, Long>,
        openingBalances: Map<String, Long>,
        skipDuplicates: Boolean
    ) -> Unit,
    onUndoBatch: (Long) -> Unit,
    onImportJsonBytes: (ByteArray) -> Unit,
    onExportCsv: (Uri) -> Unit,
    onExportJson: (Uri) -> Unit,
    onExportPdf: (Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing

    var activeTab by remember { mutableStateOf(0) } // 0 = Import, 1 = Export
    var rawCsvContent by remember { mutableStateOf<String?>(null) }
    var pickedFileName by remember { mutableStateOf("import.csv") }
    var customMapping by remember { mutableStateOf<CsvColumnMapping?>(null) }
    var csvPreview by remember { mutableStateOf<CsvImportPreview?>(null) }
    var skipDuplicates by remember { mutableStateOf(true) }
    var accountOverrides by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var openingBalanceInputs by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var showColumnMapper by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val openCsvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }
                if (text != null) {
                    rawCsvContent = text
                    pickedFileName = uri.lastPathSegment?.substringAfterLast('/') ?: "statement.csv"
                    customMapping = null
                    csvPreview = withContext(Dispatchers.Default) {
                        CsvImportExportEngine.buildPreview(
                            csvContent = text,
                            existingAccounts = accounts,
                            existingCategories = categories,
                            existingTransactions = allTransactions,
                            defaultCurrency = prefs.defaultCurrency
                        )
                    }
                    accountOverrides = emptyMap()
                    openingBalanceInputs = csvPreview?.missingAccounts?.associateWith { "0" }.orEmpty()
                    statusMessage = null
                }
            }
        }
    }

    val openJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }
                if (bytes != null) onImportJsonBytes(bytes)
            }
        }
    }

    val createCsvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) onExportCsv(uri)
    }
    val createJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) onExportJson(uri)
    }
    val createPdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) onExportPdf(uri)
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
                    Text("PORTABILITY // MIGRATION", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                    Text("Import & Export", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                }
            }
        }

        item {
            WalletSegmentedControl(
                options = listOf(0, 1),
                selected = activeTab,
                labelOf = { if (it == 0) "Import & Migrate" else "Export Data" },
                onSelect = { activeTab = it }
            )
        }

        if (statusMessage != null) {
            item {
                BentoCard(containerColor = colors.incomeSurface, borderColor = null) {
                    Text(statusMessage!!, style = MaterialTheme.typography.bodyMedium, color = colors.incomeText)
                }
            }
        }

        if (activeTab == 0) {
            // Import entry points
            item {
                BentoCard {
                    Text("SALDORI & BANK CSV", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Supports Saldori CSV (including trailing spaces, UTF-8 BOM, decimal commas, payment_method/payment), Wallet CSV, and custom bank CSV statements with column mapping.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        WalletActionButton(
                            text = "Pick CSV File",
                            icon = Icons.Outlined.UploadFile,
                            onClick = { openCsvLauncher.launch(arrayOf("text/*", "text/csv", "application/csv", "*/*")) },
                            modifier = Modifier.weight(1f)
                        )
                        WalletActionButton(
                            text = "Wallet v1/v2 JSON",
                            icon = Icons.Outlined.DataObject,
                            containerColor = colors.elevated,
                            contentColor = colors.textPrimary,
                            onClick = { openJsonLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Live CSV Preview before committing
            csvPreview?.let { preview ->
                item {
                    BentoCard(containerColor = colors.card) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                DotMatrixBadge(preview.detectedFormat)
                                Spacer(Modifier.height(4.dp))
                                Text(pickedFileName, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                            }
                            TextButton(onClick = { showColumnMapper = true }) {
                                Text("Map Columns", color = if (colors.isDark) colors.accent else colors.textPrimary)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        val acceptedCount = preview.rows.count { it.isValid && (!skipDuplicates || !it.isDuplicate) }
                        val skippedDupCount = if (skipDuplicates) preview.duplicateCount else 0
                        Text(
                            "Accepted: $acceptedCount • Skipped duplicates: $skippedDupCount • Invalid: ${preview.errorCount} (of ${preview.rows.size})",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Skip duplicate rows", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                            Switch(checked = skipDuplicates, onCheckedChange = { skipDuplicates = it })
                        }

                        if (preview.missingAccounts.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text("NEW ACCOUNTS TO CREATE (SET STARTING BALANCES)", style = WalletTextStyles.dotBadge, color = colors.highlightText)
                            Text(
                                "CSV exports do not contain opening balances. Confirm or enter starting balances below (defaults to 0):",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                            Spacer(Modifier.height(6.dp))
                            preview.missingAccounts.forEach { accName ->
                                OutlinedTextField(
                                    value = openingBalanceInputs[accName] ?: "0",
                                    onValueChange = { v -> openingBalanceInputs = openingBalanceInputs + (accName to v) },
                                    label = { Text("Opening balance for '$accName' (${prefs.defaultCurrency})") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                )
                            }
                        }

                        if (preview.missingCategories.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "New categories to create: ${preview.missingCategories.joinToString { "${it.first} (${it.second.name.lowercase()})" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.infoText
                            )
                        }

                        // Exact row, column, value, and correction diagnostics
                        val errorRows = preview.rows.filter { !it.isValid }
                        if (errorRows.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text("ROW DIAGNOSTICS (${errorRows.size})", style = WalletTextStyles.dotBadge, color = colors.expenseText)
                            errorRows.take(10).forEach { r ->
                                if (r.diagnostics.isNotEmpty()) {
                                    r.diagnostics.forEach { d ->
                                        Text(
                                            "Row ${r.rowNumber} • ${d.column} ('${d.rawValue}'): ${d.message} — ${d.suggestion}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.expenseText
                                        )
                                    }
                                } else {
                                    Text(
                                        "Row ${r.rowNumber}: ${r.fieldErrors.entries.joinToString { "${it.key} — ${it.value}" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.expenseText
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            WalletActionButton(
                                text = "Cancel",
                                containerColor = colors.elevated,
                                contentColor = colors.textPrimary,
                                onClick = { csvPreview = null },
                                modifier = Modifier.weight(0.7f)
                            )
                            WalletActionButton(
                                text = "Import ${preview.rows.count { it.isValid && (!skipDuplicates || !it.isDuplicate) }} Rows",
                                onClick = {
                                    val openingMinorMap = openingBalanceInputs.mapValues { (_, str) ->
                                        MoneyMath.parseToMinorUnits(str.ifBlank { "0" }, prefs.defaultCurrency) ?: 0L
                                    }
                                    onCommitCsvImport(pickedFileName, preview, accountOverrides, openingMinorMap, skipDuplicates)
                                    statusMessage = "Imported transactions from $pickedFileName."
                                    csvPreview = null
                                },
                                modifier = Modifier.weight(1.3f)
                            )
                        }
                    }
                }
            }

            // Recent import batches with full Undo
            if (importBatches.isNotEmpty()) {
                item { WalletSectionHeader(title = "Import History", badge = "${importBatches.size}") }
                items(importBatches, key = { it.id }) { batch ->
                    val dt = Instant.ofEpochMilli(batch.createdAtEpochMs).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("d MMM yyyy HH:mm"))
                    BentoCard {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(batch.fileName, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                                Text("${batch.sourceFormat} • ${batch.importedCount} rows • $dt", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                            }
                            if (batch.isUndone) {
                                DotMatrixBadge("UNDONE")
                            } else {
                                TextButton(onClick = { onUndoBatch(batch.id) }) {
                                    Text("Undo", color = colors.expenseText)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Export options
            item {
                BentoCard {
                    Text("EXPORT YOUR FINANCIAL DATA", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "CSV is for transaction interchange (Saldori & Wallet CSV v3 with transfers, fees, and splits). Full JSON Backup preserves accounts, budgets, goals, rules, and preferences. Receipt photos remain locally on your device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                    Spacer(Modifier.height(14.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        WalletActionButton(
                            text = "Export CSV Transactions",
                            icon = Icons.Outlined.TableChart,
                            onClick = { createCsvLauncher.launch("wallet_transactions.csv") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        WalletActionButton(
                            text = "Export Full JSON Backup",
                            icon = Icons.Outlined.DataObject,
                            containerColor = colors.secondaryAccent,
                            contentColor = colors.onSecondaryAccent,
                            onClick = { createJsonLauncher.launch("wallet_full_backup.json") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        WalletActionButton(
                            text = "Export PDF Financial Report",
                            icon = Icons.Outlined.PictureAsPdf,
                            containerColor = colors.elevated,
                            contentColor = colors.textPrimary,
                            onClick = { createPdfLauncher.launch("wallet_financial_report.pdf") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }

    if (showColumnMapper && csvPreview != null && rawCsvContent != null) {
        CsvColumnMappingDialog(
            headers = csvPreview!!.headers,
            current = customMapping ?: csvPreview!!.mapping,
            onApply = { newMap ->
                customMapping = newMap
                csvPreview = CsvImportExportEngine.buildPreview(
                    csvContent = rawCsvContent!!,
                    existingAccounts = accounts,
                    existingCategories = categories,
                    existingTransactions = allTransactions,
                    defaultCurrency = prefs.defaultCurrency,
                    customMapping = newMap
                )
                showColumnMapper = false
            },
            onDismiss = { showColumnMapper = false }
        )
    }
}

@Composable
private fun CsvColumnMappingDialog(
    headers: List<String>,
    current: CsvColumnMapping,
    onApply: (CsvColumnMapping) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var map by remember { mutableStateOf(current) }

    fun nextCol(curr: Int): Int = if (curr + 1 >= headers.size) -1 else curr + 1
    fun label(col: Int): String = if (col in headers.indices) "${col + 1}: ${headers[col]}" else "None"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = { Text("Custom Column Mapping", color = colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Tap a field to cycle through CSV columns:", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                listOf(
                    "Date" to (map.dateCol to { c: Int -> map = map.copy(dateCol = c) }),
                    "Amount" to (map.amountCol to { c: Int -> map = map.copy(amountCol = c) }),
                    "Type" to (map.typeCol to { c: Int -> map = map.copy(typeCol = c) }),
                    "Category" to (map.categoryCol to { c: Int -> map = map.copy(categoryCol = c) }),
                    "Account" to (map.accountCol to { c: Int -> map = map.copy(accountCol = c) }),
                    "Merchant" to (map.merchantCol to { c: Int -> map = map.copy(merchantCol = c) }),
                    "Notes" to (map.notesCol to { c: Int -> map = map.copy(notesCol = c) })
                ).forEach { (field, pair) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(field, color = colors.textPrimary)
                        TextButton(onClick = { pair.second(nextCol(pair.first)) }) {
                            Text(label(pair.first), color = if (colors.isDark) colors.accent else colors.infoText)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(map) }) { Text("Apply Mapping", color = if (colors.isDark) colors.accent else colors.textPrimary) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = colors.textSecondary) }
        }
    )
}
