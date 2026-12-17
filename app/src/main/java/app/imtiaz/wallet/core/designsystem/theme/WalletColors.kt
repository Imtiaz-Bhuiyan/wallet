package app.imtiaz.wallet.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.imtiaz.wallet.core.model.AccentPreset
import kotlin.math.max
import kotlin.math.min

/**
 * Exact Wallet Colour System (Section 4):
 * Expressive dark, independently crafted light mode, and true AMOLED black.
 */
object WalletPalette {
    // Dark Mode
    val DarkBgPrimary = Color(0xFF101010)
    val DarkBgSecondary = Color(0xFF181818)
    val DarkCard = Color(0xFF222222)
    val DarkElevated = Color(0xFF2B2B2B)
    val DarkTextPrimary = Color(0xFFF6F6F6)
    val DarkTextSecondary = Color(0xFFAAAAAA)
    val DarkBorder = Color(0xFF2F2F2F)

    val DarkLime = Color(0xFFD2F86A)
    val DarkLavender = Color(0xFFBCA7FF)
    val DarkMint = Color(0xFF68E5A1)
    val DarkCoral = Color(0xFFFF856F)
    val DarkYellow = Color(0xFFFFD66B)
    val DarkBlue = Color(0xFF83B9FF)

    // AMOLED Black
    val AmoledBgPrimary = Color(0xFF000000)
    val AmoledBgSecondary = Color(0xFF0B0B0B)
    val AmoledCard = Color(0xFF141414)
    val AmoledElevated = Color(0xFF1F1F1F)
    val AmoledBorder = Color(0xFF242424)

    // Light Mode (Independently Designed — zero reused dark translucency)
    val LightBgPrimary = Color(0xFFF6F5F0)
    val LightBgSecondary = Color(0xFFEFEFE9)
    val LightCard = Color(0xFFFFFFFF)
    val LightElevated = Color(0xFFF9F8F4)
    val LightTextPrimary = Color(0xFF171717)
    val LightTextSecondary = Color(0xFF626262)
    val LightBorder = Color(0xFFE3E2DB)

    val LightLime = Color(0xFFC7EF59)
    val LightLavender = Color(0xFFDCD1FF)
    val LightIncomeBg = Color(0xFFDCF5E5)
    val LightExpenseBg = Color(0xFFFFE4DE)
    val LightIncomeText = Color(0xFF166B43)
    val LightExpenseText = Color(0xFFAD3F2B)
    val LightYellowBg = Color(0xFFFFF2C6)
    val LightYellowText = Color(0xFF7A5600)
    val LightBlueBg = Color(0xFFDFEFFF)
    val LightBlueText = Color(0xFF1A5296)

    // Nothing Bento Kinetic pastel tile fills (independently tuned for Dark & Light Mode)
    val DarkBentoMint = Color(0xFF8BD4AC)
    val DarkBentoCoral = Color(0xFFE59789)
    val DarkBentoLavender = Color(0xFFC3B5EC)
    val DarkBentoYellow = Color(0xFFE7CC80)

    val LightBentoMint = Color(0xFFC6F3D7)
    val LightBentoCoral = Color(0xFFFFD6CF)
    val LightBentoLavender = Color(0xFFDCD1FF)
    val LightBentoYellow = Color(0xFFFFEBA8)

    val DarkOnBright = Color(0xFF121212)

    /**
     * WCAG 2.1 contrast ratio helper (AA requires >= 4.5 for normal text, >= 3.0 for large text).
     */
    fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = foreground.luminance().toDouble()
        val l2 = background.luminance().toDouble()
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    fun readableTextOn(background: Color): Color {
        val darkRatio = contrastRatio(DarkOnBright, background)
        val lightRatio = contrastRatio(DarkTextPrimary, background)
        return if (darkRatio >= lightRatio) DarkOnBright else DarkTextPrimary
    }
}

@Immutable
data class WalletExtendedColors(
    val isDark: Boolean,
    val bgPrimary: Color,
    val bgSecondary: Color,
    val card: Color,
    val elevated: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val secondaryAccent: Color,
    val onSecondaryAccent: Color,
    val incomeSurface: Color,
    val incomeText: Color,
    val expenseSurface: Color,
    val expenseText: Color,
    val highlightSurface: Color,
    val highlightText: Color,
    val infoSurface: Color,
    val infoText: Color,
    val bentoMint: Color,
    val bentoCoral: Color,
    val bentoLavender: Color,
    val bentoYellow: Color,
    val bentoInk: Color,
    val navBarBg: Color,
    val navBarBorder: Color,
    val chartGrid: Color,
    val chartDotFill: Color,
    val pressedOverlay: Color,
    val scrim: Color
)

fun darkExtendedColors(accentPreset: AccentPreset, customAccentHex: Long? = null): WalletExtendedColors {
    val accent = Color(customAccentHex ?: accentPreset.darkHex)
    return WalletExtendedColors(
        isDark = true,
        bgPrimary = WalletPalette.DarkBgPrimary,
        bgSecondary = WalletPalette.DarkBgSecondary,
        card = WalletPalette.DarkCard,
        elevated = WalletPalette.DarkElevated,
        border = WalletPalette.DarkBorder,
        textPrimary = WalletPalette.DarkTextPrimary,
        textSecondary = WalletPalette.DarkTextSecondary,
        accent = accent,
        onAccent = WalletPalette.readableTextOn(accent),
        secondaryAccent = WalletPalette.DarkLavender,
        onSecondaryAccent = WalletPalette.DarkOnBright,
        incomeSurface = Color(0xFF183124),
        incomeText = WalletPalette.DarkMint,
        expenseSurface = Color(0xFF361E1A),
        expenseText = WalletPalette.DarkCoral,
        highlightSurface = Color(0xFF332B16),
        highlightText = WalletPalette.DarkYellow,
        infoSurface = Color(0xFF1A283A),
        infoText = WalletPalette.DarkBlue,
        bentoMint = WalletPalette.DarkBentoMint,
        bentoCoral = WalletPalette.DarkBentoCoral,
        bentoLavender = WalletPalette.DarkBentoLavender,
        bentoYellow = WalletPalette.DarkBentoYellow,
        bentoInk = WalletPalette.DarkOnBright,
        navBarBg = Color(0xFF1B1B1B),
        navBarBorder = Color(0xFF303030),
        chartGrid = Color(0xFF333333),
        chartDotFill = Color(0xFF121212).copy(alpha = 0.22f),
        pressedOverlay = Color.White.copy(alpha = 0.08f),
        scrim = Color.Black.copy(alpha = 0.62f)
    )
}

fun amoledExtendedColors(accentPreset: AccentPreset, customAccentHex: Long? = null): WalletExtendedColors {
    val base = darkExtendedColors(accentPreset, customAccentHex)
    return base.copy(
        bgPrimary = WalletPalette.AmoledBgPrimary,
        bgSecondary = WalletPalette.AmoledBgSecondary,
        card = WalletPalette.AmoledCard,
        elevated = WalletPalette.AmoledElevated,
        border = WalletPalette.AmoledBorder,
        navBarBg = Color(0xFF101010),
        navBarBorder = Color(0xFF252525),
        chartGrid = Color(0xFF262626)
    )
}

fun lightExtendedColors(accentPreset: AccentPreset, customAccentHex: Long? = null): WalletExtendedColors {
    val accent = Color(customAccentHex ?: accentPreset.lightHex)
    return WalletExtendedColors(
        isDark = false,
        bgPrimary = WalletPalette.LightBgPrimary,
        bgSecondary = WalletPalette.LightBgSecondary,
        card = WalletPalette.LightCard,
        elevated = WalletPalette.LightElevated,
        border = WalletPalette.LightBorder,
        textPrimary = WalletPalette.LightTextPrimary,
        textSecondary = WalletPalette.LightTextSecondary,
        accent = accent,
        onAccent = WalletPalette.readableTextOn(accent),
        secondaryAccent = WalletPalette.LightLavender,
        onSecondaryAccent = WalletPalette.LightTextPrimary,
        incomeSurface = WalletPalette.LightIncomeBg,
        incomeText = WalletPalette.LightIncomeText,
        expenseSurface = WalletPalette.LightExpenseBg,
        expenseText = WalletPalette.LightExpenseText,
        highlightSurface = WalletPalette.LightYellowBg,
        highlightText = WalletPalette.LightYellowText,
        infoSurface = WalletPalette.LightBlueBg,
        infoText = WalletPalette.LightBlueText,
        bentoMint = WalletPalette.LightBentoMint,
        bentoCoral = WalletPalette.LightBentoCoral,
        bentoLavender = WalletPalette.LightBentoLavender,
        bentoYellow = WalletPalette.LightBentoYellow,
        bentoInk = WalletPalette.LightTextPrimary,
        navBarBg = Color(0xFFFFFFFF),
        navBarBorder = Color(0xFFE2E1D9),
        chartGrid = Color(0xFFE6E5DD),
        chartDotFill = Color(0xFF171717).copy(alpha = 0.16f),
        pressedOverlay = Color.Black.copy(alpha = 0.06f),
        scrim = Color.Black.copy(alpha = 0.42f)
    )
}
