package app.imtiaz.wallet.core.designsystem.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.AttachMoney
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Coffee
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.LocalGroceryStore
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Work
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

object WalletIcons {
    val allIconKeys: List<Pair<String, ImageVector>> = listOf(
        "groceries" to Icons.Outlined.LocalGroceryStore,
        "dining" to Icons.Outlined.Restaurant,
        "coffee" to Icons.Outlined.Coffee,
        "transport" to Icons.Outlined.DirectionsBus,
        "rent" to Icons.Outlined.Home,
        "utilities" to Icons.Outlined.Bolt,
        "subscriptions" to Icons.Outlined.Subscriptions,
        "education" to Icons.Outlined.School,
        "health" to Icons.Outlined.HealthAndSafety,
        "fitness" to Icons.Outlined.FitnessCenter,
        "shopping" to Icons.Outlined.ShoppingBag,
        "clothing" to Icons.Outlined.Checkroom,
        "entertainment" to Icons.Outlined.Movie,
        "travel" to Icons.Outlined.Flight,
        "tech" to Icons.Outlined.Laptop,
        "phone" to Icons.Outlined.PhoneAndroid,
        "pets" to Icons.Outlined.Pets,
        "gift" to Icons.Outlined.CardGiftcard,
        "salary" to Icons.Outlined.Work,
        "freelance" to Icons.Outlined.AutoAwesome,
        "investment" to Icons.Outlined.TrendingUp,
        "savings" to Icons.Outlined.Savings,
        "cash" to Icons.Outlined.Payments,
        "bank" to Icons.Outlined.AccountBalance,
        "card" to Icons.Outlined.CreditCard,
        "credit_card" to Icons.Outlined.CreditCard,
        "wallet" to Icons.Outlined.AccountBalanceWallet,
        "transfer" to Icons.Outlined.SwapHoriz,
        "receipt" to Icons.Outlined.ReceiptLong,
        "recurring" to Icons.Outlined.Autorenew,
        "budget" to Icons.Outlined.PieChart,
        "calendar" to Icons.Outlined.CalendarMonth,
        "analytics" to Icons.Outlined.Analytics,
        "capture" to Icons.Outlined.NotificationsActive,
        "money" to Icons.Outlined.AttachMoney,
        "star" to Icons.Outlined.Star,
        "category" to Icons.Outlined.Category,
        "more" to Icons.Outlined.GridView,
        "settings" to Icons.Outlined.Settings,
        "appearance" to Icons.Outlined.Palette,
        "security" to Icons.Outlined.Security,
        "backup" to Icons.Outlined.Backup,
        "cloud" to Icons.Outlined.CloudSync,
        "import" to Icons.Outlined.Download,
        "export" to Icons.Outlined.Upload,
        "update" to Icons.Outlined.SystemUpdate,
        "add" to Icons.Outlined.Add
    )

    private val map = allIconKeys.toMap()

    fun byKey(key: String?): ImageVector = map[key?.lowercase()] ?: Icons.Outlined.Category

    val categoryColorSwatches: List<Long> = listOf(
        0xFFD2F86A, // Lime
        0xFFBCA7FF, // Lavender
        0xFF68E5A1, // Mint
        0xFFFF856F, // Coral
        0xFFFFD66B, // Yellow
        0xFF83B9FF, // Sky Blue
        0xFFFFA8D5, // Pink Pop
        0xFF7BE8E3, // Aqua
        0xFFFFB76B, // Tangerine
        0xFFC8E6A0, // Matcha
        0xFFE4C1F9, // Lilac
        0xFFD6D6D6  // Mono Silver
    )

    fun colorFromHex(hex: Long): Color = Color(hex)
}
