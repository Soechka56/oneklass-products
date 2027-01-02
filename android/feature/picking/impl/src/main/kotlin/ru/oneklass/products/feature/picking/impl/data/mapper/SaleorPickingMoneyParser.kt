package ru.oneklass.products.feature.picking.impl.data.mapper

import java.math.BigDecimal
import java.util.Currency
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.picking.api.domain.model.PickingUnavailableException
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingMoneyDto

internal object SaleorPickingMoneyParser {
    private const val CURRENCY_CODE_LENGTH: Int = 3

    fun parseOrNull(dto: SaleorPickingMoneyDto, allowNegative: Boolean = false): Money? {
        val rawCurrency = dto.currency?.trim()?.takeIf { it.isNotEmpty() }
        val rawAmount = parseDecimalAmount(dto.amount, allowNegative)
        return if (rawCurrency == null || rawAmount == null) {
            null
        } else {
            val currency = parseCurrency(rawCurrency)
            val fractionDigits = runCatching {
                Currency.getInstance(currency.code).defaultFractionDigits
            }.getOrNull()
            val scale = if (fractionDigits != null && fractionDigits in 0..Money.MAX_SCALE) {
                fractionDigits
            } else {
                Money.DEFAULT_SCALE
            }
            try {
                Money.fromDecimalString(rawAmount = rawAmount, currency = currency, scale = scale)
            } catch (error: ArithmeticException) {
                throw PickingUnavailableException("Saleor money amount overflows Money", cause = error)
            } catch (error: IllegalArgumentException) {
                throw PickingUnavailableException("Saleor money amount is invalid", cause = error)
            }
        }
    }

    private fun parseDecimalAmount(element: JsonElement?, allowNegative: Boolean): String? {
        if (element == null || element is JsonNull) return null
        val primitive = element as? JsonPrimitive
            ?: failUnavailable("Saleor money amount must be numeric")
        if (primitive.isString || primitive.booleanOrNull != null) {
            failUnavailable("Saleor money amount must be numeric literal")
        }
        val raw = primitive.content.trim()
        val decimal = try {
            BigDecimal(raw)
        } catch (error: NumberFormatException) {
            failUnavailable("Saleor money amount is not a finite decimal", cause = error)
        }
        if (!allowNegative && decimal < BigDecimal.ZERO) {
            failUnavailable("Saleor picking order amount must be non-negative")
        }
        return raw
    }

    private fun parseCurrency(rawCurrency: String): CurrencyCode {
        if (rawCurrency.length != CURRENCY_CODE_LENGTH || rawCurrency.any { it !in 'A'..'Z' }) {
            failUnavailable("Invalid ISO-4217 currency code in Saleor order")
        }
        return CurrencyCode(rawCurrency)
    }

    private fun failUnavailable(message: String, cause: Throwable? = null): Nothing =
        throw PickingUnavailableException(message = message, cause = cause)
}
