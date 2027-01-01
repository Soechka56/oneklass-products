package ru.oneklass.products.core.database.store

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import ru.oneklass.products.core.database.dao.InMemoryCatalogCacheDao
import ru.oneklass.products.core.database.model.CachedCatalogPage
import ru.oneklass.products.core.database.model.CachedCatalogProduct
import ru.oneklass.products.core.database.model.CachedCatalogVariant
import ru.oneklass.products.core.database.model.CatalogCacheAccount
import ru.oneklass.products.core.database.model.CatalogCacheScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId

class CatalogCacheIsolationTest {
    private val state = InMemoryCatalogState()
    private val store: CatalogCacheStore = CatalogCacheStoreImpl(
        dao = InMemoryCatalogCacheDao(state),
        transactionRunner = state
    )

    @Test
    fun `when same product and variant are cached in two channels then exact money and availability stay isolated`() =
        runTest {
            val usdScope = CatalogCacheScope(
                account = CatalogCacheAccount.Guest,
                storeId = StoreId("store-main"),
                channelSlug = "default-channel"
            )
            val plnScope = CatalogCacheScope(
                account = CatalogCacheAccount.Guest,
                storeId = StoreId("store-main"),
                channelSlug = "channel-pln"
            )
            val usdProduct = CachedCatalogProduct(
                productId = "UHJvZHVjdDo3Mg==",
                name = "Apple Juice",
                isAvailable = true,
                thumbnailUrl = "https://cdn.example/apple.png",
                variants = listOf(
                    CachedCatalogVariant(
                        variantId = "UHJvZHVjdFZhcmlhbnQ6MjAy",
                        name = "500ml",
                        price = Money(minorUnits = 199L, currency = CurrencyCode("USD"), scale = 2),
                        quantityAvailable = 12
                    )
                )
            )
            val plnProduct = CachedCatalogProduct(
                productId = "UHJvZHVjdDo3Mg==",
                name = "Apple Juice",
                isAvailable = false,
                thumbnailUrl = "https://cdn.example/apple-pln.png",
                variants = listOf(
                    CachedCatalogVariant(
                        variantId = "UHJvZHVjdFZhcmlhbnQ6MjAy",
                        name = "500ml",
                        price = Money(minorUnits = 599L, currency = CurrencyCode("PLN"), scale = 2),
                        quantityAvailable = 0
                    )
                )
            )

            store.replaceFirstPage(usdScope, page(products = listOf(usdProduct), updatedAt = 1000L))
            store.replaceFirstPage(plnScope, page(products = listOf(plnProduct), updatedAt = 2000L))

            val usdSnapshot = store.readSnapshot(usdScope)
            val plnSnapshot = store.readSnapshot(plnScope)
            assertNotNull(usdSnapshot)
            assertNotNull(plnSnapshot)
            assertEquals(
                Money(minorUnits = 199L, currency = CurrencyCode("USD"), scale = 2),
                usdSnapshot!!.products.single().variants.single().price
            )
            assertEquals(true, usdSnapshot.products.single().isAvailable)
            assertEquals(12, usdSnapshot.products.single().variants.single().quantityAvailable)
            assertEquals(
                Money(minorUnits = 599L, currency = CurrencyCode("PLN"), scale = 2),
                plnSnapshot!!.products.single().variants.single().price
            )
            assertEquals(false, plnSnapshot.products.single().isAvailable)
            assertEquals(0, plnSnapshot.products.single().variants.single().quantityAvailable)
        }

    @Test
    fun `when product exists only in one channel then another channel does not read it`() = runTest {
        val defaultChannel = CatalogCacheScope(
            account = CatalogCacheAccount.Guest,
            storeId = null,
            channelSlug = "default-channel"
        )
        val plnChannel = CatalogCacheScope(
            account = CatalogCacheAccount.Guest,
            storeId = null,
            channelSlug = "channel-pln"
        )
        store.replaceFirstPage(defaultChannel, page(products = listOf(sampleProduct("P1", "V1", 199L, "USD"))))

        assertNotNull(store.readSnapshot(defaultChannel))
        assertNull(store.readSnapshot(plnChannel))
    }

    @Test
    fun `when two users and guest cache data then caches are isolated and clearAccount wipes only target user`() =
        runTest {
            val user1 = CatalogCacheAccount.Authenticated(UserId("user-1"))
            val user2 = CatalogCacheAccount.Authenticated(UserId("user-2"))
            val user1Default = CatalogCacheScope(user1, StoreId("s1"), "default-channel")
            val user1Pln = CatalogCacheScope(user1, StoreId("s2"), "channel-pln", query = "juice")
            val user2Scope = CatalogCacheScope(user2, StoreId("s1"), "default-channel")
            val guestScope = CatalogCacheScope(CatalogCacheAccount.Guest, StoreId("s1"), "default-channel")

            store.replaceFirstPage(user1Default, page(products = listOf(sampleProduct("P1", "V1", 100L, "USD"))))
            store.replaceFirstPage(user1Pln, page(products = listOf(sampleProduct("P2", "V2", 200L, "PLN"))))
            store.replaceFirstPage(user2Scope, page(products = listOf(sampleProduct("P3", "V3", 300L, "USD"))))
            store.replaceFirstPage(guestScope, page(products = listOf(sampleProduct("P4", "V4", 400L, "USD"))))

            assertEquals("P1", store.readSnapshot(user1Default)?.products?.single()?.productId)
            assertEquals("P3", store.readSnapshot(user2Scope)?.products?.single()?.productId)
            assertEquals("P4", store.readSnapshot(guestScope)?.products?.single()?.productId)

            store.clearAccount(user1)

            assertNull(store.readSnapshot(user1Default))
            assertNull(store.readSnapshot(user1Pln))
            assertEquals("P3", store.readSnapshot(user2Scope)?.products?.single()?.productId)
            assertEquals("P4", store.readSnapshot(guestScope)?.products?.single()?.productId)
        }

    @Test
    fun `when two stores and null store share channel then caches remain isolated`() = runTest {
        val storeA = CatalogCacheScope(CatalogCacheAccount.Guest, StoreId("a"), "default-channel")
        val storeB = CatalogCacheScope(CatalogCacheAccount.Guest, StoreId("b"), "default-channel")
        val noStore = CatalogCacheScope(CatalogCacheAccount.Guest, null, "default-channel")

        store.replaceFirstPage(storeA, page(products = listOf(sampleProduct("PA", "VA", 111L, "RUB"))))
        store.replaceFirstPage(storeB, page(products = listOf(sampleProduct("PB", "VB", 222L, "RUB"))))
        store.replaceFirstPage(noStore, page(products = listOf(sampleProduct("PN", "VN", 333L, "RUB"))))

        assertEquals("PA", store.readSnapshot(storeA)?.products?.single()?.productId)
        assertEquals("PB", store.readSnapshot(storeB)?.products?.single()?.productId)
        assertEquals("PN", store.readSnapshot(noStore)?.products?.single()?.productId)
    }

    @Test
    fun `when query or sort key differs then caches remain isolated`() = runTest {
        val base = CatalogCacheScope(
            account = CatalogCacheAccount.Authenticated(UserId("user-1")),
            storeId = StoreId("a"),
            channelSlug = "default-channel",
            query = "apple",
            sortKey = "price_asc"
        )
        val otherQuery = base.copy(query = "milk")
        val otherSort = base.copy(sortKey = "name_desc")

        store.replaceFirstPage(base, page(products = listOf(sampleProduct("P1", "V1", 100L, "RUB"))))
        store.replaceFirstPage(otherQuery, page(products = listOf(sampleProduct("P2", "V2", 200L, "RUB"))))
        store.replaceFirstPage(otherSort, page(products = listOf(sampleProduct("P3", "V3", 300L, "RUB"))))

        assertEquals("P1", store.readSnapshot(base)?.products?.single()?.productId)
        assertEquals("P2", store.readSnapshot(otherQuery)?.products?.single()?.productId)
        assertEquals("P3", store.readSnapshot(otherSort)?.products?.single()?.productId)
    }

    @Test
    fun `when clearScope and clearAll run then only targeted entries are deleted`() = runTest {
        val scope1 = CatalogCacheScope(CatalogCacheAccount.Guest, StoreId("a"), "default-channel")
        val scope2 = CatalogCacheScope(
            CatalogCacheAccount.Authenticated(UserId("u1")),
            StoreId("b"),
            "channel-pln"
        )

        store.replaceFirstPage(scope1, page(products = listOf(sampleProduct("P1", "V1", 100L, "USD"))))
        store.replaceFirstPage(scope2, page(products = listOf(sampleProduct("P2", "V2", 200L, "PLN"))))

        store.clearScope(scope1)
        assertNull(store.readSnapshot(scope1))
        assertNotNull(store.readSnapshot(scope2))

        store.clearAll()
        assertNull(store.readSnapshot(scope2))
        assertEquals(0, state.metas.size)
        assertEquals(0, state.products.size)
        assertEquals(0, state.variants.size)
        assertEquals(0, state.pageEntries.size)
    }

    private fun sampleProduct(
        productId: String,
        variantId: String,
        minorUnits: Long,
        currency: String
    ): CachedCatalogProduct = CachedCatalogProduct(
        productId = productId,
        name = "Product $productId",
        isAvailable = true,
        thumbnailUrl = null,
        variants = listOf(
            CachedCatalogVariant(
                variantId = variantId,
                name = "Default",
                price = Money(minorUnits = minorUnits, currency = CurrencyCode(currency)),
                quantityAvailable = 5
            )
        )
    )

    private fun page(products: List<CachedCatalogProduct>, updatedAt: Long = 1000L): CachedCatalogPage =
        CachedCatalogPage(
            pageIndex = 0,
            products = products,
            pageCursor = null,
            nextCursor = null,
            hasNextPage = false,
            totalCount = products.size,
            updatedAtEpochMs = updatedAt
        )
}
