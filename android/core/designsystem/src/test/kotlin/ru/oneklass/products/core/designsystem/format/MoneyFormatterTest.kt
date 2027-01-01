package ru.oneklass.products.core.designsystem.format

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money

class MoneyFormatterTest {
    private val eur = CurrencyCode("EUR")
    private val usd = CurrencyCode("USD")
    private val pln = CurrencyCode("PLN")
    private val xxx = CurrencyCode("XXX")

    @Test
    fun `when formatting rub and foreign currencies then rub uses symbol and others keep iso code with nbsp`() {
        val cases = listOf(
            Money.ofMinor(0L, CurrencyCode.RUB) to "0,00\u00A0₽",
            Money.ofMinor(1L, CurrencyCode.RUB) to "0,01\u00A0₽",
            Money.ofMinor(123450L, CurrencyCode.RUB) to "1\u00A0234,50\u00A0₽",
            Money.ofMinor(505L, eur) to "5,05\u00A0EUR",
            Money.ofMinor(199L, usd) to "1,99\u00A0USD",
            Money.ofMinor(599L, pln) to "5,99\u00A0PLN",
            Money.ofMinor(4200L, xxx) to "42,00\u00A0XXX",
            Money.ofMinor(500L, CurrencyCode("JPY"), scale = 0) to "500\u00A0JPY",
            Money.ofMinor(1234L, eur, scale = 3) to "1,234\u00A0EUR",
            Money.ofMinor(12345L, usd, scale = 4) to "1,2345\u00A0USD",
            Money.ofMinor(-150L, pln) to "\u22121,50\u00A0PLN",
            Money.ofMinor(99999999999L, CurrencyCode.RUB) to "999\u00A0999\u00A0999,99\u00A0₽"
        )

        cases.forEach { (money, expected) ->
            assertEquals(expected, MoneyFormatter.formatPlain(money))
            assertFalse(MoneyFormatter.formatPlain(money).contains("€"))
        }
    }

    @Test
    fun `when formatting long min value then negation and grouping do not overflow`() {
        val formatted = MoneyFormatter.formatPlain(Money.ofMinor(Long.MIN_VALUE, usd))
        assertTrue(formatted.startsWith("\u2212"))
        assertTrue(formatted.endsWith("\u00A0USD"))
    }

    @Test
    fun `when formatting parts then superscript is enabled strictly for scale two`() {
        val scaleTwo = MoneyFormatter.formatParts(Money.ofMinor(2539L, CurrencyCode.RUB))
        assertTrue(scaleTwo.supportsSuperscript)
        assertEquals("25", scaleTwo.integerPart)
        assertEquals("39", scaleTwo.fractionPart)
        assertEquals("₽", scaleTwo.currencyLabel)

        val scaleZero = MoneyFormatter.formatParts(Money.ofMinor(100L, CurrencyCode.RUB, scale = 0))
        assertFalse(scaleZero.supportsSuperscript)
        assertEquals("", scaleZero.fractionPart)

        val scaleOne = MoneyFormatter.formatParts(Money.ofMinor(15L, eur, scale = 1))
        assertFalse(scaleOne.supportsSuperscript)
        assertEquals("5", scaleOne.fractionPart)

        val scaleThree = MoneyFormatter.formatParts(Money.ofMinor(1234L, eur, scale = 3))
        assertFalse(scaleThree.supportsSuperscript)
        assertEquals("234", scaleThree.fractionPart)
    }

    @Test
    fun `when formatting annotated money then superscript span covers only two-digit fraction with nbsp currency`() {
        val style = TextStyle(fontSize = 16.sp)
        val scaleTwo = formatAnnotatedMoney(Money.ofMinor(2539L, CurrencyCode.RUB), style)
        assertEquals("25,39\u00A0₽", scaleTwo.text)
        val shiftedSpans = scaleTwo.spanStyles.filter { it.item.baselineShift != null }
        assertEquals(1, shiftedSpans.size)
        assertEquals("39", scaleTwo.text.substring(shiftedSpans.single().start, shiftedSpans.single().end))

        val scaleThree = formatAnnotatedMoney(Money.ofMinor(1234L, eur, scale = 3), style)
        assertEquals("1,234\u00A0EUR", scaleThree.text)
        assertTrue(scaleThree.spanStyles.none { it.item.baselineShift != null })
    }

    @Test
    fun `when formatting range then same currency prints currency once and different currencies keep both`() {
        val sameCurrency = MoneyFormatter.formatRange(
            min = Money.ofMinor(8000L, CurrencyCode.RUB),
            max = Money.ofMinor(15000L, CurrencyCode.RUB)
        )
        assertEquals("80,00 – 150,00\u00A0₽", sameCurrency)

        val eurRange = MoneyFormatter.formatRange(
            min = Money.ofMinor(505L, eur),
            max = Money.ofMinor(1250L, eur)
        )
        assertEquals("5,05 – 12,50\u00A0EUR", eurRange)
    }
}
