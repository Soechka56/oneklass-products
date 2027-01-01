package ru.oneklass.products.feature.catalog.impl.presentation.product

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.impl.domain.CatalogAvailability
import ru.oneklass.products.feature.catalog.impl.domain.CatalogProduct
import ru.oneklass.products.feature.catalog.impl.domain.CatalogStockState
import ru.oneklass.products.feature.catalog.impl.domain.CatalogVariant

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
        assertEquals(ProductAvailabilityKind.NO_VARIANTS, snapshot.availabilityKind)
        assertEquals(ProductPriceDisplay.Unconfirmed, snapshot.priceDisplay)
        assertEquals(
            ProductDockControl.DisabledAction(DockDisabledReason.UNAVAILABLE),
            snapshot.dockControl
        )
    }

    @Test
    fun `when product has single variant then selector is hidden and variant resolves without explicit id`() {
        val singleVariant = CatalogVariant(
            variantId = "var-1",
            name = "1 л",
            price = Money.ofMinor(8540L, CurrencyCode.RUB),
            stockState = CatalogStockState.InStock(5)
        )
        val product = CatalogProduct(
            productId = "prod-1",
            name = "Молоко",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = "https://example.invalid/milk.jpg",
            variants = listOf(singleVariant)
        )

        val snapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = null,
                quantitiesByVariantId = mapOf("var-1" to 2)
            )
        )

        assertFalse(snapshot.showVariantSelector)
        assertTrue(snapshot.showSingleVariantLabel)
        assertEquals(singleVariant, snapshot.effectiveVariant)
        assertEquals(2, snapshot.confirmedQuantity)
        assertEquals(
            ProductPriceDisplay.Exact(Money.ofMinor(8540L, CurrencyCode.RUB), isFresh = true),
            snapshot.priceDisplay
        )
        assertEquals(
            ProductDockControl.QuantityControl(
                variantId = "var-1",
                confirmedQuantity = 2,
                canIncrease = true,
                canDecrease = true,
                isLocked = false,
                isLimitReached = false
            ),
            snapshot.dockControl
        )
    }

    @Test
    fun `when product has three variants and no selection then first variant is never added automatically`() {
        val product = multiVariantProduct()

        val snapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = null,
                quantitiesByVariantId = mapOf("var-a" to 3)
            )
        )

        assertTrue(snapshot.showVariantSelector)
        assertNull(snapshot.effectiveVariant)
        assertEquals(0, snapshot.confirmedQuantity)
        assertEquals(
            ProductPriceDisplay.Range(
                min = Money.ofMinor(8000L, CurrencyCode.RUB),
                max = Money.ofMinor(15000L, CurrencyCode.RUB)
            ),
            snapshot.priceDisplay
        )
        assertEquals(
            ProductDockControl.DisabledAction(DockDisabledReason.SELECT_VARIANT),
            snapshot.dockControl
        )
    }

    @Test
    fun `when switching from variant a to variant b then quantity of a does not leak into b`() {
        val product = multiVariantProduct()
        val quantities = mapOf("var-a" to 3)

        val snapshotA = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = "var-a",
                quantitiesByVariantId = quantities
            )
        )
        val snapshotB = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = "var-b",
                quantitiesByVariantId = quantities
            )
        )

        assertEquals(3, snapshotA.confirmedQuantity)
        assertEquals(0, snapshotB.confirmedQuantity)
        assertEquals(
            ProductPriceDisplay.Exact(Money.ofMinor(15000L, CurrencyCode.RUB), isFresh = true),
            snapshotB.priceDisplay
        )
        assertEquals(ProductAvailabilityKind.OUT_OF_STOCK, snapshotB.availabilityKind)
        assertEquals(
            ProductDockControl.QuantityControl(
                variantId = "var-b",
                confirmedQuantity = 0,
                canIncrease = false,
                canDecrease = false,
                isLocked = false,
                isLimitReached = false
            ),
            snapshotB.dockControl
        )
    }

    @Test
    fun `when out of stock variant already exists in cart then decrease stays enabled and increase is blocked`() {
        val product = multiVariantProduct()

        val snapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = "var-b",
                quantitiesByVariantId = mapOf("var-b" to 2)
            )
        )

        assertEquals(ProductAvailabilityKind.OUT_OF_STOCK, snapshot.availabilityKind)
        assertEquals(
            ProductDockControl.QuantityControl(
                variantId = "var-b",
                confirmedQuantity = 2,
                canIncrease = false,
                canDecrease = true,
                isLocked = false,
                isLimitReached = false
            ),
            snapshot.dockControl
        )
    }

    @Test
    fun `when variant price is unconfirmed or page is stale then purchase is blocked`() {
        val product = multiVariantProduct()
        val unconfirmedSnapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = "var-c"
            )
        )
        assertEquals(ProductPriceDisplay.Unconfirmed, unconfirmedSnapshot.priceDisplay)
        assertTrue(unconfirmedSnapshot.showUnconfirmedPriceNote)
        assertEquals(
            ProductDockControl.DisabledAction(DockDisabledReason.PRICE_PENDING),
            unconfirmedSnapshot.dockControl
        )

        val staleProduct = CatalogProduct(
            productId = "prod-stale",
            name = "Хлеб",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant(
                    variantId = "var-stale",
                    name = "400 г",
                    price = Money.ofMinor(4900L, CurrencyCode.RUB),
                    stockState = CatalogStockState.Unknown,
                    hasFreshPrice = false
                )
            )
        )
        val staleSnapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = staleProduct,
                selectedVariantId = "var-stale",
                isStale = true,
                allowsOrdering = true
            )
        )
        assertTrue(staleSnapshot.showStaleBanner)
        assertEquals(ProductAvailabilityKind.STALE, staleSnapshot.availabilityKind)
        assertEquals(
            ProductPriceDisplay.Exact(Money.ofMinor(4900L, CurrencyCode.RUB), isFresh = false),
            staleSnapshot.priceDisplay
        )
        assertEquals(
            ProductDockControl.DisabledAction(DockDisabledReason.PRICE_PENDING),
            staleSnapshot.dockControl
        )
    }

    @Test
    fun `when stock limit is reached then increase is disabled while decrease remains enabled`() {
        val product = CatalogProduct(
            productId = "prod-limit",
            name = "Йогурт",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant(
                    variantId = "var-limit",
                    name = "125 г",
                    price = Money.ofMinor(5900L, CurrencyCode.RUB),
                    stockState = CatalogStockState.InStock(3)
                )
            )
        )

        val snapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = "var-limit",
                quantitiesByVariantId = mapOf("var-limit" to 3)
            )
        )

        val control = snapshot.dockControl as ProductDockControl.QuantityControl
        assertFalse(control.canIncrease)
        assertTrue(control.canDecrease)
        assertTrue(control.isLimitReached)
    }

    @Test
    fun `when quantity write is pending then both increase and decrease are locked`() {
        val product = multiVariantProduct()

        val snapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = "var-a",
                quantitiesByVariantId = mapOf("var-a" to 2),
                isQuantityPending = true
            )
        )

        val control = snapshot.dockControl as ProductDockControl.QuantityControl
        assertTrue(control.isLocked)
        assertFalse(control.canIncrease)
        assertFalse(control.canDecrease)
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
                    storageConditions = null,
                    shelfLife = null,
                    nutrition = ProductNutritionInfo(basisLabel = "На 100 г", caloriesKcal = " ")
                )
            )
        )

        assertNull(emptySnapshot.normalizedInfo.unitLabel)
        assertNull(emptySnapshot.normalizedInfo.sku)
        assertNull(emptySnapshot.normalizedInfo.ingredients)
        assertFalse(emptySnapshot.normalizedInfo.hasStorageSection)
        assertNull(emptySnapshot.normalizedInfo.nutrition)
        assertFalse(emptySnapshot.normalizedInfo.hasAnyRightPaneSection)

        val partialNutritionSnapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                extraInfo = ProductExtraInfo(
                    nutrition = ProductNutritionInfo(
                        basisLabel = "На 100 г",
                        caloriesKcal = "120",
                        fatGrams = "  "
                    )
                )
            )
        )
        val nutrition = partialNutritionSnapshot.normalizedInfo.nutrition
        assertNotNull(nutrition)
        assertEquals(listOf(NormalizedNutritionItem(NutritionKind.CALORIES, "120")), nutrition?.items)
    }

    @Test
    fun `when selected variant id does not belong to product then selection is ignored`() {
        val product = multiVariantProduct()

        val snapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = "unknown-id",
                quantitiesByVariantId = mapOf("unknown-id" to 5, "var-a" to 2)
            )
        )

        assertNull(snapshot.effectiveVariant)
        assertEquals(0, snapshot.confirmedQuantity)
        assertEquals(
            ProductDockControl.DisabledAction(DockDisabledReason.SELECT_VARIANT),
            snapshot.dockControl
        )
    }

    @Test
    fun `when stock is unknown and price is fresh then ordering is allowed without numeric limit`() {
        val product = CatalogProduct(
            productId = "prod-unknown-stock",
            name = "Чай",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant(
                    variantId = "var-u",
                    name = "100 г",
                    price = Money.ofMinor(19900L, CurrencyCode.RUB),
                    stockState = CatalogStockState.Unknown,
                    hasFreshPrice = true
                )
            )
        )

        val snapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = "var-u",
                quantitiesByVariantId = mapOf("var-u" to 1)
            )
        )

        assertEquals(ProductAvailabilityKind.UNKNOWN, snapshot.availabilityKind)
        assertEquals(
            ProductDockControl.QuantityControl(
                variantId = "var-u",
                confirmedQuantity = 1,
                canIncrease = true,
                canDecrease = true,
                isLocked = false,
                isLimitReached = false
            ),
            snapshot.dockControl
        )
    }

    @Test
    fun `when product is unavailable with existing quantity then decrease stays enabled and increase is blocked`() {
        val product = multiVariantProduct().copy(availability = CatalogAvailability.UNAVAILABLE)

        val snapshot = resolveProductDetails(
            ProductDetailsUiState.Content(
                product = product,
                selectedVariantId = "var-a",
                quantitiesByVariantId = mapOf("var-a" to 2)
            )
        )

        assertEquals(ProductAvailabilityKind.PRODUCT_UNAVAILABLE, snapshot.availabilityKind)
        assertEquals(
            ProductDockControl.QuantityControl(
                variantId = "var-a",
                confirmedQuantity = 2,
                canIncrease = false,
                canDecrease = true,
                isLocked = false,
                isLimitReached = false
            ),
            snapshot.dockControl
        )
    }

    @Test
    fun `when equal range prices contain unconfirmed variant then summary price is not marked fresh`() {
        val samePrice = Money.ofMinor(9000L, CurrencyCode.RUB)
        val product = CatalogProduct(
            productId = "prod-equal-range",
            name = "Кефир",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant(
                    variantId = "var-1",
                    name = "0,5 л",
                    price = samePrice,
                    stockState = CatalogStockState.InStock(4),
                    hasFreshPrice = true
                ),
                CatalogVariant(
                    variantId = "var-2",
                    name = "1 л",
                    price = samePrice,
                    stockState = CatalogStockState.Unknown,
                    hasFreshPrice = false
                )
            )
        )

        val snapshot = resolveProductDetails(
            ProductDetailsUiState.Content(product = product, selectedVariantId = null)
        )

        assertEquals(ProductPriceDisplay.Exact(samePrice, isFresh = false), snapshot.priceDisplay)
        assertEquals(
            ProductDockControl.DisabledAction(DockDisabledReason.SELECT_VARIANT),
            snapshot.dockControl
        )
    }

    private fun multiVariantProduct(): CatalogProduct = CatalogProduct(
        productId = "prod-multi",
        name = "Печенье",
        availability = CatalogAvailability.AVAILABLE,
        thumbnailUrl = null,
        variants = listOf(
            CatalogVariant(
                variantId = "var-a",
                name = "250 г",
                price = Money.ofMinor(8000L, CurrencyCode.RUB),
                stockState = CatalogStockState.InStock(10)
            ),
            CatalogVariant(
                variantId = "var-b",
                name = "500 г",
                price = Money.ofMinor(15000L, CurrencyCode.RUB),
                stockState = CatalogStockState.OutOfStock
            ),
            CatalogVariant(
                variantId = "var-c",
                name = "1 кг",
                price = null,
                stockState = CatalogStockState.Unknown,
                hasFreshPrice = false
            )
        )
    )
}
