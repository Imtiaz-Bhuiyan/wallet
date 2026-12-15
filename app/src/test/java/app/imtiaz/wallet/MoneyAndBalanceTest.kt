package app.imtiaz.wallet

import app.imtiaz.wallet.core.database.dao.AccountBalanceDelta
import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.designsystem.theme.WalletPalette
import app.imtiaz.wallet.core.designsystem.theme.darkExtendedColors
import app.imtiaz.wallet.core.designsystem.theme.lightExtendedColors
import app.imtiaz.wallet.core.model.*
import app.imtiaz.wallet.domain.BalanceAndBudgetEngine
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.math.BigDecimal

class MoneyAndBalanceTest {

    @Test
    fun parseToMinorUnits_handlesEuropeanAndInternationalFormats() {
        assertThat(MoneyMath.parseToMinorUnits("12.50", "EUR")).isEqualTo(1250L)
        assertThat(MoneyMath.parseToMinorUnits("8,45", "EUR")).isEqualTo(845L)
        assertThat(MoneyMath.parseToMinorUnits("1.234,56", "EUR")).isEqualTo(123456L)
        assertThat(MoneyMath.parseToMinorUnits("1,234.56", "USD")).isEqualTo(123456L)
        assertThat(MoneyMath.parseToMinorUnits("173", "EUR")).isEqualTo(17300L)
        assertThat(MoneyMath.parseToMinorUnits("-4.90", "EUR")).isEqualTo(-490L)
        assertThat(MoneyMath.parseToMinorUnits("€ 250,00", "EUR")).isEqualTo(25000L)
        assertThat(MoneyMath.parseToMinorUnits("1500", "JPY")).isEqualTo(1500L)
    }

    @Test
    fun calculatorExpression_evaluatesPreciselyWithoutFloatingDrift() {
        val sum = MoneyMath.evaluateExpression("0.1+0.2")
        assertThat(sum?.compareTo(BigDecimal("0.3"))).isEqualTo(0)

        val complex = MoneyMath.evaluateExpression("12.50*3-4.50/2")
        assertThat(complex?.setScale(2)).isEqualTo(BigDecimal("35.25"))

        val unicodeOps = MoneyMath.evaluateExpression("18,50×2÷4")
        assertThat(unicodeOps?.setScale(2)).isEqualTo(BigDecimal("9.25"))

        assertThat(MoneyMath.evaluateExpression("10/0")).isNull()
    }

    @Test
    fun format_respectsSymbolPositionDecimalSeparatorAndPrivacy() {
        val beforeDot = MoneyMath.format(
            123456L,
            "EUR",
            MoneyFormatConfig(CurrencySymbolPosition.BEFORE, DecimalSeparatorChoice.DOT, false)
        )
        assertThat(beforeDot).isEqualTo("€1,234.56")

        val afterComma = MoneyMath.format(
            -845L,
            "EUR",
            MoneyFormatConfig(CurrencySymbolPosition.AFTER, DecimalSeparatorChoice.COMMA, false)
        )
        assertThat(afterComma).isEqualTo("-8,45 €")

        val hidden = MoneyMath.format(99999L, "EUR", MoneyFormatConfig(hideAmounts = true))
        assertThat(hidden).isEqualTo("€••••")
    }

    @Test
    fun accountBalance_includesOpeningBalancePlusAllDeltasAndTransfers() {
        val bank = AccountEntity(id = 1L, name = "LHV", currencyCode = "EUR", openingBalanceMinor = 1000_00L)
        val cash = AccountEntity(id = 2L, name = "Cash", currencyCode = "EUR", openingBalanceMinor = 50_00L)

        // Bank: +500 salary, -120 rent, -50 transfer out (-1 fee) = +329 delta -> 1329.00
        // Cash: +50 transfer in, -10 coffee = +40 delta -> 90.00
        val computed = BalanceAndBudgetEngine.computeAccountBalances(
            accounts = listOf(bank, cash),
            directDeltas = listOf(
                AccountBalanceDelta(1L, 329_00L),
                AccountBalanceDelta(2L, -10_00L)
            ),
            incomingTransferDeltas = listOf(
                AccountBalanceDelta(2L, 50_00L)
            )
        )

        assertThat(computed.first { it.account.id == 1L }.currentBalanceMinor).isEqualTo(1329_00L)
        assertThat(computed.first { it.account.id == 2L }.currentBalanceMinor).isEqualTo(90_00L)
        assertThat(BalanceAndBudgetEngine.totalBalanceForCurrency(computed, "EUR")).isEqualTo(1419_00L)
    }

    @Test
    fun crossCurrencyConversion_usesExactBigDecimalRounding() {
        val usd = MoneyMath.convertMinor(100_00L, "EUR", "USD", BigDecimal("1.0845"))
        assertThat(usd).isEqualTo(108_45L)
    }

    @Test
    fun themeContrast_meetsWcagAAAcrossDarkAndLightModes() {
        val dark = darkExtendedColors(AccentPreset.LIME)
        val light = lightExtendedColors(AccentPreset.LIME)

        assertThat(WalletPalette.contrastRatio(dark.textPrimary, dark.bgPrimary)).isAtLeast(4.5)
        assertThat(WalletPalette.contrastRatio(dark.textSecondary, dark.card)).isAtLeast(4.5)
        assertThat(WalletPalette.contrastRatio(dark.onAccent, dark.accent)).isAtLeast(4.5)

        assertThat(WalletPalette.contrastRatio(light.textPrimary, light.bgPrimary)).isAtLeast(4.5)
        assertThat(WalletPalette.contrastRatio(light.textSecondary, light.card)).isAtLeast(4.5)
        assertThat(WalletPalette.contrastRatio(light.onAccent, light.accent)).isAtLeast(4.5)
        assertThat(WalletPalette.contrastRatio(light.incomeText, light.incomeSurface)).isAtLeast(4.5)
        assertThat(WalletPalette.contrastRatio(light.expenseText, light.expenseSurface)).isAtLeast(4.5)
    }
}
