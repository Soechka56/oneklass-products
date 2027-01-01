package ru.oneklass.products.core.designsystem.format

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import java.math.BigDecimal
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money

private const val GROUP_SIZE = 3
private const val NON_BREAKING_SPACE = '\u00A0'
private const val MINUS_SIGN = '\u2212'
private const val SUPERSCRIPT_FONT_RATIO = 0.65f
private const val FRACTION_BASELINE_SHIFT = 0.28f

/** Структурированные части денежной суммы для обычного и надстрочного отображения. */
data class FormattedMoneyParts(
    val currencyCode: String,
    val currencyLabel: String,
    val sign: String,
    val integerPart: String,
    val fractionPart: String,
    val supportsSuperscript: Boolean
) {
    /** Числовая часть без обозначения валюты, например `1\u00A0234,50`. */
    val decimalText: String
        get() = if (fractionPart.isNotEmpty()) "$sign$integerPart,$fractionPart" else "$sign$integerPart"

    /** Полная строка с неразрывным пробелом перед валютой, например `1\u00A0234,50\u00A0₽`. */
    fun toPlainString(): String = "$decimalText$NON_BREAKING_SPACE$currencyLabel"
}

/**
 * Единый форматтер [Money] на основе [BigDecimal] без преобразования в `Double`/`Float`.
 * Для `RUB` выводит `₽`, для остальных валют (`EUR`, `USD`, `PLN` и др.) — точный код ISO 4217.
 */
object MoneyFormatter {
    fun formatParts(money: Money): FormattedMoneyParts {
        val value: BigDecimal = money.toBigDecimal()
        val isNegative = value.signum() < 0
        val absolute = value.abs().setScale(money.scale)
        val plain = absolute.toPlainString()
        val dotIndex = plain.indexOf('.')
        val rawInteger = if (dotIndex >= 0) plain.substring(0, dotIndex) else plain
        val fractionPart = if (dotIndex >= 0) plain.substring(dotIndex + 1) else ""
        return FormattedMoneyParts(
            currencyCode = money.currency.code,
            currencyLabel = currencyLabelFor(money.currency),
            sign = if (isNegative) MINUS_SIGN.toString() else "",
            integerPart = groupThousands(rawInteger),
            fractionPart = fractionPart,
            supportsSuperscript = money.scale == Money.DEFAULT_SCALE && fractionPart.isNotEmpty()
        )
    }

    fun formatPlain(money: Money): String = formatParts(money).toPlainString()

    /** Форматирует диапазон сумм в одной валюте или в разных валютах с сохранением точных обозначений. */
    fun formatRange(min: Money, max: Money): String {
        val minParts = formatParts(min)
        val maxParts = formatParts(max)
        return if (minParts.currencyCode == maxParts.currencyCode) {
            "${minParts.decimalText} – ${maxParts.toPlainString()}"
        } else {
            "${minParts.toPlainString()} – ${maxParts.toPlainString()}"
        }
    }

    private fun currencyLabelFor(currency: CurrencyCode): String = when (currency) {
        CurrencyCode.RUB -> "₽"
        else -> currency.code
    }

    private fun groupThousands(rawDigits: String): String {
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

/**
 * Форматирует сумму с надстрочными копейками (`25,³⁹\u00A0₽`) только для точности `scale == 2`.
 * Запятая остаётся на базовой линии, а перед валютой используется неразрывный пробел.
 */
fun formatAnnotatedMoney(
    money: Money,
    mainSize: TextUnit,
    fractionSize: TextUnit,
    currencySize: TextUnit,
    fontWeight: FontWeight = FontWeight.Bold
): AnnotatedString {
    val parts = MoneyFormatter.formatParts(money)
    if (!parts.supportsSuperscript) {
        return buildAnnotatedString {
            withStyle(SpanStyle(fontSize = mainSize, fontWeight = fontWeight)) {
                append(parts.decimalText)
            }
            withStyle(SpanStyle(fontSize = currencySize, fontWeight = fontWeight)) {
                append(NON_BREAKING_SPACE)
                append(parts.currencyLabel)
            }
        }
    }
    return buildAnnotatedString {
        withStyle(SpanStyle(fontSize = mainSize, fontWeight = fontWeight)) {
            append(parts.sign)
            append(parts.integerPart)
            append(',')
        }
        withStyle(
            SpanStyle(
                fontSize = fractionSize,
                fontWeight = fontWeight,
                baselineShift = BaselineShift(FRACTION_BASELINE_SHIFT)
            )
        ) {
            append(parts.fractionPart)
        }
        withStyle(SpanStyle(fontSize = currencySize, fontWeight = fontWeight)) {
            append(NON_BREAKING_SPACE)
            append(parts.currencyLabel)
        }
    }
}

/** Форматирует сумму с надстрочными копейками, вычисляя размер дробной части от [baseStyle]. */
fun formatAnnotatedMoney(money: Money, baseStyle: TextStyle): AnnotatedString {
    val parts = MoneyFormatter.formatParts(money)
    if (!parts.supportsSuperscript) {
        return AnnotatedString(parts.toPlainString())
    }
    val weight = baseStyle.fontWeight ?: FontWeight.Bold
    return formatAnnotatedMoney(
        money = money,
        mainSize = baseStyle.fontSize,
        fractionSize = baseStyle.fontSize * SUPERSCRIPT_FONT_RATIO,
        currencySize = baseStyle.fontSize,
        fontWeight = weight
    )
}
