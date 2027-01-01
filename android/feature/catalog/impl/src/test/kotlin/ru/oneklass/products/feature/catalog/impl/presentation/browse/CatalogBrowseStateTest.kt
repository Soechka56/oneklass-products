package ru.oneklass.products.feature.catalog.impl.presentation.browse

import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.impl.domain.CatalogAvailability
import ru.oneklass.products.feature.catalog.impl.domain.CatalogProduct
import ru.oneklass.products.feature.catalog.impl.domain.CatalogStockState
import ru.oneklass.products.feature.catalog.impl.domain.CatalogVariant

class CatalogBrowseStateTest {
    private val usd = CurrencyCode("USD")
    private val pln = CurrencyCode("PLN")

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
    fun `when single variant is out of stock then increment is blocked and decrement stays allowed`() {
        val product = singleProduct(
            id = "p1",
            variantId = "v1",
            price = Money.ofMinor(599L, pln),
            stockState = CatalogStockState.OutOfStock
        )

        val emptyAction = resolveTileActionState(
            product = product,
            allowsOrdering = true,
            isStale = false,
            cartQuantitiesByVariantId = emptyMap(),
            pendingVariantIds = emptySet()
        ) as CatalogTileActionState.SingleVariantQuantity
        assertFalse(emptyAction.canIncrease)
        assertFalse(emptyAction.canDecrease)
        assertEquals(CatalogTileStatus.OUT_OF_STOCK, emptyAction.status)

        val existingAction = resolveTileActionState(
            product = product,
            allowsOrdering = true,
            isStale = false,
            cartQuantitiesByVariantId = mapOf("v1" to 2),
            pendingVariantIds = emptySet()
        ) as CatalogTileActionState.SingleVariantQuantity
        assertFalse(existingAction.canIncrease)
        assertTrue(existingAction.canDecrease)
        assertFalse(shouldDispatchQuantityChange(existingAction, 3))
        assertTrue(shouldDispatchQuantityChange(existingAction, 1))
    }

    @Test
    fun `when single variant reaches stock limit or lacks fresh price then status and guards match`() {
        val limited = singleProduct(
            id = "p-limit",
            variantId = "v-limit",
            price = Money.ofMinor(199L, usd),
            stockState = CatalogStockState.InStock(2)
        )
        val limitAction = resolveTileActionState(
            product = limited,
            allowsOrdering = true,
            isStale = false,
            cartQuantitiesByVariantId = mapOf("v-limit" to 2),
            pendingVariantIds = emptySet()
        ) as CatalogTileActionState.SingleVariantQuantity
        assertEquals(CatalogTileStatus.LIMIT_REACHED, limitAction.status)
        assertFalse(limitAction.canIncrease)
        assertTrue(limitAction.canDecrease)

        val missingPrice = singleProduct(
            id = "p-noprice",
            variantId = "v-noprice",
            price = null,
            hasFreshPrice = false
        )
        val noPriceAction = resolveTileActionState(
            product = missingPrice,
            allowsOrdering = true,
            isStale = false,
            cartQuantitiesByVariantId = emptyMap(),
            pendingVariantIds = emptySet()
        ) as CatalogTileActionState.SingleVariantQuantity
        assertEquals(CatalogTileStatus.PRICE_UNAVAILABLE, noPriceAction.status)
        assertFalse(noPriceAction.canIncrease)
    }

    @Test
    fun `when catalog cache is stale then ordering is disabled while decrement remains safe`() {
        val product = singleProduct(
            id = "p1",
            variantId = "v1",
            price = Money.ofMinor(199L, usd),
            hasFreshPrice = false
        )
        val state = CatalogBrowseUiState(isStale = true, allowsOrdering = true)
        assertFalse(state.effectiveAllowsOrdering)

        val action = resolveTileActionState(
            product = product,
            allowsOrdering = state.effectiveAllowsOrdering,
            isStale = state.isStale,
            cartQuantitiesByVariantId = mapOf("v1" to 1),
            pendingVariantIds = emptySet()
        ) as CatalogTileActionState.SingleVariantQuantity
        assertEquals(CatalogTileStatus.STALE_PRICE, action.status)
        assertFalse(action.canIncrease)
        assertTrue(action.canDecrease)
    }

    @Test
    fun `when product has multiple variants or none then explicit choice or unavailable is returned`() {
        val multi = CatalogProduct(
            productId = "p-multi",
            name = "Шоколад",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant("v1", "90 г", Money.ofMinor(199L, usd), CatalogStockState.InStock(3)),
                CatalogVariant("v2", "180 г", Money.ofMinor(349L, usd), CatalogStockState.InStock(2))
            )
        )
        val multiAction = resolveTileActionState(
            product = multi,
            allowsOrdering = true,
            isStale = false,
            cartQuantitiesByVariantId = emptyMap(),
            pendingVariantIds = emptySet()
        ) as CatalogTileActionState.MultiVariantChoice
        assertTrue(multiAction.canChoose)

        val multiStale = resolveTileActionState(
            product = multi,
            allowsOrdering = false,
            isStale = true,
            cartQuantitiesByVariantId = emptyMap(),
            pendingVariantIds = emptySet()
        ) as CatalogTileActionState.MultiVariantChoice
        assertFalse(multiStale.canChoose)
        assertTrue(multiStale.isStale)

        val empty = CatalogProduct(
            productId = "p-empty",
            name = "Товар без вариантов",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = emptyList()
        )
        val unavailable = resolveTileActionState(
            product = empty,
            allowsOrdering = true,
            isStale = false,
            cartQuantitiesByVariantId = emptyMap(),
            pendingVariantIds = emptySet()
        ) as CatalogTileActionState.Unavailable
        assertEquals(CatalogTileStatus.NO_VARIANTS, unavailable.status)
    }

    @Test
    fun `when checking widths categories pagination and aspect ratios then boundaries behave consistently`() {
        assertEquals(2, catalogColumnsFor(320.dp))
        assertEquals(2, catalogColumnsFor(390.dp))
        assertEquals(2, catalogColumnsFor(599.dp))
        assertEquals(3, catalogColumnsFor(600.dp))
        assertTrue(catalogColumnsFor(840.dp) >= 4)

        assertFalse(shouldShowCategoryChips(emptyList()))
        assertTrue(shouldShowCategoryChips(listOf(CatalogCategory("c1", "Молочное"))))

        assertTrue(
            shouldRequestNextPage(
                hasNextPage = true,
                isLoadingInitial = false,
                isLoadingNextPage = false,
                nextPageError = null,
                itemCount = 15,
                lastVisibleIndex = 12
            )
        )
        assertFalse(
            shouldRequestNextPage(
                hasNextPage = true,
                isLoadingInitial = false,
                isLoadingNextPage = false,
                nextPageError = CatalogBrowseErrorKind.NETWORK,
                itemCount = 15,
                lastVisibleIndex = 14
            )
        )

        assertNull(resolveClampedAspectRatio(0f, 100f))
        assertNull(resolveClampedAspectRatio(Float.NaN, 100f))
        assertEquals(0.45f, resolveClampedAspectRatio(10f, 100f))
        assertEquals(2.4f, resolveClampedAspectRatio(500f, 100f))
        assertEquals(1.5f, resolveClampedAspectRatio(300f, 200f))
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
