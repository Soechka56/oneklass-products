package ru.oneklass.products.feature.catalog.impl.presentation.product

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money

class ProductMoneyFormatterTest {
    private val usd = CurrencyCode("USD")
    private val pln = CurrencyCode("PLN")
    private val eur = CurrencyCode("EUR")

    @Test
    fun `when formatting money then currency codes grouping and exact scale are preserved`() {
        val cases = listOf(
            Money.ofMinor(0L, CurrencyCode.RUB) to "0,00\u00A0₽",
            Money.ofMinor(2539L, CurrencyCode.RUB) to "25,39\u00A0₽",
            Money.ofMinor(129900L, CurrencyCode.RUB) to "1\u00A0299,00\u00A0₽",
            Money.ofMinor(100L, CurrencyCode.RUB, scale = 0) to "100\u00A0₽",
            Money.ofMinor(1250L, usd) to "12,50\u00A0USD",
            Money.ofMinor(499L, pln) to "4,99\u00A0PLN",
            Money.ofMinor(1234L, eur, scale = 3) to "1,234\u00A0EUR",
            Money.ofMinor(-500L, CurrencyCode.RUB) to "\u22125,00\u00A0₽",
            Money.ofMinor(99999999999L, CurrencyCode.RUB) to "999\u00A0999\u00A0999,99\u00A0₽"
        )

        cases.forEach { (money, expected) ->
            assertEquals(expected, ProductMoneyFormatter.formatPlain(money))
        }
    }

    @Test
    fun `when splitting money parts then superscript is enabled only for scale two with fraction`() {
        val rubParts = ProductMoneyFormatter.formatParts(Money.ofMinor(2539L, CurrencyCode.RUB))
        assertTrue(rubParts.supportsSuperscript)
        assertEquals("25", rubParts.integerPart)
        assertEquals("39", rubParts.fractionPart)
        assertEquals("₽", rubParts.currencyLabel)

        val zeroScaleParts = ProductMoneyFormatter.formatParts(Money.ofMinor(100L, CurrencyCode.RUB, scale = 0))
        assertFalse(zeroScaleParts.supportsSuperscript)
        assertEquals("", zeroScaleParts.fractionPart)

        val threeScaleParts = ProductMoneyFormatter.formatParts(Money.ofMinor(1234L, eur, scale = 3))
        assertFalse(threeScaleParts.supportsSuperscript)
        assertEquals("EUR", threeScaleParts.currencyLabel)
    }

    @Test
    fun `when formatting long min value then sign and grouping do not overflow`() {
        val minMoney = Money.ofMinor(Long.MIN_VALUE, usd)
        val formatted = ProductMoneyFormatter.formatPlain(minMoney)
        assertTrue(formatted.startsWith("\u2212"))
        assertTrue(formatted.endsWith("\u00A0USD"))
    }
}
