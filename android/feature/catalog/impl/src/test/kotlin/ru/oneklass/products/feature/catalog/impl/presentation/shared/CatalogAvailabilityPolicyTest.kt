package ru.oneklass.products.feature.catalog.impl.presentation.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant

class CatalogAvailabilityPolicyTest {
    @Test
    fun `when two variants have unknown stock then status is unknown while ordering stays allowed`() {
        val product = CatalogProduct(
            productId = "P",
            name = "Чай",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant("A", "100 г", Money.ofMinor(10000L, CurrencyCode.RUB), CatalogStockState.Unknown),
                CatalogVariant("B", "200 г", Money.ofMinor(18000L, CurrencyCode.RUB), CatalogStockState.Unknown)
            )
        )

        val beforeSelection = resolveCatalogProductAvailability(
            product = product,
            effectiveVariant = null,
            isStale = false,
            allowsOrdering = true
        )
        val afterSelection = resolveCatalogProductAvailability(
            product = product,
            effectiveVariant = product.variants.first(),
            isStale = false,
            allowsOrdering = true
        )

        assertEquals(CatalogDisplayAvailability.UNKNOWN_STOCK, beforeSelection)
        assertEquals(CatalogDisplayAvailability.UNKNOWN_STOCK, afterSelection)
        assertTrue(product.canOrder)
        assertTrue(product.variants.all { it.canOrder })
    }

    @Test
    fun `when data is fresh and allowsOrdering is false then status is ordering disabled not stale or out of stock`() {
        val variant = CatalogVariant(
            variantId = "A",
            name = "1 л",
            price = Money.ofMinor(9900L, CurrencyCode.RUB),
            stockState = CatalogStockState.InStock(5),
            hasFreshPrice = true
        )
        val product = CatalogProduct(
            productId = "P",
            name = "Молоко",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(variant)
        )

        val availability = resolveCatalogProductAvailability(
            product = product,
            effectiveVariant = variant,
            isStale = false,
            allowsOrdering = false
        )

        assertEquals(CatalogDisplayAvailability.ORDERING_DISABLED, availability)
    }

    @Test
    fun `when multi variant range contains unconfirmed or stale variant then range is marked not fresh`() {
        val product = CatalogProduct(
            productId = "P",
            name = "Кофе",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant(
                    variantId = "A",
                    name = "250 г",
                    price = Money.ofMinor(25000L, CurrencyCode.RUB),
                    stockState = CatalogStockState.InStock(3),
                    hasFreshPrice = false
                ),
                CatalogVariant(
                    variantId = "B",
                    name = "500 г",
                    price = Money.ofMinor(45000L, CurrencyCode.RUB),
                    stockState = CatalogStockState.InStock(3),
                    hasFreshPrice = true
                )
            )
        )

        val price = resolveCatalogPriceDisplay(
            product = product,
            effectiveVariant = null,
            effectiveAllowsOrdering = true
        ) as CatalogDisplayPrice.Range

        assertFalse(price.isFresh)
        assertEquals(Money.ofMinor(25000L, CurrencyCode.RUB), price.min)
        assertEquals(Money.ofMinor(45000L, CurrencyCode.RUB), price.max)
    }

    @Test
    fun `when equal range prices contain unconfirmed variant then collapsed exact price is not fresh`() {
        val same = Money.ofMinor(9000L, CurrencyCode.RUB)
        val product = CatalogProduct(
            productId = "P",
            name = "Кефир",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant("A", "0.5 л", same, CatalogStockState.InStock(2), hasFreshPrice = true),
                CatalogVariant("B", "1 л", same, CatalogStockState.Unknown, hasFreshPrice = false)
            )
        )

        val price = resolveCatalogPriceDisplay(
            product = product,
            effectiveVariant = null,
            effectiveAllowsOrdering = true
        ) as CatalogDisplayPrice.Exact

        assertEquals(same, price.money)
        assertFalse(price.isFresh)
    }
}
