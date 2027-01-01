package ru.oneklass.products.feature.catalog.impl.presentation.browse

import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.impl.domain.CatalogPriceSummary

private const val GROUP_SIZE = 3
private const val NON_BREAKING_SPACE = '\u00A0'
private const val MINUS_SIGN = "\u2212"

data class FormattedMoney(
    val currencyCode: String,
    val currencySymbol: String,
    val sign: String,
    val integerPart: String,
    val fractionPart: String?,
    val decimalText: String
) {
    val fullText: String
        get() = "$decimalText $currencySymbol"
}

sealed interface CatalogPriceDisplay {
    data class Exact(val amount: FormattedMoney) : CatalogPriceDisplay

    data class Range(val min: FormattedMoney, val max: FormattedMoney) : CatalogPriceDisplay

    data object Unavailable : CatalogPriceDisplay
}

internal fun formatMoney(money: Money): FormattedMoney {
    val plain = money.toBigDecimal().abs().toPlainString()
    val dotIndex = plain.indexOf('.')
    val rawInteger = if (dotIndex >= 0) plain.substring(0, dotIndex) else plain
    val rawFraction = if (dotIndex >= 0 && money.scale > 0) {
        plain.substring(dotIndex + 1).padEnd(money.scale, '0')
    } else if (money.scale > 0) {
        "0".repeat(money.scale)
    } else {
        null
    }
    val groupedInteger = groupThousands(rawInteger)
    val sign = if (money.minorUnits < 0L) MINUS_SIGN else ""
    val decimalText = if (rawFraction != null) {
        "$sign$groupedInteger,$rawFraction"
    } else {
        "$sign$groupedInteger"
    }
    return FormattedMoney(
        currencyCode = money.currency.code,
        currencySymbol = currencyDisplaySymbol(money.currency),
        sign = sign,
        integerPart = groupedInteger,
        fractionPart = rawFraction,
        decimalText = decimalText
    )
}

internal fun formatPriceSummary(summary: CatalogPriceSummary): CatalogPriceDisplay = when (summary) {
    CatalogPriceSummary.Unavailable -> CatalogPriceDisplay.Unavailable
    is CatalogPriceSummary.Exact -> CatalogPriceDisplay.Exact(formatMoney(summary.price))
    is CatalogPriceSummary.Range -> {
        val isEqual = summary.minPrice.minorUnits == summary.maxPrice.minorUnits &&
            summary.minPrice.scale == summary.maxPrice.scale
        if (isEqual) {
            CatalogPriceDisplay.Exact(formatMoney(summary.minPrice))
        } else {
            CatalogPriceDisplay.Range(
                min = formatMoney(summary.minPrice),
                max = formatMoney(summary.maxPrice)
            )
        }
    }
}

private fun currencyDisplaySymbol(currency: CurrencyCode): String = when (currency.code) {
    "RUB" -> "₽"
    "EUR" -> "€"
    // Для остальных валют сохраняем точный ISO-код, чтобы USD, PLN и другие суммы никогда не смешивались.
    else -> currency.code
}

private fun groupThousands(digits: String): String {
    if (digits.length <= GROUP_SIZE) return digits
    val result = StringBuilder(digits.length + digits.length / GROUP_SIZE)
    for (index in digits.indices) {
        if (index > 0 && (digits.length - index) % GROUP_SIZE == 0) {
            result.append(NON_BREAKING_SPACE)
        }
        result.append(digits[index])
    }
    return result.toString()
}
