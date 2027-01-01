package ru.oneklass.products.feature.catalog.impl.presentation.product

import java.math.BigDecimal
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money

private const val GROUP_SIZE = 3
private const val NON_BREAKING_SPACE = '\u00A0'
private const val MINUS_SIGN = '\u2212'

internal data class FormattedMoneyParts(
    val sign: String,
    val integerPart: String,
    val fractionPart: String,
    val currencyLabel: String,
    val supportsSuperscript: Boolean
) {
    fun toPlainString(): String {
        val fraction = if (fractionPart.isNotEmpty()) ",$fractionPart" else ""
        return "$sign$integerPart$fraction$NON_BREAKING_SPACE$currencyLabel"
    }
}

internal object ProductMoneyFormatter {
    fun formatParts(money: Money): FormattedMoneyParts {
        val value: BigDecimal = money.toBigDecimal()
        val isNegative = value.signum() < 0
        val absolute = value.abs().setScale(money.scale)
        val plain = absolute.toPlainString()
        val parts = plain.split('.')
        val integerPart = groupDigits(parts[0])
        val fractionPart = parts.getOrElse(1) { "" }
        val currencyLabel = currencyLabelFor(money.currency)
        return FormattedMoneyParts(
            sign = if (isNegative) MINUS_SIGN.toString() else "",
            integerPart = integerPart,
            fractionPart = fractionPart,
            currencyLabel = currencyLabel,
            supportsSuperscript = money.scale == Money.DEFAULT_SCALE && fractionPart.isNotEmpty()
        )
    }

    fun formatPlain(money: Money): String = formatParts(money).toPlainString()

    // Сохраняем точный код валюты (USD, PLN и т. д.), не подменяя его символом рубля.
    private fun currencyLabelFor(currency: CurrencyCode): String = when (currency) {
        CurrencyCode.RUB -> "₽"
        else -> currency.code
    }

    private fun groupDigits(rawDigits: String): String {
        if (rawDigits.length <= GROUP_SIZE) return rawDigits
        val result = StringBuilder(rawDigits.length + rawDigits.length / GROUP_SIZE)
        for (index in rawDigits.indices) {
            if (index > 0 && (rawDigits.length - index) % GROUP_SIZE == 0) {
                result.append(NON_BREAKING_SPACE)
            }
            result.append(rawDigits[index])
        }
        return result.toString()
    }
}
