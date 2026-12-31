package ru.oneklass.products.core.model

import java.math.BigDecimal
import java.math.RoundingMode

/** Код валюты ISO 4217 из трёх заглавных ASCII-букв (например, RUB). */
@JvmInline
value class CurrencyCode(val code: String) {
    init {
        require(code.length == CODE_LENGTH && code.all { it in 'A'..'Z' }) {
            "Currency code must consist of $CODE_LENGTH uppercase ASCII letters, got '$code'."
        }
    }

    companion object {
        private const val CODE_LENGTH = 3

        val RUB: CurrencyCode = CurrencyCode("RUB")
    }
}

/**
 * Денежная сумма в минимальных единицах валюты с фиксированной точностью [scale].
 * Все расчёты выполняются в точной арифметике с проверкой валюты, точности и переполнения.
 */
data class Money(val minorUnits: Long, val currency: CurrencyCode, val scale: Int = DEFAULT_SCALE) :
    Comparable<Money> {
    init {
        requireValidScale(scale)
    }

    operator fun plus(other: Money): Money {
        requireSameUnit(other)
        return copy(minorUnits = Math.addExact(minorUnits, other.minorUnits))
    }

    operator fun minus(other: Money): Money {
        requireSameUnit(other)
        return copy(minorUnits = Math.subtractExact(minorUnits, other.minorUnits))
    }

    operator fun times(quantity: Int): Money = times(quantity.toLong())

    operator fun times(quantity: Long): Money = copy(minorUnits = Math.multiplyExact(minorUnits, quantity))

    operator fun unaryMinus(): Money = copy(minorUnits = Math.negateExact(minorUnits))

    override fun compareTo(other: Money): Int {
        requireSameUnit(other)
        return minorUnits.compareTo(other.minorUnits)
    }

    fun toBigDecimal(): BigDecimal = BigDecimal.valueOf(minorUnits, scale)

    fun multiplyBy(factor: BigDecimal, roundingMode: RoundingMode = RoundingMode.HALF_UP): Money {
        val scaledMinor = BigDecimal.valueOf(minorUnits)
            .multiply(factor)
            .setScale(0, roundingMode)
            .longValueExact()
        return copy(minorUnits = scaledMinor)
    }

    private fun requireSameUnit(other: Money) {
        require(currency == other.currency) {
            "Currency mismatch: ${currency.code} vs ${other.currency.code}."
        }
        require(scale == other.scale) {
            "Scale mismatch for ${currency.code}: $scale vs ${other.scale}."
        }
    }

    companion object {
        const val DEFAULT_SCALE: Int = 2
        const val MAX_SCALE: Int = 6

        fun zero(currency: CurrencyCode, scale: Int = DEFAULT_SCALE): Money =
            Money(minorUnits = 0L, currency = currency, scale = scale)

        fun ofMinor(minorUnits: Long, currency: CurrencyCode, scale: Int = DEFAULT_SCALE): Money =
            Money(minorUnits = minorUnits, currency = currency, scale = scale)

        fun fromDecimal(
            amount: BigDecimal,
            currency: CurrencyCode,
            scale: Int = DEFAULT_SCALE,
            roundingMode: RoundingMode = RoundingMode.HALF_UP
        ): Money {
            requireValidScale(scale)
            val minor = amount
                .setScale(scale, roundingMode)
                .movePointRight(scale)
                .longValueExact()
            return Money(minorUnits = minor, currency = currency, scale = scale)
        }

        fun fromDecimalString(
            rawAmount: String,
            currency: CurrencyCode,
            scale: Int = DEFAULT_SCALE,
            roundingMode: RoundingMode = RoundingMode.HALF_UP
        ): Money {
            requireValidScale(scale)
            return fromDecimal(
                amount = BigDecimal(rawAmount.trim()),
                currency = currency,
                scale = scale,
                roundingMode = roundingMode
            )
        }

        private fun requireValidScale(scale: Int) {
            require(scale in 0..MAX_SCALE) {
                "Scale must be in 0..$MAX_SCALE, got $scale."
            }
        }
    }
}
