package ru.oneklass.products.feature.catalog.impl.presentation.browse

import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.mvi.UiIntent
import ru.oneklass.products.core.common.mvi.UiState
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogDisplayAvailability

class CatalogBrowseStateTest {
    private val usd = CurrencyCode("USD")
    private val pln = CurrencyCode("PLN")

    @Test
    fun `when catalog browse state and intent are created then they satisfy MviViewModel contracts`() {
        val state: UiState = CatalogBrowseUiState()
        val intent: UiIntent = CatalogBrowseIntent.Refresh
        assertTrue(state is CatalogBrowseUiState)
        assertTrue(intent is CatalogBrowseIntent.Refresh)
    }

    @Test
    fun `when transitioning stale to fresh via withFreshness then ordering permission recovers cleanly`() {
        val stale = CatalogBrowseUiState().withFreshness(isStale = true)
        assertTrue(stale.isStale)
        assertFalse(stale.allowsOrdering)
        assertFalse(stale.effectiveAllowsOrdering)

        val recovered = stale.withFreshness(isStale = false)
        assertFalse(recovered.isStale)
        assertTrue(recovered.allowsOrdering)
        assertTrue(recovered.effectiveAllowsOrdering)
    }

    @Test
    fun `when single variant is pending then both increment and decrement are blocked`() {
        val product = singleProduct(id = "p1", variantId = "v1", price = Money.ofMinor(199L, usd))

        val action = resolveTileActionState(
            product = product,
            allowsOrdering = true,
            isStale = false,
            cartQuantitiesByVariantId = mapOf("v1" to 2),
            pendingVariantIds = setOf("v1")
        ) as CatalogTileActionState.SingleVariantQuantity

        assertTrue(action.isPending)
        assertFalse(action.canIncrease)
        assertFalse(action.canDecrease)
        assertFalse(shouldDispatchQuantityChange(action, 3))
        assertFalse(shouldDispatchQuantityChange(action, 1))
    }

    @Test
    fun `when single variant is out of stock or reaches limit then increment stops and decrement stays allowed`() {
        val outOfStock = singleProduct(
            id = "p1",
            variantId = "v1",
            price = Money.ofMinor(599L, pln),
            stockState = CatalogStockState.OutOfStock
        )
        val existingOos = resolveTileActionState(
            product = outOfStock,
            allowsOrdering = true,
            isStale = false,
            cartQuantitiesByVariantId = mapOf("v1" to 2),
            pendingVariantIds = emptySet()
        ) as CatalogTileActionState.SingleVariantQuantity
        assertEquals(CatalogDisplayAvailability.OUT_OF_STOCK, existingOos.availability)
        assertFalse(existingOos.canIncrease)
        assertTrue(existingOos.canDecrease)

        val limited = singleProduct(
            id = "p2",
            variantId = "v2",
            price = Money.ofMinor(199L, usd),
            stockState = CatalogStockState.InStock(2)
        )
        val limitAction = resolveTileActionState(
            product = limited,
            allowsOrdering = true,
            isStale = false,
            cartQuantitiesByVariantId = mapOf("v2" to 2),
            pendingVariantIds = emptySet()
        ) as CatalogTileActionState.SingleVariantQuantity
        assertEquals(CatalogDisplayAvailability.LIMIT_REACHED, limitAction.availability)
        assertFalse(limitAction.canIncrease)
        assertTrue(limitAction.canDecrease)
    }

    @Test
    fun `when computing grid columns then 519dp 599dp 600dp 776dp 777dp and custom padding boundaries are exact`() {
        assertEquals(2, catalogColumnsFor(320.dp))
        assertEquals(2, catalogColumnsFor(390.dp))
        assertEquals(2, catalogColumnsFor(519.dp))
        assertEquals(2, catalogColumnsFor(599.dp))
        assertEquals(3, catalogColumnsFor(600.dp))
        assertEquals(3, catalogColumnsFor(776.dp, horizontalPadding = 12.dp, gridGap = 11.dp))
        assertEquals(4, catalogColumnsFor(777.dp, horizontalPadding = 12.dp, gridGap = 11.dp))
        assertEquals(3, catalogColumnsFor(784.dp, horizontalPadding = 16.dp, gridGap = 11.dp))
        assertEquals(4, catalogColumnsFor(785.dp, horizontalPadding = 16.dp, gridGap = 11.dp))
        assertEquals(4, catalogColumnsFor(840.dp, horizontalPadding = 12.dp, gridGap = 11.dp))

        assertFalse(shouldShowCategoryChips(emptyList()))
        assertTrue(shouldShowCategoryChips(listOf(CatalogCategory("c1", "Молочное"))))
    }

    @Test
    fun `when inspecting browse sources then no hardcoded colors or wildcard imports exist`() {
        val dir = File("src/main/kotlin/ru/oneklass/products/feature/catalog/impl/presentation/browse")
        val files = dir.listFiles { file -> file.extension == "kt" }.orEmpty()
        assertTrue(files.isNotEmpty())
        val wildcardImport = Regex("^import .+\\.\\*$", RegexOption.MULTILINE)
        for (file in files) {
            val content = file.readText()
            assertFalse("${file.name} has hardcoded Color(0x...)", content.contains("Color(0x"))
            assertFalse("${file.name} has wildcard import", wildcardImport.containsMatchIn(content))
        }
    }

    private fun singleProduct(
        id: String,
        variantId: String,
        price: Money?,
        stockState: CatalogStockState = CatalogStockState.InStock(5),
        hasFreshPrice: Boolean = price != null
    ): CatalogProduct = CatalogProduct(
        productId = id,
        name = "Товар $id",
        availability = CatalogAvailability.AVAILABLE,
        thumbnailUrl = null,
        variants = listOf(
            CatalogVariant(
                variantId = variantId,
                name = "1 шт",
                price = price,
                stockState = stockState,
                hasFreshPrice = hasFreshPrice
            )
        )
    )
}
