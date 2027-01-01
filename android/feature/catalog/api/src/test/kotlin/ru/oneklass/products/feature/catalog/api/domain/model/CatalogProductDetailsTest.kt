package ru.oneklass.products.feature.catalog.api.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money

class CatalogProductDetailsTest {

    @Test
    fun `when fresh details are created then allowsOrdering defaults to true`() {
        val product = CatalogProduct(
            productId = "prod-1",
            name = "Apple Juice",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant("var-1", "1L", Money.ofMinor(199L, CurrencyCode("USD")), CatalogStockState.InStock(10))
            )
        )
        val details = CatalogProductDetails(product = product, description = "Fresh juice", categoryName = "Juices")

        assertEquals(true, details.allowsOrdering)
        assertEquals("Juices", details.categoryName)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `when stale details set allowsOrdering true then constructor rejects`() {
        val product = CatalogProduct(
            productId = "prod-1",
            name = "Apple Juice",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = emptyList()
        )
        CatalogProductDetails(product = product, isStale = true, allowsOrdering = true)
    }
}
