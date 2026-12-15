package app.imtiaz.wallet.feature.more

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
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

@Composable
fun MoreHubScreen(
    pendingCapturesCount: Int,
    cloudSyncEnabled: Boolean = false,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing

    val tiles = listOf(
        MoreTile(WalletRoutes.ACCOUNTS, "Accounts", "Balances & reconciliation", "bank", 0xFFD2F86A),
        MoreTile(WalletRoutes.BUDGETS, "Budgets", "Limits & daily runway", "budget", 0xFFBCA7FF),
        MoreTile(WalletRoutes.GOALS, "Savings Goals", "Targets & milestones", "savings", 0xFF68E5A1),
        MoreTile(WalletRoutes.RECURRING, "Recurring", "Bills & subscriptions", "recurring", 0xFFFF856F),
        MoreTile(WalletRoutes.CATEGORIES, "Categories & Rules", "Custom icons & auto-rules", "category", 0xFFFFD66B),
        MoreTile(WalletRoutes.CALENDAR, "Calendar", "Monthly cashflow map", "calendar", 0xFF83B9FF),
        MoreTile(
            WalletRoutes.AUTO_CAPTURE,
            "Auto Capture",
            "Bank notification reader",
            "capture",
            0xFFD2F86A,
            badge = if (pendingCapturesCount > 0) "$pendingCapturesCount NEW" else "LOCAL"
        ),
        MoreTile(WalletRoutes.RECEIPT_SCANNER, "Receipt Scanner", "On-device offline OCR", "receipt", 0xFF7BE8E3),
        MoreTile(WalletRoutes.IMPORT_EXPORT, "Import & Export", "Saldori CSV, JSON, PDF", "import", 0xFFE4C1F9),
        MoreTile(WalletRoutes.BACKUPS, "Backups", "Encrypted SAF snapshots", "backup", 0xFF68E5A1),
        MoreTile(
            WalletRoutes.CLOUD_SYNC,
            "Cloud Sync",
            "Encrypted Drive sync",
            "cloud",
            0xFF83B9FF,
            badge = if (cloudSyncEnabled) "E2EE ON" else "OPTIONAL"
        ),
        MoreTile(WalletRoutes.APPEARANCE, "Appearance", "Themes, accents & icons", "appearance", 0xFFFFA8D5),
        MoreTile(WalletRoutes.PRIVACY, "Security & Privacy", "Biometric, PIN & audit", "security", 0xFF83B9FF),
        MoreTile(WalletRoutes.EXTRAS, "Extras & Debts", "Streaks, lent & templates", "star", 0xFFFFD66B),
        MoreTile(WalletRoutes.UPDATES, "App Updates", "GitHub Releases verifier", "update", 0xFFD2F86A),
        MoreTile(WalletRoutes.SETTINGS, "Settings", "Currency, dates & format", "settings", 0xFFD6D6D6)
    )

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 156.dp),
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = spacing.md, end = spacing.md, top = spacing.sm, bottom = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(modifier = Modifier.padding(bottom = 6.dp)) {
                Text("MODULES // FREE FOREVER", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Text("More", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
            }
        }

        items(tiles, key = { it.route }) { tile ->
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
                Spacer(Modifier.height(12.dp))
                Text(
                    text = tile.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = tile.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
