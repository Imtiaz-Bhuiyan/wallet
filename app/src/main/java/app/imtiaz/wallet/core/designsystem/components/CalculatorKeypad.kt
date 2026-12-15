package app.imtiaz.wallet.core.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.MoneyMath
import java.math.RoundingMode

/**
 * Custom numeric calculator keypad with +, -, ×, ÷, decimal, backspace, clear, and live preview.
 */
@Composable
fun WalletCalculatorKeypad(
    expression: String,
    currencySymbol: String,
    decimalChar: Char = '.',
    onExpressionChange: (String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val haptics = LocalHapticFeedback.current
    val hapticsEnabled = WalletTheme.uiConfig.hapticsEnabled

    val evaluated = MoneyMath.evaluateExpression(expression)
    val hasOperator = expression.any { it in charArrayOf('+', '-', '×', '÷', '*', '/') }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (hasOperator && evaluated != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bgSecondary)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = expression,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
                Text(
                    text = "= $currencySymbol${evaluated.setScale(2, RoundingMode.HALF_UP).toPlainString()}",
                    style = WalletTextStyles.amountCompact,
                    color = if (colors.isDark) colors.accent else colors.textPrimary
                )
            }
        }

        val rows = listOf(
            listOf("7", "8", "9", "÷"),
            listOf("4", "5", "6", "×"),
            listOf("1", "2", "3", "-"),
            listOf(decimalChar.toString(), "0", "⌫", "+"),
            listOf("C", "=", "DONE")
        )

        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.forEach { key ->
                    val isOp = key in listOf("÷", "×", "-", "+", "=")
                    val isDone = key == "DONE"
                    val isClear = key == "C"
                    val bg = when {
                        isDone -> colors.accent
                        isOp -> colors.elevated
                        isClear -> colors.expenseSurface
                        else -> colors.bgSecondary
                    }
                    val fg = when {
                        isDone -> colors.onAccent
                        isClear -> colors.expenseText
                        isOp -> if (colors.isDark) colors.accent else colors.textPrimary
                        else -> colors.textPrimary
                    }

                    Box(
                        modifier = Modifier
                            .weight(if (isDone) 2f else 1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(bg)
                            .clickable {
                                if (hapticsEnabled) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                when (key) {
                                    "C" -> onExpressionChange("")
                                    "⌫" -> if (expression.isNotEmpty()) onExpressionChange(expression.dropLast(1))
                                    "=" -> {
                                        evaluated?.let {
                                            onExpressionChange(
                                                it.setScale(2, RoundingMode.HALF_UP)
                                                    .stripTrailingZeros()
                                                    .toPlainString()
                                            )
                                        }
                                    }
                                    "DONE" -> {
                                        if (hasOperator && evaluated != null) {
                                            onExpressionChange(
                                                evaluated.setScale(2, RoundingMode.HALF_UP)
                                                    .stripTrailingZeros()
                                                    .toPlainString()
                                            )
                                        }
                                        onDone()
                                    }
                                    else -> {
                                        val next = expression + key
                                        if (next.length <= 24) onExpressionChange(next)
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = key,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = if (isDone || isOp) FontWeight.Bold else FontWeight.SemiBold
                            ),
                            color = fg
                        )
                    }
                }
            }
        }
    }
}
