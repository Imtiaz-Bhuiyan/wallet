package app.imtiaz.wallet.core.designsystem.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.designsystem.theme.WalletPalette
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.AnimationIntensity

/**
 * Tactile Bento card with 22dp rounded geometry, minimal border, and optional press bounce.
 */
@Composable
fun BentoCard(
    modifier: Modifier = Modifier,
    containerColor: Color = WalletTheme.colors.card,
    borderColor: Color? = WalletTheme.colors.border.copy(alpha = 0.55f),
    cornerRadius: Dp = WalletTheme.spacing.cardRadius,
    contentPadding: PaddingValues = PaddingValues(WalletTheme.spacing.cardPadding),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val uiConfig = WalletTheme.uiConfig
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && onClick != null && uiConfig.animationIntensity != AnimationIntensity.OFF) 0.98f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "cardScale"
    )

    Surface(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = {
                            if (uiConfig.hapticsEnabled) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onClick()
                        }
                    )
                } else Modifier
            ),
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        border = borderColor?.let { BorderStroke(1.dp, it) }
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

/**
 * Monochrome dark/light icon inside a colourful rounded-square 38dp container.
 */
@Composable
fun CategoryIconBadge(
    iconKey: String,
    colorHex: Long,
    modifier: Modifier = Modifier,
    containerSize: Dp = 38.dp,
    iconSize: Dp = 20.dp
) {
    val bg = Color(colorHex)
    val fg = WalletPalette.readableTextOn(bg)
    Box(
        modifier = modifier
            .size(containerSize)
            .clip(RoundedCornerShape(13.dp))
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = WalletIcons.byKey(iconKey),
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Nothing OS-inspired dot-matrix micro label pill.
 */
@Composable
fun DotMatrixBadge(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = WalletTheme.colors.elevated,
    contentColor: Color = WalletTheme.colors.textSecondary
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(containerColor)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text.uppercase(),
            style = WalletTextStyles.dotBadge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Subtle retro-futuristic dot-matrix texture strip for hero cards & empty states.
 */
@Composable
fun DotMatrixStrip(
    modifier: Modifier = Modifier,
    dotColor: Color = WalletPalette.DarkOnBright.copy(alpha = 0.14f),
    rows: Int = 3,
    spacingDp: Dp = 8.dp
) {
    Canvas(modifier = modifier) {
        val spacing = spacingDp.toPx()
        val radius = 1.4.dp.toPx()
        val cols = (size.width / spacing).toInt().coerceAtLeast(1)
        for (r in 0 until rows) {
            val y = radius + r * spacing
            if (y > size.height) break
            for (c in 0 until cols) {
                val x = radius + c * spacing
                if (x <= size.width) {
                    drawCircle(color = dotColor, radius = radius, center = Offset(x, y))
                }
            }
        }
    }
}

/**
 * Smooth animated tabular financial figure transition (250-350ms, respects reduced motion).
 */
@Composable
fun AnimatedMoneyText(
    text: String,
    style: TextStyle = WalletTextStyles.mainBalance,
    color: Color = WalletTheme.colors.textPrimary,
    modifier: Modifier = Modifier,
    maxLines: Int = 1
) {
    val intensity = WalletTheme.uiConfig.animationIntensity
    if (intensity == AnimationIntensity.OFF) {
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
        )
    } else {
        val dur = (280 * intensity.scale).toInt().coerceAtLeast(80)
        AnimatedContent(
            targetState = text,
            transitionSpec = {
                (fadeIn(tween(dur)) + slideInVertically(tween(dur)) { it / 4 }) togetherWith
                    (fadeOut(tween(dur / 2)) + slideOutVertically(tween(dur / 2)) { -it / 4 })
            },
            label = "moneyTransition",
            modifier = modifier
        ) { value ->
            Text(
                text = value,
                style = style,
                color = color,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Expressive primary/secondary pill button with tactile spring feedback (80-150ms).
 */
@Composable
fun WalletActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    containerColor: Color = WalletTheme.colors.accent,
    contentColor: Color = WalletTheme.colors.onAccent,
    enabled: Boolean = true
) {
    val uiConfig = WalletTheme.uiConfig
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && uiConfig.animationIntensity != AnimationIntensity.OFF) 0.96f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "btnScale"
    )

    Surface(
        modifier = modifier
            .height(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.45f
            }
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null
            ) {
                if (uiConfig.hapticsEnabled) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                onClick()
            },
        shape = RoundedCornerShape(WalletTheme.spacing.buttonRadius),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Custom segmented pill switcher (e.g. Expense / Income / Transfer or time ranges).
 */
@Composable
fun <T> WalletSegmentedControl(
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    activeContainerColor: ((T) -> Color)? = null,
    activeContentColor: ((T) -> Color)? = null
) {
    val colors = WalletTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.bgSecondary)
            .border(1.dp, colors.border.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            val activeBg = activeContainerColor?.invoke(option) ?: colors.accent
            val activeFg = activeContentColor?.invoke(option) ?: colors.onAccent
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isSelected) activeBg else Color.Transparent)
                    .clickable { onSelect(option) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = labelOf(option),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) activeFg else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Section header with optional dot-matrix tag and trailing action.
 */
@Composable
fun WalletSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    badge: String? = null,
    actionText: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    val colors = WalletTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (badge != null) {
                DotMatrixBadge(text = badge)
            }
        }
        if (actionText != null && onActionClick != null) {
            Text(
                text = actionText,
                style = MaterialTheme.typography.labelLarge,
                color = if (colors.isDark) colors.accent else colors.textPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onActionClick)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

/**
 * Playful geometric retro-futuristic empty state card.
 */
@Composable
fun WalletEmptyState(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    showMascot: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val colors = WalletTheme.colors
    BentoCard(
        modifier = modifier.fillMaxWidth(),
        containerColor = colors.card
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (showMascot) {
                PixelWalletMascot(modifier = Modifier.size(64.dp))
            } else {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(colors.accent.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (colors.isDark) colors.accent else colors.textPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                WalletActionButton(text = actionLabel, onClick = onAction)
            }
        }
    }
}

/**
 * Lightweight, opt-in pixel-art folded wallet mascot for empty states & savings milestones.
 * Respects AnimationIntensity.OFF / REDUCED without continuous background loops.
 */
@Composable
fun PixelWalletMascot(
    modifier: Modifier = Modifier,
    celebrating: Boolean = false
) {
    val colors = WalletTheme.colors
    val bodyColor = colors.accent
    val inkColor = colors.onAccent
    val coinColor = colors.bentoYellow

    Canvas(modifier = modifier) {
        val grid = 12
        val cell = minOf(size.width, size.height) / grid
        fun px(x: Int, y: Int, w: Int = 1, h: Int = 1, color: Color) {
            drawRect(
                color = color,
                topLeft = Offset(x * cell, y * cell),
                size = Size(w * cell, h * cell)
            )
        }
        // Optional celebratory coin above wallet
        if (celebrating) {
            px(5, 0, 2, 2, coinColor)
        }
        // Back fold
        px(2, 2, 7, 2, inkColor)
        px(3, 3, 5, 1, bodyColor)
        // Main wallet body
        px(1, 4, 10, 7, bodyColor)
        // Pixel outline accents
        px(1, 4, 10, 1, inkColor)
        px(1, 10, 10, 1, inkColor)
        px(1, 4, 1, 7, inkColor)
        px(10, 4, 1, 7, inkColor)
        // Clasp tab
        px(8, 6, 3, 3, inkColor)
        px(9, 7, 1, 1, bodyColor)
        // Friendly pixel eyes
        px(3, 6, 1, 2, inkColor)
        px(6, 6, 1, 2, inkColor)
        // Small pixel smile
        px(4, 8, 2, 1, inkColor)
    }
}
