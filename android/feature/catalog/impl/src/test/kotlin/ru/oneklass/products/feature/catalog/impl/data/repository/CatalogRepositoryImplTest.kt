package ru.oneklass.products.feature.catalog.impl.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.database.model.CatalogCacheAccount
import ru.oneklass.products.core.database.model.CatalogCacheScope
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.exception.SaleorGraphQlError
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogCategoryInfo
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataErrorReason
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogNetworkErrorKind
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogNetworkException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.impl.data.FakeSaleorGraphQlClient
import ru.oneklass.products.feature.catalog.impl.data.FakeSaleorReply
import ru.oneklass.products.feature.catalog.impl.data.InMemoryCatalogCacheStore

class CatalogRepositoryImplTest {
    private val customerOne = AccessScope(
        userId = UserId("customer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = StoreId("store-1"),
        allowedStoreIds = setOf(StoreId("store-1")),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when first page succeeds then fresh result allows ordering and persists to scoped cache`() = runTest {
        val cacheStore = InMemoryCatalogCacheStore()
        val client = FakeSaleorGraphQlClient {
            FakeSaleorReply.JsonData(
                singleProductJson("P:1", "V:1", "Apple Juice", "1.99", "USD", nextCursor = "c1")
            )
        }
        val repository = CatalogRepositoryImpl(client = client, cacheStore = cacheStore, clock = { 5000L })
        val request = CatalogPageRequest(channelSlug = "default-channel")

        val result = repository.getPage(customerOne, request).getOrThrow()

        assertFalse(result.isStale)
        assertTrue(result.allowsOrdering)
        assertEquals(5000L, result.updatedAtEpochMs)
        assertEquals("c1", result.nextCursor)
        assertTrue(result.hasNextPage)
        assertTrue(result.products.single().canOrder)
        assertFalse(client.executedOperations.single().requiresAuth)

        val expectedScope = CatalogCacheScope(
            account = CatalogCacheAccount.Authenticated(customerOne.userId),
            storeId = customerOne.activeStoreId,
            channelSlug = "default-channel"
        )
        val snapshot = cacheStore.readSnapshot(expectedScope)
        assertNotNull(snapshot)
        assertEquals(listOf("P:1"), snapshot!!.products.map { it.productId })
    }

    @Test
    fun `when first page fails with network error then current scope stale cache returns without ordering`() = runTest {
        val cacheStore = InMemoryCatalogCacheStore()
        var nextReply: FakeSaleorReply = FakeSaleorReply.JsonData(
            singleProductJson("P:1", "V:1", "Apple Juice", "1.99", "USD", nextCursor = "c1")
        )
        val client = FakeSaleorGraphQlClient { nextReply }
        val repository = CatalogRepositoryImpl(client = client, cacheStore = cacheStore, clock = { 7000L })
        val request = CatalogPageRequest(channelSlug = "default-channel")

        repository.getPage(customerOne, request).getOrThrow()

        val transientErrors = listOf(
            SaleorNetworkError.Timeout,
            SaleorNetworkError.NetworkUnavailable,
            SaleorNetworkError.ServerError(503)
        )
        for (error in transientErrors) {
            nextReply = FakeSaleorReply.Failure(error)
            val fallback = repository.getPage(customerOne, request).getOrThrow()

            assertTrue(fallback.isStale)
            assertFalse(fallback.allowsOrdering)
            assertEquals(7000L, fallback.updatedAtEpochMs)
            assertEquals(listOf("P:1"), fallback.products.map { it.productId })
            assertEquals(
                Money.ofMinor(199L, CurrencyCode("USD")),
                fallback.products.single().variants.single().price
            )
            assertFalse(fallback.products.single().canOrder)
            assertFalse(fallback.products.single().variants.single().canOrder)
            assertNull(fallback.products.single().resolveVariantForCart())
        }
    }

    @Test
    fun `when first page fails offline then cache from another channel user store or query is never returned`() =
        runTest {
            val cacheStore = InMemoryCatalogCacheStore()
            var online = true
            val client = FakeSaleorGraphQlClient {
                if (online) {
                    FakeSaleorReply.JsonData(singleProductJson("P:1", "V:1", "Apple Juice", "1.99", "USD"))
                } else {
                    FakeSaleorReply.Failure(SaleorNetworkError.NetworkUnavailable)
                }
            }
            val repository = CatalogRepositoryImpl(client = client, cacheStore = cacheStore, clock = { 1000L })

            repository.getPage(customerOne, CatalogPageRequest(channelSlug = "default-channel")).getOrThrow()
            online = false

            val otherChannel = repository.getPage(customerOne, CatalogPageRequest(channelSlug = "channel-pln"))
            val guest = repository.getPage(null, CatalogPageRequest(channelSlug = "default-channel"))
            val otherUser = repository.getPage(
                customerOne.switchAccount(UserId("customer-2"), UserRole.CUSTOMER, StoreId("store-1")),
                CatalogPageRequest(channelSlug = "default-channel")
            )
            val otherStore = repository.getPage(
                customerOne.switchStore(StoreId("store-2")),
                CatalogPageRequest(channelSlug = "default-channel")
            )
            val otherQuery = repository.getPage(
                customerOne,
                CatalogPageRequest(channelSlug = "default-channel", query = "juice")
            )

            for (attempt in listOf(otherChannel, guest, otherUser, otherStore, otherQuery)) {
                assertTrue(attempt.isFailure)
                val exception = attempt.exceptionOrNull() as CatalogNetworkException
                assertEquals(CatalogNetworkErrorKind.NETWORK_UNAVAILABLE, exception.kind)
            }
        }

    @Test
    fun `when second page fails with network error then first cached page remains intact and error is returned`() =
        runTest {
            val cacheStore = InMemoryCatalogCacheStore()
            var failNext = false
            val client = FakeSaleorGraphQlClient {
                if (failNext) {
                    FakeSaleorReply.Failure(SaleorNetworkError.Timeout)
                } else {
                    FakeSaleorReply.JsonData(
                        singleProductJson("P:1", "V:1", "First Page Item", "1.99", "USD", nextCursor = "c1")
                    )
                }
            }
            val repository = CatalogRepositoryImpl(client = client, cacheStore = cacheStore, clock = { 1000L })
            val page0Request = CatalogPageRequest(channelSlug = "default-channel", pageIndex = 0)
            val page1Request = CatalogPageRequest(channelSlug = "default-channel", pageIndex = 1, afterCursor = "c1")

            repository.getPage(customerOne, page0Request).getOrThrow()
            failNext = true

            val page1Result = repository.getPage(customerOne, page1Request)

            assertTrue(page1Result.isFailure)
            assertEquals(
                CatalogNetworkErrorKind.TIMEOUT,
                (page1Result.exceptionOrNull() as CatalogNetworkException).kind
            )
            val scope = CatalogCacheScope(
                account = CatalogCacheAccount.Authenticated(customerOne.userId),
                storeId = customerOne.activeStoreId,
                channelSlug = "default-channel"
            )
            val snapshot = cacheStore.readSnapshot(scope)!!
            assertEquals(listOf(0), snapshot.pages.map { it.pageIndex })
            assertEquals(listOf("P:1"), snapshot.products.map { it.productId })
            assertEquals("c1", snapshot.nextCursor)
            assertTrue(snapshot.hasNextPage)
        }

    @Test
    fun `when second page succeeds then both pages are preserved in cache`() = runTest {
        val cacheStore = InMemoryCatalogCacheStore()
        var currentTime = 1000L
        val client = FakeSaleorGraphQlClient { operation ->
            if (operation.variables["after"] == null) {
                FakeSaleorReply.JsonData(
                    singleProductJson("P:1", "V:1", "First", "1.99", "USD", nextCursor = "c1", totalCount = 2)
                )
            } else {
                FakeSaleorReply.JsonData(
                    singleProductJson("P:2", "V:2", "Second", "2.99", "USD", nextCursor = null, totalCount = 2)
                )
            }
        }
        val repository = CatalogRepositoryImpl(client = client, cacheStore = cacheStore, clock = { currentTime })

        repository.getPage(null, CatalogPageRequest(channelSlug = "default-channel", pageIndex = 0)).getOrThrow()
        currentTime = 2000L
        val page1 = repository.getPage(
            null,
            CatalogPageRequest(channelSlug = "default-channel", pageIndex = 1, afterCursor = "c1")
        ).getOrThrow()

        assertFalse(page1.hasNextPage)
        assertEquals(listOf("P:2"), page1.products.map { it.productId })
        val guestScope = CatalogCacheScope(CatalogCacheAccount.Guest, null, "default-channel")
        val snapshot = cacheStore.readSnapshot(guestScope)!!
        assertEquals(listOf(0, 1), snapshot.pages.map { it.pageIndex })
        assertEquals(listOf("P:1", "P:2"), snapshot.products.map { it.productId })
    }

    @Test
    fun `when second page mixes currency with cached first page then request fails without corrupting cache`() =
        runTest {
            val cacheStore = InMemoryCatalogCacheStore()
            val client = FakeSaleorGraphQlClient { operation ->
                if (operation.variables["after"] == null) {
                    FakeSaleorReply.JsonData(singleProductJson("P:1", "V:1", "First", "1.99", "USD", nextCursor = "c1"))
                } else {
                    FakeSaleorReply.JsonData(singleProductJson("P:2", "V:2", "Second", "5.99", "PLN"))
                }
            }
            val repository = CatalogRepositoryImpl(client = client, cacheStore = cacheStore, clock = { 1000L })

            repository.getPage(customerOne, CatalogPageRequest(channelSlug = "default-channel")).getOrThrow()
            val page1 = repository.getPage(
                customerOne,
                CatalogPageRequest(channelSlug = "default-channel", pageIndex = 1, afterCursor = "c1")
            )

            assertTrue(page1.isFailure)
            assertEquals(
                CatalogDataErrorReason.MIXED_CURRENCY,
                (page1.exceptionOrNull() as CatalogDataException).reason
            )
            val scope = CatalogCacheScope(
                account = CatalogCacheAccount.Authenticated(customerOne.userId),
                storeId = customerOne.activeStoreId,
                channelSlug = "default-channel"
            )
            assertEquals(listOf("P:1"), cacheStore.readSnapshot(scope)!!.products.map { it.productId })
        }

    @Test
    fun `when graphql error occurs then stale cache does not mask contract error`() = runTest {
        val cacheStore = InMemoryCatalogCacheStore()
        var reply: FakeSaleorReply = FakeSaleorReply.JsonData(
            singleProductJson("P:1", "V:1", "Apple Juice", "1.99", "USD")
        )
        val client = FakeSaleorGraphQlClient { reply }
        val repository = CatalogRepositoryImpl(client = client, cacheStore = cacheStore, clock = { 1000L })
        val request = CatalogPageRequest(channelSlug = "default-channel")

        repository.getPage(customerOne, request).getOrThrow()

        reply = FakeSaleorReply.Failure(
            SaleorNetworkError.GraphQlErrors(
                listOf(SaleorGraphQlError("CHANNEL_NOT_FOUND", listOf("products"), "Missing"))
            )
        )
        val graphQlFailure = repository.getPage(customerOne, request)
        assertTrue(graphQlFailure.isFailure)
        assertEquals(
            CatalogNetworkErrorKind.GRAPHQL_ERROR,
            (graphQlFailure.exceptionOrNull() as CatalogNetworkException).kind
        )
    }

    @Test
    fun `when first page is empty then empty snapshot is cached and returned stale when offline`() = runTest {
        val cacheStore = InMemoryCatalogCacheStore()
        var online = true
        val emptyJson = """
            {
              "products": {
                "totalCount": 0,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": []
              }
            }
        """.trimIndent()
        val client = FakeSaleorGraphQlClient {
            if (online) {
                FakeSaleorReply.JsonData(emptyJson)
            } else {
                FakeSaleorReply.Failure(SaleorNetworkError.NetworkUnavailable)
            }
        }
        val repository = CatalogRepositoryImpl(client = client, cacheStore = cacheStore, clock = { 3000L })
        val request = CatalogPageRequest(channelSlug = "default-channel", query = "rare-item")

        val freshEmpty = repository.getPage(null, request).getOrThrow()
        assertTrue(freshEmpty.products.isEmpty())
        assertFalse(freshEmpty.isStale)
        assertTrue(freshEmpty.allowsOrdering)

        online = false
        val staleEmpty = repository.getPage(null, request).getOrThrow()
        assertTrue(staleEmpty.products.isEmpty())
        assertTrue(staleEmpty.isStale)
        assertFalse(staleEmpty.allowsOrdering)
        assertEquals(0, staleEmpty.totalCount)
    }

    @Test
    fun `when shouldPersist returns false on stale generation then response does not pollute cache`() = runTest {
        val cacheStore = InMemoryCatalogCacheStore()
        val client = FakeSaleorGraphQlClient {
            FakeSaleorReply.JsonData(singleProductJson("P:1", "V:1", "Stale Gen Item", "1.99", "USD"))
        }
        val repository = CatalogRepositoryImpl(client = client, cacheStore = cacheStore, clock = { 5000L })
        val request = CatalogPageRequest(channelSlug = "default-channel")

        repository.getPage(customerOne, request, shouldPersist = { false }).getOrThrow()

        val scope = CatalogCacheScope(
            account = CatalogCacheAccount.Authenticated(customerOne.userId),
            storeId = customerOne.activeStoreId,
            channelSlug = "default-channel"
        )
        assertNull(cacheStore.readSnapshot(scope))
    }

    @Test
    fun `when network call throws CancellationException then repository rethrows it`() = runTest {
        val repository = CatalogRepositoryImpl(
            client = FakeSaleorGraphQlClient { throw CancellationException("cancelled") },
            cacheStore = InMemoryCatalogCacheStore()
        )

        var caughtCancellation = false
        try {
            repository.getPage(customerOne, CatalogPageRequest(channelSlug = "default-channel"))
        } catch (_: CancellationException) {
            caughtCancellation = true
        }

        assertTrue(caughtCancellation)
    }

    @Test
    fun `when getCategories runs then non-empty categories are mapped and network failure propagates cleanly`() =
        runTest {
            var fail = false
            val client = FakeSaleorGraphQlClient {
                if (fail) {
                    FakeSaleorReply.Failure(SaleorNetworkError.NetworkUnavailable)
                } else {
                    FakeSaleorReply.JsonData(
                        """
                        {
                          "categories": {
                            "edges": [
                              { "node": { "id": "cat-drinks", "name": "Drinks", "products": { "totalCount": 4 } } },
                              { "node": { "id": "cat-empty", "name": "Empty", "products": { "totalCount": 0 } } }
                            ]
                          }
                        }
                        """.trimIndent()
                    )
                }
            }
            val repository = CatalogRepositoryImpl(client = client, cacheStore = InMemoryCatalogCacheStore())

            val categories = repository.getCategories("default-channel").getOrThrow()
            assertEquals(listOf(CatalogCategoryInfo("cat-drinks", "Drinks")), categories)

            fail = true
            val failure = repository.getCategories("default-channel")
            assertTrue(failure.isFailure)
            assertEquals(
                CatalogNetworkErrorKind.NETWORK_UNAVAILABLE,
                (failure.exceptionOrNull() as CatalogNetworkException).kind
            )
        }

    @Test
    fun `when category filter is active then Room cache scope is isolated from unfiltered catalog`() = runTest {
        val cacheStore = InMemoryCatalogCacheStore()
        var online = true
        val client = FakeSaleorGraphQlClient { operation ->
            if (!online) {
                FakeSaleorReply.Failure(SaleorNetworkError.NetworkUnavailable)
            } else if (operation.variables["filter"] != null) {
                FakeSaleorReply.JsonData(singleProductJson("P:cat", "V:cat", "Category Drink", "2.50", "USD"))
            } else {
                FakeSaleorReply.JsonData(singleProductJson("P:all", "V:all", "All Products Item", "1.99", "USD"))
            }
        }
        val repository = CatalogRepositoryImpl(client = client, cacheStore = cacheStore, clock = { 2000L })
        val allRequest = CatalogPageRequest(channelSlug = "default-channel")
        val catRequest = CatalogPageRequest(channelSlug = "default-channel", categoryId = "cat-drinks")

        repository.getPage(customerOne, allRequest).getOrThrow()
        repository.getPage(customerOne, catRequest).getOrThrow()

        online = false
        val staleAll = repository.getPage(customerOne, allRequest).getOrThrow()
        val staleCat = repository.getPage(customerOne, catRequest).getOrThrow()
        val otherCat = repository.getPage(
            customerOne,
            CatalogPageRequest(channelSlug = "default-channel", categoryId = "cat-bakery")
        )

        assertEquals(listOf("P:all"), staleAll.products.map { it.productId })
        assertEquals(listOf("P:cat"), staleCat.products.map { it.productId })
        assertTrue(staleAll.isStale)
        assertTrue(staleCat.isStale)
        assertTrue(otherCat.isFailure)
    }

    private fun singleProductJson(
        productId: String,
        variantId: String,
        name: String,
        amount: String,
        currency: String,
        nextCursor: String? = null,
        totalCount: Int = 1
    ): String {
        val cursorJson = nextCursor?.let { "\"$it\"" } ?: "null"
        val hasNext = nextCursor != null
        return """
            {
              "products": {
                "totalCount": $totalCount,
                "pageInfo": { "hasNextPage": $hasNext, "endCursor": $cursorJson },
                "edges": [
                  {
                    "node": {
                      "id": "$productId",
                      "name": "$name",
                      "isAvailable": true,
                      "thumbnail": { "url": "https://cdn.example/$productId.png" },
                      "variants": [
                        {
                          "id": "$variantId",
                          "name": "Default",
                          "quantityAvailable": 10,
                          "pricing": { "price": { "gross": { "amount": $amount, "currency": "$currency" } } }
                        }
                      ]
                    }
                  }
                ]
              }
            }
        """.trimIndent()
    }
}
