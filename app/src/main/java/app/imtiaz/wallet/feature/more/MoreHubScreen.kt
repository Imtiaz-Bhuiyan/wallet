package app.imtiaz.wallet.feature.more

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.designsystem.components.BentoCard
import app.imtiaz.wallet.core.designsystem.components.CategoryIconBadge
import app.imtiaz.wallet.core.designsystem.components.DotMatrixBadge
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.feature.navigation.WalletRoutes

private data class MoreTile(
    val route: String,
    val title: String,
    val subtitle: String,
    val iconKey: String,
    val colorHex: Long,
    val badge: String? = null
)

private data class MoreSection(
    val heading: String,
    val tiles: List<MoreTile>
)

@Composable
fun MoreHubScreen(
    pendingCapturesCount: Int,
    cloudSyncEnabled: Boolean = false,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val sections = listOf(
        MoreSection(
            heading = "DAILY TOOLS",
            tiles = listOf(
                MoreTile(WalletRoutes.ACCOUNTS, "Accounts", "Balances & reconciliation", "bank", 0xFFD2F86A),
                MoreTile(WalletRoutes.CATEGORIES, "Categories & Rules", "Icons & auto-sorting", "category", 0xFFFFD66B),
                MoreTile(WalletRoutes.CALENDAR, "Calendar", "Daily cashflow view", "calendar", 0xFF83B9FF),
                MoreTile(WalletRoutes.RECEIPT_SCANNER, "Receipt Scanner", "Offline photo scan", "receipt", 0xFF7BE8E3)
            )
        ),
        MoreSection(
            heading = "PLANNING & REPORTS",
            tiles = listOf(
                MoreTile(WalletRoutes.BUDGETS, "Budgets", "Limits & daily allowance", "budget", 0xFFBCA7FF),
                MoreTile(WalletRoutes.GOALS, "Savings Goals", "Targets & milestones", "savings", 0xFF68E5A1),
                MoreTile(WalletRoutes.RECURRING, "Recurring Bills", "Subscriptions & schedules", "recurring", 0xFFFF856F),
                MoreTile(WalletRoutes.EXTRAS, "Recap, Receipts & Audit", "Monthly report, debts & health", "star", 0xFFFFD66B)
            )
        ),
        MoreSection(
            heading = "AUTOMATION",
            tiles = listOf(
                MoreTile(
                    WalletRoutes.AUTO_CAPTURE,
                    "Auto Capture",
                    "Local bank alerts",
                    "capture",
                    0xFFD2F86A,
                    badge = if (pendingCapturesCount > 0) "$pendingCapturesCount NEW" else "LOCAL"
                )
            )
        ),
        MoreSection(
            heading = "DATA & SYNC",
            tiles = listOf(
                MoreTile(WalletRoutes.IMPORT_EXPORT, "Import & Export", "CSV, JSON & PDF reports", "import", 0xFFE4C1F9),
                MoreTile(WalletRoutes.BACKUPS, "Local Backups", "Encrypted device backups", "backup", 0xFF68E5A1),
                MoreTile(
                    WalletRoutes.CLOUD_SYNC,
                    "Cloud Sync",
                    "Encrypted Google Drive",
                    "cloud",
                    0xFF83B9FF,
                    badge = if (cloudSyncEnabled) "E2EE ON" else "OPTIONAL"
                )
            )
        ),
        MoreSection(
            heading = "SETTINGS",
            tiles = listOf(
                MoreTile(WalletRoutes.APPEARANCE, "Appearance", "Themes, accents & icon", "appearance", 0xFFFFA8D5),
                MoreTile(WalletRoutes.PRIVACY, "Security & Privacy", "Biometric, PIN & controls", "security", 0xFF83B9FF),
                MoreTile(WalletRoutes.UPDATES, "App Updates", "Verified GitHub releases", "update", 0xFFD2F86A),
                MoreTile(WalletRoutes.SETTINGS, "Preferences", "Currency, dates & format", "settings", 0xFFD6D6D6)
            )
        )
    )

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 152.dp),
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary)
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = spacing.md,
            end = spacing.md,
            top = spacing.sm,
            bottom = 124.dp + navBarBottomPadding
        ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(modifier = Modifier.padding(bottom = 2.dp)) {
                Text("MODULES // FREE FOREVER", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Text("More", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
            }
        }

        sections.forEach { section ->
            item(key = "sec_${section.heading}", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = section.heading,
                    style = WalletTextStyles.dotLabel,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                )
            }
            items(section.tiles, key = { it.route }) { tile ->
                BentoCard(
                    onClick = { onNavigate(tile.route) },
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        CategoryIconBadge(tile.iconKey, tile.colorHex, containerSize = 40.dp, iconSize = 20.dp)
                        if (tile.badge != null) {
                            DotMatrixBadge(tile.badge)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = tile.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tile.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
