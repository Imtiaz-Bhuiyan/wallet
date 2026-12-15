package app.imtiaz.wallet.feature.categories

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
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.CategorisationRuleEntity
import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.database.entity.MerchantCorrectionEntity
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.RuleMatchType
import app.imtiaz.wallet.core.model.TransactionType

@Composable
fun CategoriesAndRulesScreen(
    categories: List<CategoryEntity>,
    rules: List<CategorisationRuleEntity>,
    suggestions: List<MerchantCorrectionEntity>,
    accounts: List<AccountEntity>,
    onBack: () -> Unit,
    onSaveCategory: (CategoryEntity) -> Unit,
    onDeleteCategory: (CategoryEntity) -> Unit,
    onSaveRule: (CategorisationRuleEntity) -> Unit,
    onDeleteRule: (CategorisationRuleEntity) -> Unit,
    onDismissSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    var activeTab by remember { mutableStateOf(0) } // 0 = Categories, 1 = Auto-Rules
    var catTypeFilter by remember { mutableStateOf(TransactionType.EXPENSE) }
    var editingCategory by remember { mutableStateOf<CategoryEntity?>(null) }
    var showCreateCategory by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<CategorisationRuleEntity?>(null) }
    var showCreateRule by remember { mutableStateOf(false) }

    val catsById = remember(categories) { categories.associateBy { it.id } }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = spacing.md, end = spacing.md, top = spacing.sm, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.ArrowBack, "Back", tint = colors.textPrimary)
                    }
                    Column {
                        Text("TAXONOMY // SMART RULES", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                        Text("Categories & Rules", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                    }
                }
                IconButton(onClick = { if (activeTab == 0) showCreateCategory = true else showCreateRule = true }) {
                    Icon(Icons.Outlined.Add, "Add", tint = colors.accent)
                }
            }
        }

        item {
            WalletSegmentedControl(
                options = listOf(0, 1),
                selected = activeTab,
                labelOf = { if (it == 0) "Categories (${categories.size})" else "Smart Rules (${rules.size})" },
                onSelect = { activeTab = it }
            )
        }

        if (activeTab == 0) {
            item {
                WalletSegmentedControl(
                    options = listOf(TransactionType.EXPENSE, TransactionType.INCOME),
                    selected = catTypeFilter,
                    labelOf = { if (it == TransactionType.EXPENSE) "Expense Categories" else "Income Categories" },
                    onSelect = { catTypeFilter = it }
                )
            }
            val shown = categories.filter { it.type == catTypeFilter }
            items(shown, key = { it.id }) { cat ->
                BentoCard(onClick = { editingCategory = cat }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CategoryIconBadge(cat.iconKey, cat.colorHex)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(cat.name, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                            Text(
                                if (cat.isArchived) "Archived" else if (cat.isSystem) "Built-in • editable" else "Custom category",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                        Icon(Icons.Outlined.Edit, null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        } else {
            // Smart Rule Suggestions learned locally from repeated merchant category edits
            if (suggestions.isNotEmpty()) {
                item {
                    WalletSectionHeader(title = "Suggested Rules", badge = "LEARNED")
                }
                items(suggestions, key = { it.merchantNormalized }) { s ->
                    val cat = catsById[s.lastCategoryId]
                    if (cat != null) {
                        BentoCard(containerColor = colors.highlightSurface, borderColor = null) {
                            Text("REPEATED EDIT DETECTED", style = WalletTextStyles.dotBadge, color = colors.highlightText)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Always categorise '${s.merchantNormalized}' as ${cat.name}?",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.highlightText
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                WalletActionButton(
                                    text = "Create Rule",
                                    onClick = {
                                        onSaveRule(
                                            CategorisationRuleEntity(
                                                name = s.merchantNormalized.replaceFirstChar { it.uppercase() },
                                                matchType = RuleMatchType.CONTAINS,
                                                pattern = s.merchantNormalized,
                                                categoryId = cat.id,
                                                transactionType = cat.type,
                                                priority = 20
                                            )
                                        )
                                        onDismissSuggestion(s.merchantNormalized)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                WalletActionButton(
                                    text = "Dismiss",
                                    containerColor = colors.card,
                                    contentColor = colors.textPrimary,
                                    onClick = { onDismissSuggestion(s.merchantNormalized) },
                                    modifier = Modifier.weight(0.8f)
                                )
                            }
                        }
                    }
                }
            }

            item {
                WalletSectionHeader(title = "Priority Rules", badge = "OFFLINE")
            }

            items(rules, key = { "rule_${it.id}" }) { rule ->
                val cat = catsById[rule.categoryId]
                BentoCard(onClick = { editingRule = rule }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        cat?.let { CategoryIconBadge(it.iconKey, it.colorHex, containerSize = 36.dp, iconSize = 18.dp) }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(rule.name, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                                DotMatrixBadge("P${rule.priority}")
                            }
                            Text(
                                "${rule.matchType.label} \"${rule.pattern}\" → ${cat?.name ?: "Unknown"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                        Switch(
                            checked = rule.isEnabled,
                            onCheckedChange = { onSaveRule(rule.copy(isEnabled = it)) }
                        )
                    }
                }
            }
        }
    }

    if (showCreateCategory || editingCategory != null) {
        CategoryEditorSheet(
            existing = editingCategory,
            defaultType = catTypeFilter,
            onSave = {
                onSaveCategory(it)
                showCreateCategory = false
                editingCategory = null
            },
            onDelete = editingCategory?.let { c ->
                {
                    onDeleteCategory(c)
                    editingCategory = null
                }
            },
            onDismiss = {
                showCreateCategory = false
                editingCategory = null
            }
        )
    }

    if (showCreateRule || editingRule != null) {
        RuleEditorSheet(
            existing = editingRule,
            categories = categories,
            accounts = accounts,
            onSave = {
                onSaveRule(it)
                showCreateRule = false
                editingRule = null
            },
            onDelete = editingRule?.let { r ->
                {
                    onDeleteRule(r)
                    editingRule = null
                }
            },
            onDismiss = {
                showCreateRule = false
                editingRule = null
            }
        )
    }
}

@Composable
private fun CategoryEditorSheet(
    existing: CategoryEntity?,
    defaultType: TransactionType,
    onSave: (CategoryEntity) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var type by remember { mutableStateOf(existing?.type ?: defaultType) }
    var iconKey by remember { mutableStateOf(existing?.iconKey ?: "category") }
    var colorHex by remember { mutableStateOf(existing?.colorHex ?: 0xFFD2F86A) }
    var isArchived by remember { mutableStateOf(existing?.isArchived ?: false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.card) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Text(if (existing == null) "New Category" else "Edit Category", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary) }
            item {
                WalletSegmentedControl(
                    options = listOf(TransactionType.EXPENSE, TransactionType.INCOME),
                    selected = type,
                    labelOf = { if (it == TransactionType.EXPENSE) "Expense" else "Income" },
                    onSelect = { type = it }
                )
            }
            item {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Category name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Text("COLOUR", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(WalletIcons.categoryColorSwatches) { hex ->
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(if (hex == colorHex) 3.dp else 0.dp, colors.textPrimary, CircleShape)
                                .clickable { colorHex = hex }
                        )
                    }
                }
            }
            item {
                Text("ICON", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(WalletIcons.allIconKeys.take(24)) { (key, _) ->
                        Box(
                            modifier = Modifier
                                .border(if (key == iconKey) 2.dp else 0.dp, colors.accent, RoundedCornerShape(14.dp))
                                .clickable { iconKey = key }
                        ) {
                            CategoryIconBadge(key, colorHex, containerSize = 40.dp)
                        }
                    }
                }
            }
            if (existing != null) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Archive category", color = colors.textPrimary)
                        Switch(checked = isArchived, onCheckedChange = { isArchived = it })
                    }
                }
            }
            item {
                WalletActionButton(
                    text = "Save Category",
                    onClick = {
                        if (name.isNotBlank()) {
                            onSave(
                                (existing ?: CategoryEntity(name = name.trim(), type = type)).copy(
                                    name = name.trim(),
                                    type = type,
                                    iconKey = iconKey,
                                    colorHex = colorHex,
                                    isArchived = isArchived
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (onDelete != null) {
                    Spacer(Modifier.height(8.dp))
                    WalletActionButton(
                        text = "Delete Category",
                        containerColor = colors.expenseSurface,
                        contentColor = colors.expenseText,
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showDeleteConfirm && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = colors.card,
            title = { Text("Delete \"${existing?.name ?: name}\"?", color = colors.textPrimary) },
            text = {
                Text(
                    "This removes the category and any linked auto-categorisation rules. Past transactions will be kept as Uncategorised.",
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDelete()
                }) { Text("Delete", color = colors.expenseText) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel", color = colors.textSecondary) }
            }
        )
    }
}

@Composable
private fun RuleEditorSheet(
    existing: CategorisationRuleEntity?,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    onSave: (CategorisationRuleEntity) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var pattern by remember { mutableStateOf(existing?.pattern.orEmpty()) }
    var matchType by remember { mutableStateOf(existing?.matchType ?: RuleMatchType.CONTAINS) }
    var categoryId by remember { mutableStateOf(existing?.categoryId ?: categories.firstOrNull()?.id ?: 1L) }
    var txType by remember { mutableStateOf(existing?.transactionType) }
    var accountId by remember { mutableStateOf(existing?.accountId) }
    var minAmt by remember { mutableStateOf(existing?.minAmountMinor?.let { MoneyMath.minorToBigDecimal(it).toPlainString() }.orEmpty()) }
    var maxAmt by remember { mutableStateOf(existing?.maxAmountMinor?.let { MoneyMath.minorToBigDecimal(it).toPlainString() }.orEmpty()) }
    var priority by remember { mutableStateOf((existing?.priority ?: 50).toString()) }
    var showCatSheet by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.card) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Text(if (existing == null) "New Smart Rule" else "Edit Rule", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary) }
            item {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Rule name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            item {
                WalletSegmentedControl(
                    options = RuleMatchType.entries,
                    selected = matchType,
                    labelOf = { it.label },
                    onSelect = { matchType = it }
                )
            }
            item {
                OutlinedTextField(value = pattern, onValueChange = { pattern = it }, label = { Text("Merchant keyword (e.g. Rimi, Wolt, TalTech)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            item {
                val selectedCat = categories.firstOrNull { it.id == categoryId }
                WalletPickerField(
                    label = "Assign Category",
                    value = selectedCat?.name ?: "Select category",
                    onClick = { showCatSheet = true }
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(value = minAmt, onValueChange = { minAmt = it }, label = { Text("Min € (opt)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = maxAmt, onValueChange = { maxAmt = it }, label = { Text("Max € (opt)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = priority, onValueChange = { if (it.all(Char::isDigit)) priority = it }, label = { Text("Priority") }, singleLine = true, modifier = Modifier.weight(0.8f))
                }
            }
            item {
                WalletActionButton(
                    text = "Save Rule",
                    onClick = {
                        if (pattern.isNotBlank()) {
                            onSave(
                                (existing ?: CategorisationRuleEntity(name = name.ifBlank { pattern }, pattern = pattern, categoryId = categoryId)).copy(
                                    name = name.trim().ifBlank { pattern.trim() },
                                    matchType = matchType,
                                    pattern = pattern.trim(),
                                    categoryId = categoryId,
                                    transactionType = txType,
                                    accountId = accountId,
                                    minAmountMinor = minAmt.takeIf { it.isNotBlank() }?.let { MoneyMath.parseToMinorUnits(it) },
                                    maxAmountMinor = maxAmt.takeIf { it.isNotBlank() }?.let { MoneyMath.parseToMinorUnits(it) },
                                    priority = priority.toIntOrNull() ?: 50
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (onDelete != null) {
                    Spacer(Modifier.height(8.dp))
                    WalletActionButton(
                        text = "Delete Rule",
                        containerColor = colors.expenseSurface,
                        contentColor = colors.expenseText,
                        onClick = onDelete,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showCatSheet) {
        WalletOptionSheet(
            title = "Target Category",
            items = categories,
            selected = categories.firstOrNull { it.id == categoryId },
            labelOf = { "${it.name} (${it.type.name.lowercase()})" },
            leadingOf = { CategoryIconBadge(it.iconKey, it.colorHex, containerSize = 30.dp, iconSize = 16.dp) },
            onSelect = { categoryId = it.id },
            onDismiss = { showCatSheet = false }
        )
    }
}
