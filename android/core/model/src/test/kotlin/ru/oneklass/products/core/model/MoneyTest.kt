package ru.oneklass.products.core.model

import java.math.BigDecimal
import java.math.RoundingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyTest {
    @Test
    fun currencyCodeAcceptsValidIsoCodes() {
        val rub = CurrencyCode("RUB")
        val usd = CurrencyCode("USD")

        assertEquals("RUB", rub.code)
        assertEquals(CurrencyCode.RUB, rub)
        assertEquals("USD", usd.code)
    }

    @Test
    fun currencyCodeRejectsInvalidValues() {
        val invalidCodes = listOf(
            "",
            "   ",
            "rub",
            "Rub",
            "RU",
            "RUBX",
            "R1B",
            "123",
            "РУБ",
            "R B"
        )
        invalidCodes.forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                CurrencyCode(invalid)
            }
        }
    }

    @Test
    fun scaleAcceptsValidBoundsAndRejectsOutOfRange() {
        assertEquals(0, Money(minorUnits = 150L, currency = CurrencyCode.RUB, scale = 0).scale)
        assertEquals(Money.DEFAULT_SCALE, Money(minorUnits = 150L, currency = CurrencyCode.RUB).scale)
        assertEquals(Money.MAX_SCALE, Money(minorUnits = 150L, currency = CurrencyCode.RUB, scale = 6).scale)

        val invalidScales = listOf(-1, Money.MAX_SCALE + 1)
        invalidScales.forEach { invalidScale ->
            assertThrows(IllegalArgumentException::class.java) {
                Money(minorUnits = 100L, currency = CurrencyCode.RUB, scale = invalidScale)
            }
            assertThrows(IllegalArgumentException::class.java) {
                Money.zero(currency = CurrencyCode.RUB, scale = invalidScale)
            }
            assertThrows(IllegalArgumentException::class.java) {
                Money.ofMinor(minorUnits = 100L, currency = CurrencyCode.RUB, scale = invalidScale)
            }
            assertThrows(IllegalArgumentException::class.java) {
                Money.fromDecimal(
                    amount = BigDecimal("10.00"),
                    currency = CurrencyCode.RUB,
                    scale = invalidScale
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                Money.fromDecimalString(
                    rawAmount = "10.00",
                    currency = CurrencyCode.RUB,
                    scale = invalidScale
                )
            }
        }
    }

    @Test
    fun operationsRejectMismatchedScaleForSameCurrency() {
        val scaleTwo = Money.ofMinor(minorUnits = 100L, currency = CurrencyCode.RUB, scale = 2)
        val scaleThree = Money.ofMinor(minorUnits = 1000L, currency = CurrencyCode.RUB, scale = 3)

        assertThrows(IllegalArgumentException::class.java) { scaleTwo + scaleThree }
        assertThrows(IllegalArgumentException::class.java) { scaleTwo - scaleThree }
        assertThrows(IllegalArgumentException::class.java) { scaleTwo.compareTo(scaleThree) }
    }

    @Test
    fun operationsRejectMismatchedCurrencies() {
        val rub = Money.ofMinor(minorUnits = 500L, currency = CurrencyCode.RUB)
        val usd = Money.ofMinor(minorUnits = 500L, currency = CurrencyCode("USD"))

        assertThrows(IllegalArgumentException::class.java) { rub + usd }
        assertThrows(IllegalArgumentException::class.java) { rub - usd }
        assertThrows(IllegalArgumentException::class.java) { rub.compareTo(usd) }
    }

    @Test
    fun basicArithmeticAndComparisonWorkInMinorUnits() {
        val price = Money.ofMinor(minorUnits = 12_990L, currency = CurrencyCode.RUB)
        val discount = Money.ofMinor(minorUnits = 2_000L, currency = CurrencyCode.RUB)

        assertEquals(Money.ofMinor(14_990L, CurrencyCode.RUB), price + discount)
        assertEquals(Money.ofMinor(10_990L, CurrencyCode.RUB), price - discount)
        assertEquals(Money.ofMinor(38_970L, CurrencyCode.RUB), price * 3)
        assertEquals(Money.ofMinor(64_950L, CurrencyCode.RUB), price * 5L)
        assertEquals(Money.ofMinor(-12_990L, CurrencyCode.RUB), -price)
        assertEquals(Money.zero(CurrencyCode.RUB), -Money.zero(CurrencyCode.RUB))

        assertTrue(discount < price)
        assertTrue(price > discount)
        assertEquals(0, price.compareTo(Money.ofMinor(12_990L, CurrencyCode.RUB)))
        assertTrue(
            Money.ofMinor(Long.MIN_VALUE, CurrencyCode.RUB) <
                Money.ofMinor(Long.MAX_VALUE, CurrencyCode.RUB)
        )
    }

    @Test
    fun factoriesAndToBigDecimalPreserveScaleAndSign() {
        assertEquals(BigDecimal("0.00"), Money.zero(CurrencyCode.RUB).toBigDecimal())
        assertEquals(BigDecimal("0"), Money.zero(CurrencyCode.RUB, scale = 0).toBigDecimal())
        assertEquals(BigDecimal("123.45"), Money.ofMinor(12_345L, CurrencyCode.RUB).toBigDecimal())
        assertEquals(BigDecimal("-0.50"), Money.ofMinor(-50L, CurrencyCode.RUB).toBigDecimal())
        assertEquals(
            BigDecimal("1.234"),
            Money.ofMinor(1_234L, CurrencyCode.RUB, scale = 3).toBigDecimal()
        )
    }

    @Test
    fun fromDecimalAppliesRoundingModesAcrossScales() {
        assertEquals(101L, fromDecimalMinor("1.005", mode = RoundingMode.HALF_UP))
        assertEquals(100L, fromDecimalMinor("1.005", mode = RoundingMode.HALF_EVEN))
        assertEquals(102L, fromDecimalMinor("1.015", mode = RoundingMode.HALF_EVEN))
        assertEquals(100L, fromDecimalMinor("1.009", mode = RoundingMode.DOWN))
        assertEquals(101L, fromDecimalMinor("1.001", mode = RoundingMode.UP))

        assertEquals(-101L, fromDecimalMinor("-1.005", mode = RoundingMode.HALF_UP))
        assertEquals(-100L, fromDecimalMinor("-1.005", mode = RoundingMode.HALF_EVEN))
        assertEquals(-102L, fromDecimalMinor("-1.015", mode = RoundingMode.HALF_EVEN))
        assertEquals(-100L, fromDecimalMinor("-1.009", mode = RoundingMode.DOWN))
        assertEquals(-101L, fromDecimalMinor("-1.001", mode = RoundingMode.UP))

        assertEquals(11L, fromDecimalMinor("10.5", scale = 0, mode = RoundingMode.HALF_UP))
        assertEquals(10L, fromDecimalMinor("10.5", scale = 0, mode = RoundingMode.HALF_EVEN))
        assertEquals(-11L, fromDecimalMinor("-10.5", scale = 0, mode = RoundingMode.HALF_UP))
        assertEquals(-10L, fromDecimalMinor("-10.5", scale = 0, mode = RoundingMode.DOWN))

        assertEquals(1_235L, fromDecimalMinor("1.2345", scale = 3, mode = RoundingMode.HALF_UP))
        assertEquals(1_234L, fromDecimalMinor("1.2345", scale = 3, mode = RoundingMode.HALF_EVEN))
        assertEquals(-1_235L, fromDecimalMinor("-1.2345", scale = 3, mode = RoundingMode.UP))
        assertEquals(-1_234L, fromDecimalMinor("-1.2345", scale = 3, mode = RoundingMode.DOWN))
    }

    @Test
    fun fromDecimalStringParsesTrimmedAndAppliesRounding() {
        assertEquals(
            Money.ofMinor(12_345L, CurrencyCode.RUB),
            Money.fromDecimalString("  123.45  ", CurrencyCode.RUB)
        )
        assertEquals(
            Money.ofMinor(-101L, CurrencyCode.RUB),
            Money.fromDecimalString(" -1.005 ", CurrencyCode.RUB, roundingMode = RoundingMode.HALF_UP)
        )
        assertEquals(
            Money.ofMinor(-100L, CurrencyCode.RUB),
            Money.fromDecimalString("-1.005", CurrencyCode.RUB, roundingMode = RoundingMode.HALF_EVEN)
        )
        assertEquals(
            Money.ofMinor(10L, CurrencyCode.RUB, scale = 0),
            Money.fromDecimalString("10.9", CurrencyCode.RUB, scale = 0, roundingMode = RoundingMode.DOWN)
        )
        assertEquals(
            Money.ofMinor(1_235L, CurrencyCode.RUB, scale = 3),
            Money.fromDecimalString("1.2341", CurrencyCode.RUB, scale = 3, roundingMode = RoundingMode.UP)
        )

        listOf("", "   ", "abc", "12,34").forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                Money.fromDecimalString(invalid, CurrencyCode.RUB)
            }
        }
    }

    @Test
    fun multiplyByAppliesRoundingModesForPositiveAndNegativeAmounts() {
        val positive = Money.ofMinor(1_005L, CurrencyCode.RUB)
        val negative = Money.ofMinor(-1_005L, CurrencyCode.RUB)
        val tenth = BigDecimal("0.1")

        assertEquals(Money.ofMinor(101L, CurrencyCode.RUB), positive.multiplyBy(tenth))
        assertEquals(Money.ofMinor(100L, CurrencyCode.RUB), positive.multiplyBy(tenth, RoundingMode.HALF_EVEN))
        assertEquals(Money.ofMinor(100L, CurrencyCode.RUB), positive.multiplyBy(tenth, RoundingMode.DOWN))
        assertEquals(Money.ofMinor(101L, CurrencyCode.RUB), positive.multiplyBy(tenth, RoundingMode.UP))

        assertEquals(Money.ofMinor(-101L, CurrencyCode.RUB), negative.multiplyBy(tenth, RoundingMode.HALF_UP))
        assertEquals(Money.ofMinor(-100L, CurrencyCode.RUB), negative.multiplyBy(tenth, RoundingMode.HALF_EVEN))
        assertEquals(Money.ofMinor(-100L, CurrencyCode.RUB), negative.multiplyBy(tenth, RoundingMode.DOWN))
        assertEquals(Money.ofMinor(-101L, CurrencyCode.RUB), negative.multiplyBy(tenth, RoundingMode.UP))

        val scaleZero = Money.ofMinor(100L, CurrencyCode.RUB, scale = 0)
        assertEquals(
            Money.ofMinor(11L, CurrencyCode.RUB, scale = 0),
            scaleZero.multiplyBy(BigDecimal("0.105"), RoundingMode.HALF_UP)
        )
        assertEquals(
            Money.ofMinor(10L, CurrencyCode.RUB, scale = 0),
            scaleZero.multiplyBy(BigDecimal("0.105"), RoundingMode.HALF_EVEN)
        )

        val scaleThree = Money.ofMinor(1_001L, CurrencyCode.RUB, scale = 3)
        assertEquals(
            Money.ofMinor(501L, CurrencyCode.RUB, scale = 3),
            scaleThree.multiplyBy(BigDecimal("0.5"), RoundingMode.HALF_UP)
        )
        assertEquals(
            Money.ofMinor(500L, CurrencyCode.RUB, scale = 3),
            scaleThree.multiplyBy(BigDecimal("0.5"), RoundingMode.HALF_EVEN)
        )
    }

    @Test
    fun unnecessaryRoundingFailsWhenFractionRequiresRounding() {
        assertEquals(
            Money.ofMinor(12_300L, CurrencyCode.RUB),
            Money.fromDecimal(BigDecimal("123.000"), CurrencyCode.RUB, roundingMode = RoundingMode.UNNECESSARY)
        )
        assertEquals(
            Money.ofMinor(50L, CurrencyCode.RUB),
            Money.ofMinor(100L, CurrencyCode.RUB).multiplyBy(BigDecimal("0.50"), RoundingMode.UNNECESSARY)
        )

        assertThrows(ArithmeticException::class.java) {
            Money.fromDecimal(BigDecimal("1.005"), CurrencyCode.RUB, roundingMode = RoundingMode.UNNECESSARY)
        }
        assertThrows(ArithmeticException::class.java) {
            Money.fromDecimalString("-1.001", CurrencyCode.RUB, roundingMode = RoundingMode.UNNECESSARY)
        }
        assertThrows(ArithmeticException::class.java) {
            Money.ofMinor(101L, CurrencyCode.RUB).multiplyBy(BigDecimal("0.5"), RoundingMode.UNNECESSARY)
        }
    }

    @Test
    fun arithmeticAndConversionsFailOnLongOverflow() {
        val max = Money.ofMinor(Long.MAX_VALUE, CurrencyCode.RUB)
        val min = Money.ofMinor(Long.MIN_VALUE, CurrencyCode.RUB)
        val one = Money.ofMinor(1L, CurrencyCode.RUB)

        assertThrows(ArithmeticException::class.java) { max + one }
        assertThrows(ArithmeticException::class.java) { min - one }
        assertThrows(ArithmeticException::class.java) { max * 2 }
        assertThrows(ArithmeticException::class.java) { max * 2L }
        assertThrows(ArithmeticException::class.java) { min * -1 }
        assertThrows(ArithmeticException::class.java) { -min }

        val maxDecimal = BigDecimal.valueOf(Long.MAX_VALUE, Money.DEFAULT_SCALE)
        val minDecimal = BigDecimal.valueOf(Long.MIN_VALUE, Money.DEFAULT_SCALE)
        assertEquals(max, Money.fromDecimal(maxDecimal, CurrencyCode.RUB))
        assertEquals(min, Money.fromDecimal(minDecimal, CurrencyCode.RUB))

        assertThrows(ArithmeticException::class.java) {
            Money.fromDecimal(maxDecimal.add(BigDecimal("0.01")), CurrencyCode.RUB)
        }
        assertThrows(ArithmeticException::class.java) {
            Money.fromDecimal(minDecimal.subtract(BigDecimal("0.01")), CurrencyCode.RUB)
        }
        assertThrows(ArithmeticException::class.java) {
            Money.fromDecimalString("92233720368547758.08", CurrencyCode.RUB)
        }
        assertThrows(ArithmeticException::class.java) {
            max.multiplyBy(BigDecimal("1.01"))
        }
        assertThrows(ArithmeticException::class.java) {
            min.multiplyBy(BigDecimal("-1"))
        }
    }

    private fun fromDecimalMinor(amount: String, scale: Int = Money.DEFAULT_SCALE, mode: RoundingMode): Long =
        Money.fromDecimal(
            amount = BigDecimal(amount),
            currency = CurrencyCode.RUB,
            scale = scale,
            roundingMode = mode
        ).minorUnits
}
