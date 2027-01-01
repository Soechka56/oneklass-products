package ru.oneklass.products.feature.catalog.impl.presentation.product

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogDisplayAvailability
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogDisplayPrice

class ProductDetailsStateTest {
    @Test
    fun `when product has zero variants then selector is hidden and purchase is disabled`() {
        val product = CatalogProduct(
            productId = "prod-0",
            name = "Сырный набор",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = emptyList()
        )

        val snapshot = resolveProductDetails(ProductDetailsUiState.Content(product = product))

        assertFalse(snapshot.showVariantSelector)
        assertNull(snapshot.effectiveVariant)
        assertEquals(CatalogDisplayAvailability.NO_VARIANTS, snapshot.availability)
        assertEquals(CatalogDisplayPrice.Unconfirmed, snapshot.priceDisplay)
        assertEquals(
            ProductDockControl.DisabledAction(DockDisabledReason.UNAVAILABLE),
            snapshot.dockControl
        )
    }

    @Test
    fun `when fresh product has allowsOrdering false then stale banner stays off and ordering disabled is shown`() {
        val singleVariant = CatalogVariant(
            variantId = "var-1",
            name = "1 л",
            price = Money.ofMinor(8540L, CurrencyCode.RUB),
            stockState = CatalogStockState.InStock(5),
            hasFreshPrice = true
        )
        val product = CatalogProduct(
            productId = "prod-1",
            name = "Молоко",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(singleVariant)
        )

        val snapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                isStale = false,
                allowsOrdering = false
            )
        )

        assertFalse(snapshot.showStaleBanner)
        assertTrue(snapshot.showOrderingDisabledBanner)
        assertEquals(CatalogDisplayAvailability.ORDERING_DISABLED, snapshot.availability)
        assertEquals(
            ProductDockControl.DisabledAction(DockDisabledReason.ORDERING_DISABLED),
            snapshot.dockControl
        )
    }

    @Test
    fun `when multi variant product is stale then range price is marked not fresh and stale banner shows`() {
        val product = multiVariantProduct()

        val snapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = null,
                isStale = true,
                allowsOrdering = false
            )
        )

        assertTrue(snapshot.showStaleBanner)
        assertFalse(snapshot.showOrderingDisabledBanner)
        assertEquals(CatalogDisplayAvailability.STALE, snapshot.availability)
        val range = snapshot.priceDisplay as CatalogDisplayPrice.Range
        assertFalse(range.isFresh)
    }

    @Test
    fun `when variant a is pending in pendingVariantIds then switching to variant b does not lock b`() {
        val product = CatalogProduct(
            productId = "prod-multi",
            name = "Печенье",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant("var-a", "250 г", Money.ofMinor(8000L, CurrencyCode.RUB), CatalogStockState.InStock(5)),
                CatalogVariant("var-b", "500 г", Money.ofMinor(15000L, CurrencyCode.RUB), CatalogStockState.InStock(5))
            )
        )

        val snapA = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = "var-a",
                quantitiesByVariantId = mapOf("var-a" to 1),
                pendingVariantIds = setOf("var-a")
            )
        )
        val snapB = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = "var-b",
                quantitiesByVariantId = mapOf("var-a" to 1),
                pendingVariantIds = setOf("var-a")
            )
        )

        val controlA = snapA.dockControl as ProductDockControl.QuantityControl
        val controlB = snapB.dockControl as ProductDockControl.QuantityControl
        assertTrue(controlA.isLocked)
        assertFalse(controlA.canIncrease)
        assertFalse(controlA.canDecrease)
        assertFalse(controlB.isLocked)
        assertTrue(controlB.canIncrease)
        assertEquals(0, controlB.confirmedQuantity)
    }

    @Test
    fun `when optional extra info is missing or blank then sections are omitted without placeholders`() {
        val product = multiVariantProduct()

        val emptySnapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                extraInfo = ProductExtraInfo(
                    unitLabel = "   ",
                    sku = "",
                    ingredients = " ",
                    nutrition = ProductNutritionInfo(basisLabel = "На 100 г", caloriesKcal = " ")
                )
            )
        )

        assertNull(emptySnapshot.normalizedInfo.unitLabel)
        assertNull(emptySnapshot.normalizedInfo.sku)
        assertFalse(emptySnapshot.normalizedInfo.hasAnyRightPaneSection)

        val partial = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                extraInfo = ProductExtraInfo(
                    nutrition = ProductNutritionInfo(basisLabel = "На 100 г", caloriesKcal = "120")
                )
            )
        )
        assertNotNull(partial.normalizedInfo.nutrition)
        assertEquals(
            listOf(NormalizedNutritionItem(NutritionKind.CALORIES, "120")),
            partial.normalizedInfo.nutrition?.items
        )
    }

    private fun multiVariantProduct(): CatalogProduct = CatalogProduct(
        productId = "prod-multi",
        name = "Печенье",
        availability = CatalogAvailability.AVAILABLE,
        thumbnailUrl = null,
        variants = listOf(
            CatalogVariant("var-a", "250 г", Money.ofMinor(8000L, CurrencyCode.RUB), CatalogStockState.InStock(10)),
            CatalogVariant("var-b", "500 г", Money.ofMinor(15000L, CurrencyCode.RUB), CatalogStockState.OutOfStock),
            CatalogVariant("var-c", "1 кг", null, CatalogStockState.Unknown, hasFreshPrice = false)
        )
    )
}
