package app.imtiaz.wallet.core.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/**
 * Custom styled selector trigger field (replaces generic Android Spinners/Dropdowns).
 */
@Composable
fun WalletPickerField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    maxValueLines: Int = 2,
    leading: (@Composable () -> Unit)? = null
) {
    val colors = WalletTheme.colors
    Column(modifier = modifier) {
        Text(
            text = label.uppercase(),
            style = WalletTextStyles.dotLabel,
            color = colors.textSecondary,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.bgSecondary)
                .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
                maxLines = maxValueLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Custom searchable themed bottom-sheet picker (never uses native Android spinner menus).
 */
@Composable
fun <T> WalletOptionSheet(
    title: String,
    items: List<T>,
    selected: T?,
    labelOf: (T) -> String,
    subtitleOf: ((T) -> String?)? = null,
    leadingOf: (@Composable (T) -> Unit)? = null,
    searchable: Boolean = true,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val filtered = remember(items, query) {
        if (query.isBlank()) items
        else items.filter { labelOf(it).contains(query.trim(), ignoreCase = true) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.card,
        contentColor = colors.textPrimary,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
            if (searchable && items.size > 5) {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search...", color = colors.textSecondary) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null, tint = colors.textSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.border,
                        focusedContainerColor = colors.bgSecondary,
                        unfocusedContainerColor = colors.bgSecondary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered) { item ->
                    val isSelected = item == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isSelected) colors.accent.copy(alpha = 0.16f) else colors.bgSecondary)
                            .border(
                                1.dp,
                                if (isSelected) colors.accent else colors.border.copy(alpha = 0.4f),
                                RoundedCornerShape(16.dp)
                            )
                            .clickable {
                                onSelect(item)
                                onDismiss()
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (leadingOf != null) {
                            leadingOf(item)
                            Spacer(Modifier.width(12.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = labelOf(item),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = subtitleOf?.invoke(item)
                            if (!sub.isNullOrBlank()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = if (colors.isDark) colors.accent else colors.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Custom themed Date Picker Bottom Sheet (Monday-first by default, follows Wallet theme).
 */
@Composable
fun WalletDatePickerSheet(
    initialDate: LocalDate,
    weekStartsMonday: Boolean = true,
    onSelect: (LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var currentMonth by remember { mutableStateOf(YearMonth.from(initialDate)) }
    var selectedDate by remember { mutableStateOf(initialDate) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val dayHeaders = remember(weekStartsMonday) {
        if (weekStartsMonday) listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
        else listOf("Su", "Mo", "Tu", "We", "Th", "Fr", "Sa")
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = { currentMonth = currentMonth.minusMonths(1) }) {
                    Icon(Icons.Outlined.ChevronLeft, contentDescription = "Previous month", tint = colors.textPrimary)
                }
                Text(
                    text = "${currentMonth.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${currentMonth.year}",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
                IconButton(onClick = { currentMonth = currentMonth.plusMonths(1) }) {
                    Icon(Icons.Outlined.ChevronRight, contentDescription = "Next month", tint = colors.textPrimary)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                dayHeaders.forEach { d ->
                    Text(
                        text = d,
                        style = WalletTextStyles.dotLabel,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            val firstOfMonth = currentMonth.atDay(1)
            val offset = if (weekStartsMonday) {
                (firstOfMonth.dayOfWeek.value - DayOfWeek.MONDAY.value + 7) % 7
            } else {
                firstOfMonth.dayOfWeek.value % 7
            }
            val totalDays = currentMonth.lengthOfMonth()
            val cells = buildList<LocalDate?> {
                repeat(offset) { add(null) }
                for (day in 1..totalDays) add(currentMonth.atDay(day))
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(7),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(256.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(cells) { cellDate ->
                    if (cellDate == null) {
                        Box(Modifier.size(38.dp))
                    } else {
                        val isSelected = cellDate == selectedDate
                        val isToday = cellDate == LocalDate.now()
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isSelected -> colors.accent
                                        isToday -> colors.elevated
                                        else -> Color.Transparent
                                    }
                                )
                                .clickable { selectedDate = cellDate },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = cellDate.dayOfMonth.toString(),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal
                                ),
                                color = if (isSelected) colors.onAccent else colors.textPrimary
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                WalletActionButton(
                    text = "Today",
                    onClick = {
                        val today = LocalDate.now()
                        onSelect(today)
                        onDismiss()
                    },
                    containerColor = colors.elevated,
                    contentColor = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                WalletActionButton(
                    text = "Confirm",
                    onClick = {
                        onSelect(selectedDate)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1.5f)
                )
            }
        }
    }
}

/**
 * Custom themed Time Picker Bottom Sheet (supports 12h & 24h).
 */
@Composable
fun WalletTimePickerSheet(
    initialTime: LocalTime,
    use24Hour: Boolean = true,
    onSelect: (LocalTime) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var hour by remember { mutableIntStateOf(initialTime.hour) }
    var minute by remember { mutableIntStateOf(initialTime.minute) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Select Time",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
            Spacer(Modifier.height(16.dp))

            val displayHour = if (use24Hour) hour else {
                val h = hour % 12
                if (h == 0) 12 else h
            }
            val amPm = if (hour < 12) "AM" else "PM"

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                TimeStepperColumn(
                    label = "HOUR",
                    display = displayHour.toString().padStart(2, '0'),
                    onIncrement = { hour = (hour + 1) % 24 },
                    onDecrement = { hour = (hour + 23) % 24 }
                )
                Text(":", style = WalletTextStyles.mainBalance, color = colors.textPrimary)
                TimeStepperColumn(
                    label = "MIN",
                    display = minute.toString().padStart(2, '0'),
                    onIncrement = { minute = (minute + 1) % 60 },
                    onDecrement = { minute = (minute + 59) % 60 }
                )
                if (!use24Hour) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("PERIOD", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.accent)
                                .clickable { hour = (hour + 12) % 24 }
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Text(amPm, style = MaterialTheme.typography.titleMedium, color = colors.onAccent)
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                WalletActionButton(
                    text = "Now",
                    onClick = {
                        onSelect(LocalTime.now().withSecond(0).withNano(0))
                        onDismiss()
                    },
                    containerColor = colors.elevated,
                    contentColor = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                WalletActionButton(
                    text = "Confirm",
                    onClick = {
                        onSelect(LocalTime.of(hour, minute))
                        onDismiss()
                    },
                    modifier = Modifier.weight(1.5f)
                )
            }
        }
    }
}

@Composable
private fun TimeStepperColumn(
    label: String,
    display: String,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit
) {
    val colors = WalletTheme.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = WalletTextStyles.dotLabel, color = colors.textSecondary)
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .size(64.dp, 36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.elevated)
                .clickable(onClick = onIncrement),
            contentAlignment = Alignment.Center
        ) {
            Text("+", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .size(64.dp, 54.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.bgSecondary)
                .border(1.dp, colors.border, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(display, style = WalletTextStyles.mainBalance, color = colors.textPrimary)
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .size(64.dp, 36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.elevated)
                .clickable(onClick = onDecrement),
            contentAlignment = Alignment.Center
        ) {
            Text("−", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
        }
    }
}
