package app.imtiaz.wallet.core.designsystem.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import app.imtiaz.wallet.core.model.AccentPreset
import app.imtiaz.wallet.core.model.AnimationIntensity
import app.imtiaz.wallet.core.model.DensityMode
import app.imtiaz.wallet.core.model.ThemeMode

@Immutable
data class WalletSpacing(
    val xxs: Dp = 4.dp,
    val xs: Dp = 8.dp,
    val sm: Dp = 12.dp,
    val md: Dp = 16.dp,
    val lg: Dp = 24.dp,
    val xl: Dp = 32.dp,
    val cardPadding: Dp = 16.dp,
    val cardRadius: Dp = 22.dp,
    val buttonRadius: Dp = 14.dp
)

@Immutable
data class WalletUiConfig(
    val densityMode: DensityMode = DensityMode.COMFORTABLE,
    val animationIntensity: AnimationIntensity = AnimationIntensity.FULL,
    val hapticsEnabled: Boolean = true,
    val hideAmounts: Boolean = false
)

val LocalWalletColors = staticCompositionLocalOf { darkExtendedColors(AccentPreset.LIME) }
val LocalWalletSpacing = staticCompositionLocalOf { WalletSpacing() }
val LocalWalletUiConfig = staticCompositionLocalOf { WalletUiConfig() }

object WalletTheme {
    val colors: WalletExtendedColors
        @Composable get() = LocalWalletColors.current

    val spacing: WalletSpacing
        @Composable get() = LocalWalletSpacing.current

    val uiConfig: WalletUiConfig
        @Composable get() = LocalWalletUiConfig.current
}

val WalletShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun WalletTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    accentPreset: AccentPreset = AccentPreset.LIME,
    customAccentHex: Long? = null,
    dynamicColors: Boolean = false,
    densityMode: DensityMode = DensityMode.COMFORTABLE,
    animationIntensity: AnimationIntensity = AnimationIntensity.FULL,
    hapticsEnabled: Boolean = true,
    hideAmounts: Boolean = false,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.DARK, ThemeMode.AMOLED -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }

    val context = LocalContext.current
    val dynamicScheme = if (dynamicColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else null

    val baseExtended = when {
        themeMode == ThemeMode.AMOLED -> amoledExtendedColors(accentPreset, customAccentHex)
        useDark -> darkExtendedColors(accentPreset, customAccentHex)
        else -> lightExtendedColors(accentPreset, customAccentHex)
    }

    val extended = if (dynamicScheme != null) {
        val dynAccent = dynamicScheme.primaryContainer
        baseExtended.copy(
            accent = dynAccent,
            onAccent = WalletPalette.readableTextOn(dynAccent),
            secondaryAccent = dynamicScheme.tertiaryContainer,
            onSecondaryAccent = WalletPalette.readableTextOn(dynamicScheme.tertiaryContainer)
        )
    } else {
        baseExtended
    }

    val colorScheme = if (useDark) {
        darkColorScheme(
            primary = extended.accent,
            onPrimary = extended.onAccent,
            secondary = extended.secondaryAccent,
            onSecondary = extended.onSecondaryAccent,
            background = extended.bgPrimary,
            onBackground = extended.textPrimary,
            surface = extended.card,
            onSurface = extended.textPrimary,
            surfaceVariant = extended.elevated,
            onSurfaceVariant = extended.textSecondary,
            outline = extended.border,
            error = extended.expenseText,
            onError = Color(0xFF101010)
        )
    } else {
        lightColorScheme(
            primary = extended.accent,
            onPrimary = extended.onAccent,
            secondary = extended.secondaryAccent,
            onSecondary = extended.onSecondaryAccent,
            background = extended.bgPrimary,
            onBackground = extended.textPrimary,
            surface = extended.card,
            onSurface = extended.textPrimary,
            surfaceVariant = extended.bgSecondary,
            onSurfaceVariant = extended.textSecondary,
            outline = extended.border,
            error = extended.expenseText,
            onError = Color.White
        )
    }

    val spacing = if (densityMode == DensityMode.COMPACT) {
        WalletSpacing(
            xxs = 4.dp,
            xs = 6.dp,
            sm = 10.dp,
            md = 12.dp,
            lg = 18.dp,
            xl = 24.dp,
            cardPadding = 12.dp,
            cardRadius = 20.dp,
            buttonRadius = 12.dp
        )
    } else {
        WalletSpacing()
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    CompositionLocalProvider(
        LocalWalletColors provides extended,
        LocalWalletSpacing provides spacing,
        LocalWalletUiConfig provides WalletUiConfig(
            densityMode = densityMode,
            animationIntensity = animationIntensity,
            hapticsEnabled = hapticsEnabled,
            hideAmounts = hideAmounts
        )
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = WalletTypography,
            shapes = WalletShapes,
            content = content
        )
    }
}
