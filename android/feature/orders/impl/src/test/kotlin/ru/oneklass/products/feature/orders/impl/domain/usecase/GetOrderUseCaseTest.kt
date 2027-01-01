package ru.oneklass.products.feature.orders.impl.domain.usecase

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

class GetOrderUseCaseTest {
    private val buyer = AccessScope(UserId("buyer"), UserRole.CUSTOMER, null, generation = SessionGeneration.INITIAL)
    private val session = object : SessionReader {
        override val access = MutableStateFlow<AccessScope?>(buyer)
    }
    private val summary = OrderSummary(
        "opaque=+/",
        buyer.userId,
        StoreId("one"),
        FulfillmentType.DELIVERY,
        OrderStatus.Unknown("FUTURE"),
        Money(100, CurrencyCode.RUB)
    )

    @Test
    fun `when the ID matches then the exact ID is requested and an unknown status stays safe`() = runTest {
        val detail = load(summary.orderId) { id ->
            assertEquals(summary.orderId, id)
            summary
        }.getOrThrow()

        assertEquals(summary, detail)
        assertFalse(detail.canRequestPickupCode(buyer))
    }

    @Test
    fun `when an unrelated order belongs to the same buyer then it is rejected`() = runTest {
        val result = load("other") { summary }

        assertTrue(result.exceptionOrNull() is SecurityException)
    }

    @Test
    fun `when an order belongs to someone else then its ID grants no access`() = runTest {
        val result = load(summary.orderId) { summary.copy(ownerId = UserId("other")) }

        assertTrue(result.exceptionOrNull() is SecurityException)
    }

    @Test
    fun `when the ID is blank then no request is sent`() = runTest {
        val result = load(" ") { error("Unexpected order request") }

        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `when sign out occurs during a request then details cannot reach the next screen`() = runTest {
        val pending = async {
            load(summary.orderId) {
                session.access.value = null
                summary
            }
        }
        pending.join()

        assertTrue(pending.isCancelled)
    }

    private suspend fun load(id: String, read: (String) -> OrderSummary): Result<OrderSummary> {
        val reader = object : OrderReader {
            override suspend fun history(): Result<List<OrderSummary>> = error("Unexpected history request")
            override suspend fun order(orderId: String): Result<OrderSummary> = Result.success(read(orderId))
        }
        return GetOrderUseCaseImpl(session, reader)(buyer, id)
    }
}
