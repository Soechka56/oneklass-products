package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.model.Money

internal fun formatOrderMoney(money: Money, signed: Boolean = false): String {
    val formatted = MoneyFormatter.formatPlain(money)
    return if (signed && money.minorUnits > 0L) "+$formatted" else formatted
}

internal fun computeMoneyDelta(original: Money, updated: Money): Money? =
    if (original.currency == updated.currency && original.scale == updated.scale) {
        updated - original
    } else {
        null
    }

internal fun String?.trimmedOrNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
