package ru.oneklass.products.feature.orders.impl.domain.usecase

import java.io.IOException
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
import ru.oneklass.products.feature.orders.api.domain.repository.OrderReader
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary

class GetOrderHistoryUseCaseTest {
    private val buyer = AccessScope(UserId("buyer"), UserRole.CUSTOMER, null, generation = SessionGeneration.INITIAL)
    private val session = object : SessionReader {
        override val access = MutableStateFlow<AccessScope?>(buyer)
    }
    private val pickup = OrderSummary(
        "pickup",
        buyer.userId,
        StoreId("one"),
        FulfillmentType.PICKUP,
        OrderStatus.Ready,
        Money(100, CurrencyCode.RUB)
    )

    @Test
    fun `when the buyer has orders at different stores then preserve both methods and server order`() = runTest {
        val delivery = pickup.copy(orderId = "next", storeId = StoreId("two"), fulfillment = FulfillmentType.DELIVERY)
        val rows = mutableListOf(delivery, pickup)

        val history = load(buyer) { Result.success(rows) }.getOrThrow()
        rows.clear()

        assertEquals(listOf(delivery, pickup), history)
    }

    @Test
    fun `when a mixed response contains another buyer then reject the entire list`() = runTest {
        val foreign = pickup.copy(orderId = "private", ownerId = UserId("other"))
        val result = load(buyer) { Result.success(listOf(pickup, foreign)) }

        assertTrue(result.exceptionOrNull() is SecurityException)
    }

    @Test
    fun `when the employee opens history then no orders are fetched`() = runTest {
        val employee = buyer.switchAccount(UserId("staff"), UserRole.EMPLOYEE, null)
        session.access.value = employee

        val result = load(employee) { error("Unexpected history request") }

        assertTrue(result.exceptionOrNull() is SecurityException)
    }

    @Test
    fun `when there are no orders then empty history is distinct from a network failure`() = runTest {
        val error = IOException()
        val empty = load(buyer) { Result.success(emptyList()) }
        val failed = load(buyer) { Result.failure(error) }

        assertTrue(empty.getOrThrow().isEmpty())
        assertSame(error, failed.exceptionOrNull())
    }

    private suspend fun load(
        origin: AccessScope,
        read: suspend () -> Result<List<OrderSummary>>
    ): Result<List<OrderSummary>> {
        val reader = object : OrderReader {
            override suspend fun history(): Result<List<OrderSummary>> = read()
            override suspend fun order(orderId: String): Result<OrderSummary> = error("Unexpected order request")
        }
        return GetOrderHistoryUseCaseImpl(session, reader)(origin)
    }
}
