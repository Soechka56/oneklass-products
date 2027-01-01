package ru.oneklass.products.feature.catalog.impl.presentation.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.impl.domain.CatalogPriceSummary

class CatalogMoneyFormatterTest {
    @Test
    fun `when formatting usd and pln then exact currency codes are preserved without ruble conversion`() {
        val usd = formatMoney(Money.fromDecimalString("1.99", CurrencyCode("USD")))
        val pln = formatMoney(Money.fromDecimalString("5.99", CurrencyCode("PLN")))

        assertEquals("USD", usd.currencyCode)
        assertEquals("USD", usd.currencySymbol)
        assertEquals("1,99 USD", usd.fullText)
        assertEquals("1", usd.integerPart)
        assertEquals("99", usd.fractionPart)
        assertFalse(usd.fullText.contains("₽"))

        assertEquals("PLN", pln.currencyCode)
        assertEquals("PLN", pln.currencySymbol)
        assertEquals("5,99 PLN", pln.fullText)
        assertEquals("5", pln.integerPart)
        assertEquals("99", pln.fractionPart)
        assertFalse(pln.fullText.contains("₽"))
    }

    @Test
    fun `when formatting rub and eur then canonical symbols and thousands grouping are used`() {
        val rub = formatMoney(Money.ofMinor(125390L, CurrencyCode.RUB))
        val eur = formatMoney(Money.ofMinor(505L, CurrencyCode("EUR")))

        assertEquals("1\u00A0253,90 ₽", rub.fullText)
        assertEquals("5,05 €", eur.fullText)
    }

    @Test
    fun `when formatting zero scale and custom scale then fraction digits match exact scale`() {
        val jpy = formatMoney(Money.ofMinor(500L, CurrencyCode("JPY"), scale = 0))
        val extended = formatMoney(Money.ofMinor(12345L, CurrencyCode("USD"), scale = 4))
        val negative = formatMoney(Money.ofMinor(-150L, CurrencyCode("PLN"), scale = 2))

        assertNull(jpy.fractionPart)
        assertEquals("500 JPY", jpy.fullText)
        assertEquals("1,2345 USD", extended.fullText)
        assertEquals("\u22121,50 PLN", negative.fullText)
    }

    @Test
    fun `when summarizing price range then equal bounds collapse to exact price and unequal keep range`() {
        val usd = CurrencyCode("USD")
        val pln = CurrencyCode("PLN")

        val exact = formatPriceSummary(CatalogPriceSummary.Exact("v1", Money.ofMinor(199L, usd)))
        val collapsed = formatPriceSummary(
            CatalogPriceSummary.Range(Money.ofMinor(599L, pln), Money.ofMinor(599L, pln))
        )
        val range = formatPriceSummary(
            CatalogPriceSummary.Range(Money.ofMinor(199L, usd), Money.ofMinor(499L, usd))
        )
        val unavailable = formatPriceSummary(CatalogPriceSummary.Unavailable)

        assertTrue(exact is CatalogPriceDisplay.Exact)
        assertEquals("1,99 USD", (exact as CatalogPriceDisplay.Exact).amount.fullText)

        assertTrue(collapsed is CatalogPriceDisplay.Exact)
        assertEquals("5,99 PLN", (collapsed as CatalogPriceDisplay.Exact).amount.fullText)

        assertTrue(range is CatalogPriceDisplay.Range)
        val typedRange = range as CatalogPriceDisplay.Range
        assertEquals("1,99 USD", typedRange.min.fullText)
        assertEquals("4,99 USD", typedRange.max.fullText)

        assertEquals(CatalogPriceDisplay.Unavailable, unavailable)
    }
}
