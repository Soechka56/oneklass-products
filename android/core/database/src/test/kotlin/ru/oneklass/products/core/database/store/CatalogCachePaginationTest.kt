package ru.oneklass.products.core.database.store

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.database.dao.InMemoryCatalogCacheDao
import ru.oneklass.products.core.database.entity.CatalogVariantEntity
import ru.oneklass.products.core.database.model.CachedCatalogPage
import ru.oneklass.products.core.database.model.CachedCatalogProduct
import ru.oneklass.products.core.database.model.CachedCatalogVariant
import ru.oneklass.products.core.database.model.CatalogCacheAccount
import ru.oneklass.products.core.database.model.CatalogCacheKeyEncoder
import ru.oneklass.products.core.database.model.CatalogCacheScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId

class CatalogCachePaginationTest {
    private val state = InMemoryCatalogState()
    private val store: CatalogCacheStore = CatalogCacheStoreImpl(
        dao = InMemoryCatalogCacheDao(state),
        transactionRunner = state
    )
    private val primaryScope = CatalogCacheScope(
        account = CatalogCacheAccount.Authenticated(UserId("customer-1")),
        storeId = StoreId("store-1"),
        channelSlug = "default-channel"
    )

    @Test
    fun `when replaceFirstPage runs then previous pages of that scope are replaced without affecting other scopes`() =
        runTest {
            val otherScope = primaryScope.copy(channelSlug = "channel-pln")
            store.replaceFirstPage(
                primaryScope,
                page(0, listOf(product("P1", "V1", 100L)), nextCursor = "c1", hasNextPage = true, totalCount = 10)
            )
            store.upsertPage(
                primaryScope,
                page(1, listOf(product("P2", "V2", 200L)), pageCursor = "c1", nextCursor = null, hasNextPage = false)
            )
            store.replaceFirstPage(
                otherScope,
                page(0, listOf(product("OTHER", "VO", 500L, "PLN")), totalCount = 1)
            )

            store.replaceFirstPage(
                primaryScope,
                page(0, listOf(product("P3", "V3", 300L)), nextCursor = "c-new", hasNextPage = true, totalCount = 4)
            )

            val snapshot = store.readSnapshot(primaryScope)
            assertNotNull(snapshot)
            assertEquals(1, snapshot!!.pages.size)
            assertEquals(listOf("P3"), snapshot.products.map { it.productId })
            assertEquals("c-new", snapshot.nextCursor)
            assertTrue(snapshot.hasNextPage)
            assertEquals(4, snapshot.totalCount)
            assertEquals(listOf("OTHER"), store.readSnapshot(otherScope)?.products?.map { it.productId })
        }

    @Test
    fun `when replaceFirstPage receives non zero pageIndex then it fails without modifying existing cache`() = runTest {
        store.replaceFirstPage(primaryScope, page(0, listOf(product("P1", "V1", 100L))))

        var failed = false
        try {
            store.replaceFirstPage(primaryScope, page(1, listOf(product("P2", "V2", 200L))))
        } catch (_: IllegalArgumentException) {
            failed = true
        }

        assertTrue(failed)
        assertEquals(listOf("P1"), store.readSnapshot(primaryScope)?.products?.map { it.productId })
    }

    @Test
    fun `when repeating upsertPage for page 1 then page 0 stays intact and page 1 updates without duplicates`() =
        runTest {
            store.replaceFirstPage(
                primaryScope,
                page(
                    pageIndex = 0,
                    products = listOf(product("P1", "V1", 100L), product("P2", "V2", 200L)),
                    nextCursor = "c1",
                    hasNextPage = true,
                    totalCount = 4,
                    updatedAt = 1000L
                )
            )
            store.upsertPage(
                primaryScope,
                page(
                    pageIndex = 1,
                    products = listOf(product("P3", "V3", 300L), product("P4", "V4", 400L)),
                    pageCursor = "c1",
                    nextCursor = "c2",
                    hasNextPage = true,
                    totalCount = 4,
                    updatedAt = 2000L
                )
            )

            store.upsertPage(
                primaryScope,
                page(
                    pageIndex = 1,
                    products = listOf(product("P3", "V3", 350L), product("P5", "V5", 500L)),
                    pageCursor = "c1",
                    nextCursor = null,
                    hasNextPage = false,
                    totalCount = 4,
                    updatedAt = 3000L
                )
            )

            val snapshot = store.readSnapshot(primaryScope)
            assertNotNull(snapshot)
            assertEquals(listOf(0, 1), snapshot!!.pages.map { it.pageIndex })
            assertEquals(listOf("P1", "P2"), snapshot.pages[0].products.map { it.productId })
            assertEquals(listOf("P3", "P5"), snapshot.pages[1].products.map { it.productId })
            assertEquals(listOf("P1", "P2", "P3", "P5"), snapshot.products.map { it.productId })
            assertEquals(350L, snapshot.pages[1].products[0].variants.single().price?.minorUnits)
            assertNull(snapshot.nextCursor)
            assertFalse(snapshot.hasNextPage)
            assertEquals(3000L, snapshot.updatedAtEpochMs)
            assertFalse(state.products.containsKey(CatalogCacheKeyEncoder.encodeScope(primaryScope) to "P4"))
        }

    @Test
    fun `when refreshing earlier page via upsertPage then later page and tail cursor stay intact`() = runTest {
        store.replaceFirstPage(
            primaryScope,
            page(0, listOf(product("P1", "V1", 100L)), nextCursor = "c1", hasNextPage = true, updatedAt = 1000L)
        )
        store.upsertPage(
            primaryScope,
            page(
                1,
                listOf(product("P2", "V2", 200L)),
                pageCursor = "c1",
                nextCursor = "c2",
                hasNextPage = true,
                updatedAt = 2000L
            )
        )

        store.upsertPage(
            primaryScope,
            page(
                pageIndex = 0,
                products = listOf(product("P1", "V1", 120L)),
                nextCursor = "c1-refreshed",
                hasNextPage = true,
                updatedAt = 2500L
            )
        )

        val snapshot = store.readSnapshot(primaryScope)!!
        assertEquals(listOf(0, 1), snapshot.pages.map { it.pageIndex })
        assertEquals(120L, snapshot.pages[0].products.single().variants.single().price?.minorUnits)
        assertEquals("P2", snapshot.pages[1].products.single().productId)
        assertEquals("c2", snapshot.nextCursor)
        assertTrue(snapshot.hasNextPage)
    }

    @Test
    fun `when write fails mid transaction on page 1 then rollback preserves page 0 intact`() = runTest {
        val page0 = page(
            pageIndex = 0,
            products = listOf(product("P1", "V1", 199L), product("P2", "V2", 299L)),
            nextCursor = "c1",
            hasNextPage = true,
            totalCount = 29,
            updatedAt = 1000L
        )
        store.replaceFirstPage(primaryScope, page0)

        state.failOnUpsertPageEntries = { IllegalStateException("disk I/O failure mid-transaction") }
        var caught: Throwable? = null
        try {
            store.upsertPage(
                primaryScope,
                page(
                    pageIndex = 1,
                    products = listOf(product("P3", "V3", 399L)),
                    pageCursor = "c1",
                    nextCursor = "c2",
                    hasNextPage = true,
                    totalCount = 29,
                    updatedAt = 2000L
                )
            )
        } catch (error: IllegalStateException) {
            caught = error
        } finally {
            state.failOnUpsertPageEntries = null
        }

        assertNotNull(caught)
        val snapshot = store.readSnapshot(primaryScope)
        assertNotNull(snapshot)
        assertEquals(listOf(page0), snapshot!!.pages)
        assertEquals("c1", snapshot.nextCursor)
        assertTrue(snapshot.hasNextPage)
        assertEquals(29, snapshot.totalCount)
        assertEquals(1000L, snapshot.updatedAtEpochMs)
    }

    @Test
    fun `when product has multiple variants then variant order is preserved and updates drop removed variants`() =
        runTest {
            val multiVariantProduct = CachedCatalogProduct(
                productId = "Product:multi",
                name = "Mineral Water",
                isAvailable = true,
                thumbnailUrl = "https://cdn.example/water.jpg",
                variants = listOf(
                    CachedCatalogVariant("Variant:z-500", "500ml", Money(99L, CurrencyCode("USD")), 20),
                    CachedCatalogVariant("Variant:a-1000", "1L", Money(149L, CurrencyCode("USD")), 15),
                    CachedCatalogVariant("Variant:m-2000", "2L", Money(229L, CurrencyCode("USD")), 5)
                )
            )
            store.replaceFirstPage(primaryScope, page(0, listOf(multiVariantProduct)))

            val initial = store.readSnapshot(primaryScope)!!.products.single()
            assertEquals(
                listOf("Variant:z-500", "Variant:a-1000", "Variant:m-2000"),
                initial.variants.map { it.variantId }
            )

            val updated = multiVariantProduct.copy(
                variants = listOf(
                    CachedCatalogVariant("Variant:m-2000", "2L", Money(239L, CurrencyCode("USD")), 4),
                    CachedCatalogVariant("Variant:z-500", "500ml", Money(109L, CurrencyCode("USD")), 18)
                )
            )
            store.upsertPage(primaryScope, page(0, listOf(updated), updatedAt = 2000L))

            val afterUpdate = store.readSnapshot(primaryScope)!!.products.single()
            assertEquals(listOf("Variant:m-2000", "Variant:z-500"), afterUpdate.variants.map { it.variantId })
            assertEquals(239L, afterUpdate.variants[0].price?.minorUnits)
        }

    @Test
    fun `when nullable fields are absent then null price quantity thumbnail and availability stay null`() = runTest {
        val nullableProduct = CachedCatalogProduct(
            productId = "Product:nullable",
            name = "Unpriced Item",
            isAvailable = null,
            thumbnailUrl = null,
            variants = listOf(
                CachedCatalogVariant(
                    variantId = "Variant:no-price",
                    name = "",
                    price = null,
                    quantityAvailable = null
                ),
                CachedCatalogVariant(
                    variantId = "Variant:zero-stock",
                    name = "Zero Stock",
                    price = Money(0L, CurrencyCode("USD")),
                    quantityAvailable = 0
                )
            )
        )
        store.replaceFirstPage(
            primaryScope,
            page(0, listOf(nullableProduct), totalCount = null, hasNextPage = false)
        )

        val snapshot = store.readSnapshot(primaryScope)!!
        val readProduct = snapshot.products.single()
        assertNull(snapshot.totalCount)
        assertNull(readProduct.isAvailable)
        assertNull(readProduct.thumbnailUrl)
        assertNull(readProduct.variants[0].price)
        assertNull(readProduct.variants[0].quantityAvailable)
        assertEquals(Money(0L, CurrencyCode("USD")), readProduct.variants[1].price)
        assertEquals(0, readProduct.variants[1].quantityAvailable)
    }

    @Test
    fun `when variant entity has incomplete price fields then invariant check rejects it`() {
        assertThrows(IllegalArgumentException::class.java) {
            CatalogVariantEntity(
                scopeKey = "g|n|7:default|0:|7:default",
                variantId = "Variant:1",
                productId = "Product:1",
                variantName = "500ml",
                quantityAvailable = 1,
                priceMinorUnits = 199L,
                priceCurrencyCode = null,
                priceScale = 2,
                positionInProduct = 0
            )
        }
    }

    @Test
    fun `when first page is empty then snapshot is non null and distinct from cache miss`() = runTest {
        val emptyQueryScope = primaryScope.copy(query = "no-such-item")
        assertNull(store.readSnapshot(emptyQueryScope))

        store.replaceFirstPage(
            emptyQueryScope,
            page(0, products = emptyList(), hasNextPage = false, totalCount = 0, updatedAt = 1500L)
        )

        val snapshot = store.readSnapshot(emptyQueryScope)
        assertNotNull(snapshot)
        assertTrue(snapshot!!.pages.isEmpty())
        assertTrue(snapshot.products.isEmpty())
        assertEquals(0, snapshot.totalCount)
        assertFalse(snapshot.hasNextPage)
        assertEquals(1500L, snapshot.updatedAtEpochMs)
    }

    private fun product(
        productId: String,
        variantId: String,
        minorUnits: Long,
        currency: String = "USD"
    ): CachedCatalogProduct = CachedCatalogProduct(
        productId = productId,
        name = "Name $productId",
        isAvailable = true,
        thumbnailUrl = "https://cdn.example/$productId.png",
        variants = listOf(
            CachedCatalogVariant(
                variantId = variantId,
                name = "Default",
                price = Money(minorUnits = minorUnits, currency = CurrencyCode(currency)),
                quantityAvailable = 10
            )
        )
    )

    private fun page(
        pageIndex: Int,
        products: List<CachedCatalogProduct>,
        pageCursor: String? = null,
        nextCursor: String? = null,
        hasNextPage: Boolean = false,
        totalCount: Int? = products.size,
        updatedAt: Long = 1000L
    ): CachedCatalogPage = CachedCatalogPage(
        pageIndex = pageIndex,
        products = products,
        pageCursor = pageCursor,
        nextCursor = nextCursor,
        hasNextPage = hasNextPage,
        totalCount = totalCount,
        updatedAtEpochMs = updatedAt
    )
}
