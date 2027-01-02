package ru.oneklass.products.feature.orders.impl.domain.usecase

import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.model.OrderAccessDeniedException
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryItemMeta
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary

class GetOrderHistoryPageUseCaseTest {
    private val buyer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = StoreId("store-1"),
        generation = SessionGeneration.INITIAL
    )
    private val session = object : SessionReader {
        override val access = MutableStateFlow<AccessScope?>(buyer)
    }
    private val pickup = OrderSummary(
        orderId = "T3JkZXI6MQ==",
        ownerId = buyer.userId,
        storeId = StoreId("store-1"),
        fulfillment = FulfillmentType.PICKUP,
        status = OrderStatus.Ready,
        total = Money.ofMinor(1250L, CurrencyCode("USD"))
    )

    @Test
    fun `when customer requests page with cursor then items cursor and visible metadata are returned defensively`() =
        runTest {
            val rows = mutableListOf(pickup)
            val meta = mutableMapOf(
                pickup.orderId to OrderHistoryItemMeta(
                    displayNumber = "1001",
                    createdAtIso = "2027-01-01T10:00:00+00:00",
                    lineCount = 2,
                    storeName = "1K Central"
                ),
                "orphan-order" to OrderHistoryItemMeta(displayNumber = "9999")
            )
            var capturedFirst: Int? = null
            var capturedCursor: String? = null

            val page = load(buyer, first = 10, afterCursor = "cur-0") { first, cursor ->
                capturedFirst = first
                capturedCursor = cursor
                Result.success(
                    OrderHistoryPage(
                        items = rows,
                        nextCursor = "cur-1",
                        hasNextPage = true,
                        totalCount = 15,
                        metadataByOrderId = meta
                    )
                )
            }.getOrThrow()
            rows.clear()
            meta.clear()

            assertEquals(10, capturedFirst)
            assertEquals("cur-0", capturedCursor)
            assertEquals(listOf(pickup), page.items)
            assertEquals("cur-1", page.nextCursor)
            assertTrue(page.hasNextPage)
            assertEquals(setOf(pickup.orderId), page.metadataByOrderId.keys)
            assertEquals("1001", page.metadataByOrderId[pickup.orderId]?.displayNumber)
        }

    @Test
    fun `when page contains foreign owner then entire page fails with access denied`() = runTest {
        val foreign = pickup.copy(orderId = "T3JkZXI6Mg==", ownerId = UserId("buyer-2"))

        val result = load(buyer) { _, _ ->
            Result.success(
                OrderHistoryPage(
                    items = listOf(pickup, foreign),
                    nextCursor = null,
                    hasNextPage = false
                )
            )
        }

        assertTrue(result.exceptionOrNull() is OrderAccessDeniedException)
    }

    @Test
    fun `when page size is non-positive then no repository call runs`() = runTest {
        for (invalidSize in listOf(0, -1, -20)) {
            val result = load(buyer, first = invalidSize) { _, _ ->
                error("Unexpected historyPage request")
            }
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test
    fun `when employee or stale session requests page then access is denied without repository call`() = runTest {
        val employee = buyer.switchAccount(
            UserId("staff-1"),
            UserRole.EMPLOYEE,
            StoreId("store-1"),
            setOf(StoreId("store-1"))
        )
        session.access.value = employee

        val staffResult = load(employee) { _, _ -> error("Unexpected historyPage request") }
        assertTrue(staffResult.exceptionOrNull() is SecurityException)

        val staleResult = load(buyer) { _, _ -> error("Unexpected historyPage request") }
        assertTrue(staleResult.exceptionOrNull() is SecurityException)
    }

    @Test
    fun `when account changes during page fetch then stale result is cancelled`() = runTest {
        val pending = async {
            load(buyer) { _, _ ->
                session.access.value = buyer.switchAccount(UserId("buyer-2"), UserRole.CUSTOMER, null)
                Result.success(
                    OrderHistoryPage(
                        items = listOf(pickup),
                        nextCursor = null,
                        hasNextPage = false
                    )
                )
            }
        }
        pending.join()

        assertTrue(pending.isCancelled)
    }

    @Test
    fun `when page is empty vs network fails then outcomes stay distinct`() = runTest {
        val ioError = IOException("offline")

        val empty = load(buyer) { _, _ ->
            Result.success(
                OrderHistoryPage(
                    items = emptyList(),
                    nextCursor = null,
                    hasNextPage = false,
                    totalCount = 0
                )
            )
        }.getOrThrow()
        val failed = load(buyer) { _, _ -> Result.failure(ioError) }

        assertTrue(empty.items.isEmpty())
        assertFalse(empty.hasNextPage)
        assertSame(ioError, failed.exceptionOrNull())
    }

    private suspend fun load(
        origin: AccessScope,
        first: Int = OrderRepository.DEFAULT_PAGE_SIZE,
        afterCursor: String? = null,
        read: suspend (Int, String?) -> Result<OrderHistoryPage>
    ): Result<OrderHistoryPage> {
        val repository = object : OrderRepository {
            override suspend fun historyPage(first: Int, afterCursor: String?): Result<OrderHistoryPage> =
                read(first, afterCursor)

            override suspend fun orderDetails(orderId: String): Result<CustomerOrderDetails> =
                error("Unexpected orderDetails")

            override suspend fun clearCache() = Unit

            override suspend fun history(): Result<List<OrderSummary>> = error("Unexpected history")

            override suspend fun order(orderId: String): Result<OrderSummary> = error("Unexpected order")
        }
        return GetOrderHistoryPageUseCaseImpl(session, repository)(origin, first, afterCursor)
    }
}
