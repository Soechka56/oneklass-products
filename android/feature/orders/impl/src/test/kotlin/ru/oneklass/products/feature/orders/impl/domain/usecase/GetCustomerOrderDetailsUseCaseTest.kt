package ru.oneklass.products.feature.orders.impl.domain.usecase

import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyState
import ru.oneklass.products.feature.orders.api.domain.model.OrderDeliveryInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage
import ru.oneklass.products.feature.orders.api.domain.model.OrderLineItem
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentState
import ru.oneklass.products.feature.orders.api.domain.model.OrderPickupReadiness
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary

class GetCustomerOrderDetailsUseCaseTest {
    private val buyer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = StoreId("store-1"),
        generation = SessionGeneration.INITIAL
    )
    private val session = object : SessionReader {
        override val access = MutableStateFlow<AccessScope?>(buyer)
    }
    private val usd = CurrencyCode("USD")

    @Test
    fun `when server returns matching order for current customer then details and defensive line copy succeed`() =
        runTest {
            val mutableLines = mutableListOf(sampleLine())
            val details = sampleDetails(orderId = "T3JkZXI6NDQ=", ownerId = buyer.userId, lines = mutableLines)
            var requestedId: String? = null

            val result = load(buyer, "T3JkZXI6NDQ=") { id ->
                requestedId = id
                Result.success(details)
            }.getOrThrow()
            mutableLines.clear()

            assertEquals("T3JkZXI6NDQ=", requestedId)
            assertEquals("T3JkZXI6NDQ=", result.summary.orderId)
            assertEquals("1044", result.number)
            assertEquals(1, result.lines.size)
        }

    @Test
    fun `when orderId is blank then no repository request is sent`() = runTest {
        for (blank in listOf("", "   ")) {
            val result = load(buyer, blank) { error("Unexpected orderDetails request") }
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test
    fun `when server returns mismatched orderId or foreign owner then access denied fails closed`() = runTest {
        val mismatchedId = load(buyer, "T3JkZXI6MQ==") {
            Result.success(sampleDetails(orderId = "T3JkZXI6Mg==", ownerId = buyer.userId))
        }
        assertTrue(mismatchedId.exceptionOrNull() is OrderAccessDeniedException)

        val foreignOwner = load(buyer, "T3JkZXI6MQ==") {
            Result.success(sampleDetails(orderId = "T3JkZXI6MQ==", ownerId = UserId("buyer-2")))
        }
        assertTrue(foreignOwner.exceptionOrNull() is OrderAccessDeniedException)
    }

    @Test
    fun `when employee or stale scope requests details then access is denied without calling repository`() = runTest {
        val employee = buyer.switchAccount(
            UserId("staff-1"),
            UserRole.EMPLOYEE,
            StoreId("store-1"),
            setOf(StoreId("store-1"))
        )
        session.access.value = employee

        assertTrue(load(employee, "T3JkZXI6MQ==") { error("Unexpected call") }.exceptionOrNull() is SecurityException)
        assertTrue(load(buyer, "T3JkZXI6MQ==") { error("Unexpected call") }.exceptionOrNull() is SecurityException)
    }

    @Test
    fun `when logout happens during details load then response is cancelled`() = runTest {
        val pending = async {
            load(buyer, "T3JkZXI6MQ==") {
                session.access.value = null
                Result.success(sampleDetails(orderId = "T3JkZXI6MQ==", ownerId = buyer.userId))
            }
        }
        pending.join()

        assertTrue(pending.isCancelled)
    }

    @Test
    fun `when repository fails with IOException then failure propagates cleanly`() = runTest {
        val ioError = IOException("timeout")
        val result = load(buyer, "T3JkZXI6MQ==") { Result.failure(ioError) }

        assertSame(ioError, result.exceptionOrNull())
    }

    private fun sampleLine(): OrderLineItem = OrderLineItem(
        lineId = "line-1",
        productName = "Milk",
        variantName = "1L",
        orderedQuantity = 2,
        fulfilledQuantity = 1,
        unitPrice = Money.ofMinor(250L, usd),
        totalPrice = Money.ofMinor(500L, usd)
    )

    private fun sampleDetails(
        orderId: String,
        ownerId: UserId,
        lines: List<OrderLineItem> = listOf(sampleLine())
    ): CustomerOrderDetails = CustomerOrderDetails(
        summary = OrderSummary(
            orderId = orderId,
            ownerId = ownerId,
            storeId = StoreId("store-1"),
            fulfillment = FulfillmentType.PICKUP,
            status = OrderStatus.Picking,
            total = Money.ofMinor(500L, usd)
        ),
        number = "1044",
        createdAtIso = "2027-01-01T10:00:00+00:00",
        subtotal = Money.ofMinor(500L, usd),
        total = Money.ofMinor(500L, usd),
        currency = usd,
        lines = lines,
        delivery = OrderDeliveryInfo(FulfillmentType.PICKUP, StoreId("store-1"), storeName = "1K Central"),
        payment = OrderPaymentInfo(state = OrderPaymentState.PAID, isPaid = true),
        assembly = OrderAssemblyInfo(OrderAssemblyState.IN_PROGRESS, 2, 1),
        pickupReadiness = OrderPickupReadiness.NOT_READY
    )

    private suspend fun load(
        origin: AccessScope,
        orderId: String,
        read: suspend (String) -> Result<CustomerOrderDetails>
    ): Result<CustomerOrderDetails> {
        val repository = object : OrderRepository {
            override suspend fun historyPage(first: Int, afterCursor: String?): Result<OrderHistoryPage> =
                error("Unexpected historyPage")

            override suspend fun orderDetails(orderId: String): Result<CustomerOrderDetails> = read(orderId)

            override suspend fun clearCache() = Unit

            override suspend fun history(): Result<List<OrderSummary>> = error("Unexpected history")

            override suspend fun order(orderId: String): Result<OrderSummary> = error("Unexpected order")
        }
        return GetCustomerOrderDetailsUseCaseImpl(session, repository)(origin, orderId)
    }
}
