package ru.oneklass.products.feature.catalog.impl.presentation.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogTileActionState
import ru.oneklass.products.feature.catalog.impl.presentation.browse.resolveTileActionState
import ru.oneklass.products.feature.catalog.impl.presentation.product.DockDisabledReason
import ru.oneklass.products.feature.catalog.impl.presentation.product.ProductDetailsUiState
import ru.oneklass.products.feature.catalog.impl.presentation.product.ProductDockControl
import ru.oneklass.products.feature.catalog.impl.presentation.product.resolveProductDetails

class CatalogDualScreenParityTest {
    private val rub = CurrencyCode.RUB

    @Test
    fun `when two unknown-stock variants have fresh prices then U2 and U3 match status and allow ordering`() {
        val product = CatalogProduct(
            productId = "P",
            name = "Чай",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant("A", "100 г", Money.ofMinor(10000L, rub), CatalogStockState.Unknown),
                CatalogVariant("B", "200 г", Money.ofMinor(18000L, rub), CatalogStockState.Unknown)
            )
        )

        val browse = resolveTileActionState(product, true, false, emptyMap(), emptySet())
            as CatalogTileActionState.MultiVariantChoice
        val detailsBefore = resolveProductDetails(ProductDetailsUiState.Content(product, selectedVariantId = null))
        val detailsAfterA = resolveProductDetails(ProductDetailsUiState.Content(product, selectedVariantId = "A"))

        assertEquals(CatalogDisplayAvailability.UNKNOWN_STOCK, browse.availability)
        assertEquals(CatalogDisplayAvailability.UNKNOWN_STOCK, detailsBefore.availability)
        assertEquals(CatalogDisplayAvailability.UNKNOWN_STOCK, detailsAfterA.availability)
        assertTrue(browse.canChoose)
        assertNull(detailsBefore.effectiveVariant)
        assertEquals(
            ProductDockControl.DisabledAction(DockDisabledReason.SELECT_VARIANT),
            detailsBefore.dockControl
        )
        val dockA = detailsAfterA.dockControl as ProductDockControl.QuantityControl
        assertEquals("A", dockA.variantId)
        assertTrue(dockA.canIncrease)
    }

    @Test
    fun `when single variant reaches stock limit or exceeds it then U2 and U3 block plus and keep minus`() {
        val product = CatalogProduct(
            productId = "P",
            name = "Молоко",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant("A", "1 л", Money.ofMinor(9000L, rub), CatalogStockState.InStock(2))
            )
        )

        for (qty in listOf(2, 3)) {
            val browse = resolveTileActionState(product, true, false, mapOf("A" to qty), emptySet())
                as CatalogTileActionState.SingleVariantQuantity
            val details = resolveProductDetails(
                ProductDetailsUiState.Content(product, quantitiesByVariantId = mapOf("A" to qty))
            )
            val dock = details.dockControl as ProductDockControl.QuantityControl

            assertEquals(CatalogDisplayAvailability.LIMIT_REACHED, browse.availability)
            assertEquals(CatalogDisplayAvailability.LIMIT_REACHED, details.availability)
            assertFalse(browse.canIncrease)
            assertTrue(browse.canDecrease)
            assertFalse(dock.canIncrease)
            assertTrue(dock.canDecrease)
        }
    }

    @Test
    fun `when fresh product has allowsOrdering false then U2 and U3 report ordering disabled without fake stale`() {
        val product = CatalogProduct(
            productId = "P",
            name = "Хлеб",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant("A", "400 г", Money.ofMinor(5500L, rub), CatalogStockState.InStock(5))
            )
        )

        val browse = resolveTileActionState(product, allowsOrdering = false, isStale = false, emptyMap(), emptySet())
            as CatalogTileActionState.SingleVariantQuantity
        val details = resolveProductDetails(
            ProductDetailsUiState.Content(product, isStale = false, allowsOrdering = false)
        )

        assertEquals(CatalogDisplayAvailability.ORDERING_DISABLED, browse.availability)
        assertEquals(CatalogDisplayAvailability.ORDERING_DISABLED, details.availability)
        assertFalse(browse.canIncrease)
        assertFalse(details.showStaleBanner)
        assertTrue(details.showOrderingDisabledBanner)
        assertEquals(
            ProductDockControl.DisabledAction(DockDisabledReason.ORDERING_DISABLED),
            details.dockControl
        )
    }

    @Test
    fun `when product availability is unknown with in-stock variant then U2 and U3 preserve product-level block`() {
        val product = CatalogProduct(
            productId = "P",
            name = "Сыр",
            availability = CatalogAvailability.UNKNOWN,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant("A", "200 г", Money.ofMinor(19900L, rub), CatalogStockState.InStock(4))
            )
        )

        val browse = resolveTileActionState(product, true, false, emptyMap(), emptySet())
            as CatalogTileActionState.SingleVariantQuantity
        val details = resolveProductDetails(ProductDetailsUiState.Content(product))

        assertEquals(CatalogDisplayAvailability.UNKNOWN_STOCK, browse.availability)
        assertEquals(CatalogDisplayAvailability.UNKNOWN_STOCK, details.availability)
        assertFalse(browse.canIncrease)
        assertEquals(
            ProductDockControl.DisabledAction(DockDisabledReason.AVAILABILITY_UNKNOWN),
            details.dockControl
        )
    }

    @Test
    fun `when variant is out of stock or product unavailable with qty 1 then U2 and U3 allow decrease only`() {
        val oosProduct = CatalogProduct(
            productId = "P",
            name = "Масло",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant("A", "180 г", Money.ofMinor(14900L, rub), CatalogStockState.OutOfStock)
            )
        )
        val unavailableProduct = oosProduct.copy(
            availability = CatalogAvailability.UNAVAILABLE,
            variants = listOf(
                CatalogVariant("A", "180 г", Money.ofMinor(14900L, rub), CatalogStockState.InStock(5))
            )
        )

        for (product in listOf(oosProduct, unavailableProduct)) {
            val browse = resolveTileActionState(product, true, false, mapOf("A" to 1), emptySet())
                as CatalogTileActionState.SingleVariantQuantity
            val details = resolveProductDetails(
                ProductDetailsUiState.Content(product, quantitiesByVariantId = mapOf("A" to 1))
            )
            val dock = details.dockControl as ProductDockControl.QuantityControl

            assertEquals(browse.availability, details.availability)
            assertFalse(browse.canIncrease)
            assertTrue(browse.canDecrease)
            assertFalse(dock.canIncrease)
            assertTrue(dock.canDecrease)
        }
    }

    @Test
    fun `when foreign selectedVariantId is supplied then U3 ignores it and blocks ordering`() {
        val product = CatalogProduct(
            productId = "P",
            name = "Шоколад",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant("A", "90 г", Money.ofMinor(9900L, rub), CatalogStockState.InStock(3)),
                CatalogVariant("B", "180 г", Money.ofMinor(18900L, rub), CatalogStockState.InStock(3))
            )
        )

        val details = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = "FOREIGN",
                quantitiesByVariantId = mapOf("FOREIGN" to 5, "A" to 1)
            )
        )

        assertNull(details.effectiveVariant)
        assertEquals(0, details.confirmedQuantity)
        assertEquals(
            ProductDockControl.DisabledAction(DockDisabledReason.SELECT_VARIANT),
            details.dockControl
        )
    }
}
