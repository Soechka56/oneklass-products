package ru.oneklass.products.feature.orders.api.domain.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole

class OrderReaderTest {
    private val store = StoreId("store")
    private val owner = AccessScope(UserId("buyer"), UserRole.CUSTOMER, store, generation = SessionGeneration.INITIAL)
    private val ready = OrderSummary(
        "order",
        owner.userId,
        store,
        FulfillmentType.PICKUP,
        OrderStatus.Ready,
        Money(12000, CurrencyCode.RUB)
    )

    @Test
    fun `when viewing a ready order then only pickup permits a code request`() {
        val delivery = ready.copy(fulfillment = FulfillmentType.DELIVERY)

        assertTrue(ready.canRequestPickupCode(owner))
        assertTrue(delivery.isVisibleTo(owner))
        assertFalse(delivery.canRequestPickupCode(owner))
    }

    @Test
    fun `when an order is not ready or status is unknown then pickup code is blocked`() {
        val statuses = OrderStatus.knownStatuses.filterNot { it == OrderStatus.Ready } + OrderStatus.Unknown("NEW")

        for (status in statuses) {
            assertFalse(ready.copy(status = status).canRequestPickupCode(owner))
        }
    }

    @Test
    fun `when the current user is not the customer owner then history data and code are blocked`() {
        val other = owner.switchAccount(UserId("other"), UserRole.CUSTOMER, store)
        val employee = owner.switchAccount(owner.userId, UserRole.EMPLOYEE, store, setOf(store))

        for (scope in listOf(other, employee, null)) {
            assertFalse(ready.isVisibleTo(scope))
            assertFalse(ready.canRequestPickupCode(scope))
        }
    }

    @Test
    fun `when order ID is missing then no summary can be created`() {
        assertThrows(IllegalArgumentException::class.java) { ready.copy(orderId = " ") }
    }
}
