package app.imtiaz.wallet.feature.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.designsystem.theme.WalletPalette
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme

object WalletRoutes {
    const val HOME = "home"
    const val ACTIVITY = "activity"
    const val ANALYTICS = "analytics"
    const val MORE = "more"
    const val ACCOUNTS = "accounts"
    const val EXPENSES = "expenses"
    const val BUDGETS = "budgets"
    const val GOALS = "goals"
    const val RECURRING = "recurring"
    const val CATEGORIES = "categories"
    const val CALENDAR = "calendar"
    const val AUTO_CAPTURE = "autocapture"
    const val RECEIPT_SCANNER = "receipt_scanner"
    const val IMPORT_EXPORT = "import_export"
    const val BACKUPS = "backups"
    const val CLOUD_SYNC = "cloud_sync"
    const val APPEARANCE = "appearance"
    const val SETTINGS = "settings"
    const val UPDATES = "updates"
    const val PRIVACY = "privacy"
    const val EXTRAS = "extras"

    val topLevel = setOf(HOME, ACTIVITY, ANALYTICS, MORE)
}

enum class QuickAddAction(val label: String, val icon: ImageVector) {
    EXPENSE("Add expense", Icons.Outlined.ArrowUpward),
    INCOME("Add income", Icons.Outlined.ArrowDownward),
    TRANSFER("Transfer money", Icons.Outlined.SwapHoriz),
    REVIEW_CAPTURED("Review captured", Icons.Outlined.NotificationsActive),
    SCAN_RECEIPT("Scan receipt", Icons.Outlined.DocumentScanner)
}

private data class NavTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val leftTabs = listOf(
    NavTab(WalletRoutes.HOME, "Home", Icons.Outlined.Home),
    NavTab(WalletRoutes.ACTIVITY, "Activity", Icons.Outlined.ReceiptLong)
)

private val rightTabs = listOf(
    NavTab(WalletRoutes.ANALYTICS, "Analytics", Icons.Outlined.Analytics),
    NavTab(WalletRoutes.MORE, "More", Icons.Outlined.GridView)
)

/**
 * Custom floating rounded bottom navigation bar (Section 6) with central lime '+' button
 * and long-press quick-action menu.
 */
@Composable
fun WalletFloatingBottomBar(
    currentRoute: String?,
    pendingCapturesCount: Int,
    onSelectRoute: (String) -> Unit,
    onQuickAddClick: () -> Unit,
    onQuickAddLongPress: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val haptics = LocalHapticFeedback.current
    val hapticsEnabled = WalletTheme.uiConfig.hapticsEnabled

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .shadow(
                    elevation = if (colors.isDark) 10.dp else 8.dp,
                    shape = RoundedCornerShape(28.dp),
                    ambientColor = Color.Black.copy(alpha = 0.25f),
                    spotColor = Color.Black.copy(alpha = 0.25f)
                ),
            shape = RoundedCornerShape(28.dp),
            color = colors.navBarBg,
            border = androidx.compose.foundation.BorderStroke(1.dp, colors.navBarBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                leftTabs.forEach { tab ->
                    BottomNavItem(
                        tab = tab,
                        selected = currentRoute == tab.route,
                        badgeCount = 0,
                        onClick = { onSelectRoute(tab.route) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Distinctive central Lime '+' button with long-press quick actions
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(colors.accent)
                        .semantics { contentDescription = "Add transaction" }
                        .combinedClickable(
                            onClick = {
                                if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onQuickAddClick()
                            },
                            onLongClick = {
                                if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onQuickAddLongPress()
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        tint = WalletPalette.DarkOnBright,
                        modifier = Modifier.size(26.dp)
                    )
                }

                rightTabs.forEach { tab ->
                    BottomNavItem(
                        tab = tab,
                        selected = currentRoute == tab.route,
                        badgeCount = if (tab.route == WalletRoutes.MORE) pendingCapturesCount else 0,
                        onClick = { onSelectRoute(tab.route) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomNavItem(
    tab: NavTab,
    selected: Boolean,
    badgeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val iconColor by animateColorAsState(
        targetValue = if (selected) {
            if (colors.isDark) colors.accent else colors.textPrimary
        } else colors.textSecondary,
        animationSpec = tween(200),
        label = "navIconColor"
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "navScale"
    )

    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = tab.label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (selected) colors.accent.copy(alpha = if (colors.isDark) 0.16f else 0.45f)
                        else Color.Transparent
                    )
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(21.dp)
                )
            }
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(colors.expenseText)
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = tab.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = iconColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Adaptive NavigationRail for Android tablets & landscape screens (>= 600dp).
 */
@Composable
fun WalletAdaptiveNavRail(
    currentRoute: String?,
    pendingCapturesCount: Int,
    onSelectRoute: (String) -> Unit,
    onQuickAddClick: () -> Unit,
    onQuickAddLongPress: () -> Unit
) {
    val colors = WalletTheme.colors
    val allTabs = leftTabs + rightTabs

    NavigationRail(
        containerColor = colors.navBarBg,
        contentColor = colors.textPrimary,
        header = {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.accent)
                    .combinedClickable(
                        onClick = onQuickAddClick,
                        onLongClick = onQuickAddLongPress
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "Add transaction",
                    tint = WalletPalette.DarkOnBright,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    ) {
        allTabs.forEach { tab ->
            val selected = currentRoute == tab.route
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectRoute(tab.route) },
                icon = {
                    BadgedBox(
                        badge = {
                            if (tab.route == WalletRoutes.MORE && pendingCapturesCount > 0) {
                                Badge(containerColor = colors.expenseText)
                            }
                        }
                    ) {
                        Icon(tab.icon, contentDescription = tab.label, modifier = Modifier.size(21.dp))
                    }
                },
                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = if (colors.isDark) colors.accent else colors.textPrimary,
                    selectedTextColor = if (colors.isDark) colors.accent else colors.textPrimary,
                    indicatorColor = colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.5f),
                    unselectedIconColor = colors.textSecondary,
                    unselectedTextColor = colors.textSecondary
                )
            )
        }
    }
}

/**
 * Long-press Quick Actions sheet for the central '+' button (Section 6).
 */
@Composable
fun QuickAddActionsSheet(
    onAction: (QuickAddAction) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Quick Actions", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            QuickAddAction.entries.forEach { action ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.bgSecondary)
                        .border(1.dp, colors.border.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .clickable {
                            onDismiss()
                            onAction(action)
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(colors.accent.copy(alpha = if (colors.isDark) 0.2f else 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = action.icon,
                            contentDescription = null,
                            tint = if (colors.isDark) colors.accent else colors.textPrimary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Text(
                        text = action.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                }
            }
        }
    }
}
