package ru.oneklass.products.feature.orders.impl.presentation

import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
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
import ru.oneklass.products.feature.orders.impl.domain.usecase.GetOrderUseCaseImpl

@OptIn(ExperimentalCoroutinesApi::class)
class OrderDetailsViewModelTest {
    private val store = StoreId("a")
    private val buyer = AccessScope(UserId("buyer"), UserRole.CUSTOMER, null, generation = SessionGeneration.INITIAL)
    private val session = object : SessionReader {
        override val access = MutableStateFlow<AccessScope?>(buyer)
    }
    private val readyPickup = OrderSummary(
        "opaque=+/",
        buyer.userId,
        store,
        FulfillmentType.PICKUP,
        OrderStatus.Ready,
        Money(100, CurrencyCode.RUB)
    )
    private val requestedIds = mutableListOf<String>()
    private val opened = mutableListOf<AnalyticsScreen>()
    private var read: suspend (String) -> Result<OrderSummary> = { Result.success(readyPickup) }

    @Test
    fun `when starting with opaque ID then exact ID is sent and one screen event is recorded`() = runTest {
        withModel { model ->
            assertEquals(listOf("opaque=+/"), requestedIds)
            assertEquals(OrderLoadState(data = readyPickup), model.state.value)
            assertTrue(model.canRequestPickupCode)
            assertEquals(listOf(AnalyticsScreen("order_details")), opened)
        }
    }

    @Test
    fun `when refresh overlaps or repeats then no duplicate request runs and loading clears stale details`() = runTest {
        val firstGate = CompletableDeferred<OrderSummary>()
        read = { Result.success(firstGate.await()) }

        withModel { model ->
            model.onIntent(RefreshOrders)
            model.onIntent(RefreshOrders)
            runCurrent()

            assertEquals(listOf(readyPickup.orderId), requestedIds)
            assertTrue(model.state.value.loading)
            assertNull(model.state.value.data)
            assertFalse(model.canRequestPickupCode)

            firstGate.complete(readyPickup)
            runCurrent()
            assertEquals(OrderLoadState(data = readyPickup), model.state.value)
            assertTrue(model.canRequestPickupCode)

            val secondGate = CompletableDeferred<OrderSummary>()
            read = { Result.success(secondGate.await()) }
            model.onIntent(RefreshOrders)
            runCurrent()

            assertEquals(2, requestedIds.size)
            assertTrue(model.state.value.loading)
            assertNull(model.state.value.data)
            assertFalse(model.canRequestPickupCode)

            val issued = readyPickup.copy(status = OrderStatus.Issued)
            secondGate.complete(issued)
            runCurrent()

            assertEquals(OrderLoadState(data = issued), model.state.value)
            assertFalse(model.canRequestPickupCode)
            assertEquals(listOf(AnalyticsScreen("order_details")), opened)
        }
    }

    @Test
    fun `when order ID is blank then no request is sent and state is unavailable`() = runTest {
        for (blankId in listOf("", "   ")) {
            withModel(orderId = blankId) { model ->
                assertTrue(requestedIds.isEmpty())
                assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.UNAVAILABLE), model.state.value)
                assertFalse(model.canRequestPickupCode)
                assertFalse(model.state.value.toString().contains("Order ID required"))
            }
        }
    }

    @Test
    fun `when server returns mismatched ID then access is denied and previous summary is cleared`() = runTest {
        read = { Result.success(readyPickup.copy(orderId = "other-id")) }
        withModel { model ->
            assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.ACCESS_DENIED), model.state.value)
            assertNull(model.state.value.data)
            assertFalse(model.canRequestPickupCode)
        }

        read = { Result.success(readyPickup) }
        withModel { model ->
            assertTrue(model.canRequestPickupCode)

            read = { Result.success(readyPickup.copy(orderId = "other-id")) }
            model.onIntent(RefreshOrders)
            runCurrent()

            assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.ACCESS_DENIED), model.state.value)
            assertNull(model.state.value.data)
            assertFalse(model.canRequestPickupCode)
        }
    }

    @Test
    fun `when order belongs to another owner on start or refresh then access is denied without data`() = runTest {
        read = { Result.success(readyPickup.copy(ownerId = UserId("other"))) }
        withModel { model ->
            assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.ACCESS_DENIED), model.state.value)
            assertNull(model.state.value.data)
            assertFalse(model.canRequestPickupCode)
        }

        read = { Result.success(readyPickup) }
        withModel { model ->
            assertTrue(model.canRequestPickupCode)

            read = { Result.success(readyPickup.copy(ownerId = UserId("other"))) }
            model.onIntent(RefreshOrders)
            runCurrent()

            assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.ACCESS_DENIED), model.state.value)
            assertNull(model.state.value.data)
            assertFalse(model.canRequestPickupCode)
        }
    }

    @Test
    fun `when refresh loses network after ready pickup then details clear and explicit refresh recovers`() = runTest {
        withModel { model ->
            assertTrue(model.canRequestPickupCode)

            read = { throw IOException("private server message") }
            model.onIntent(RefreshOrders)
            runCurrent()

            assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.NETWORK), model.state.value)
            assertNull(model.state.value.data)
            assertFalse(model.canRequestPickupCode)
            assertFalse(model.state.value.toString().contains("private"))
            assertEquals(2, requestedIds.size)

            read = { Result.success(readyPickup) }
            model.onIntent(RefreshOrders)
            runCurrent()

            assertEquals(3, requestedIds.size)
            assertEquals(OrderLoadState(data = readyPickup), model.state.value)
            assertTrue(model.canRequestPickupCode)
        }
    }

    @Test
    fun `when order has unknown status or delivery fulfillment then summary stays visible without pickup code`() =
        runTest {
            val blockedSummaries = OrderStatus.knownStatuses
                .filterNot { it == OrderStatus.Ready }
                .map { readyPickup.copy(status = it) } +
                readyPickup.copy(status = OrderStatus.Unknown("FUTURE")) +
                readyPickup.copy(fulfillment = FulfillmentType.DELIVERY)

            read = { Result.success(blockedSummaries.first()) }
            withModel { model ->
                for (summary in blockedSummaries) {
                    read = { Result.success(summary) }
                    model.onIntent(RefreshOrders)
                    runCurrent()
                    assertEquals(OrderLoadState(data = summary), model.state.value)
                    assertFalse(model.canRequestPickupCode)
                    assertFalse(summary.canRequestPickupCode(buyer))
                }

                read = { Result.success(readyPickup) }
                model.onIntent(RefreshOrders)
                runCurrent()
                assertEquals(OrderLoadState(data = readyPickup), model.state.value)
                assertTrue(model.canRequestPickupCode)
            }
        }

    @Test
    fun `when starting with employee role or obsolete session then no request runs and access is denied`() = runTest {
        val employee = buyer.switchAccount(UserId("staff"), UserRole.EMPLOYEE, store, setOf(store))
        session.access.value = employee
        withModel(origin = employee) { model ->
            assertTrue(requestedIds.isEmpty())
            assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.ACCESS_DENIED), model.state.value)
            assertNull(model.state.value.data)
            assertFalse(model.canRequestPickupCode)
        }

        for (obsolete in listOf(buyer.switchStore(StoreId("other")), null)) {
            session.access.value = obsolete
            withModel(origin = buyer) { model ->
                assertTrue(requestedIds.isEmpty())
                assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.ACCESS_DENIED), model.state.value)
                assertNull(model.state.value.data)
                assertFalse(model.canRequestPickupCode)
            }
        }
    }

    @Test
    fun `when role changes to employee after ready load then details clear and refresh stays blocked`() = runTest {
        withModel { model ->
            assertTrue(model.canRequestPickupCode)

            session.access.value = buyer.switchAccount(buyer.userId, UserRole.EMPLOYEE, store, setOf(store))
            assertFalse(model.canRequestPickupCode)
            runCurrent()

            assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.ACCESS_DENIED), model.state.value)
            assertNull(model.state.value.data)
            assertFalse(model.canRequestPickupCode)

            model.onIntent(RefreshOrders)
            runCurrent()
            assertEquals(1, requestedIds.size)
            assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.ACCESS_DENIED), model.state.value)
        }

        session.access.value = buyer
        var stopped = false
        read = {
            try {
                awaitCancellation()
            } finally {
                stopped = true
            }
        }
        withModel { model ->
            assertTrue(model.state.value.loading)

            session.access.value = buyer.switchAccount(buyer.userId, UserRole.EMPLOYEE, store, setOf(store))
            runCurrent()

            assertTrue(stopped)
            assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.ACCESS_DENIED), model.state.value)
            assertNull(model.state.value.data)
            assertFalse(model.canRequestPickupCode)
        }
    }

    @Test
    fun `when logout interrupts a request then request is cancelled and details stay denied`() = runTest {
        withModel { model ->
            var stopped = false
            read = {
                try {
                    awaitCancellation()
                } finally {
                    stopped = true
                }
            }
            model.onIntent(RefreshOrders)
            runCurrent()

            session.access.value = null
            runCurrent()

            assertTrue(stopped)
            assertEquals(2, requestedIds.size)
            assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.ACCESS_DENIED), model.state.value)
            assertNull(model.state.value.data)
            assertFalse(model.state.value.loading)
            assertFalse(model.canRequestPickupCode)
        }
    }

    @Test
    fun `when cancellation occurs on start or refresh after ready then loading stops without stale data`() = runTest {
        read = { Result.failure(CancellationException("left")) }
        withModel { model ->
            assertEquals(OrderLoadState<OrderSummary>(), model.state.value)
            assertFalse(model.canRequestPickupCode)

            read = { Result.failure(IllegalStateException("private")) }
            model.onIntent(RefreshOrders)
            runCurrent()

            assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.UNAVAILABLE), model.state.value)
            assertFalse(model.state.value.toString().contains("private"))
        }

        read = { Result.success(readyPickup) }
        withModel { model ->
            assertTrue(model.canRequestPickupCode)

            read = { Result.failure(CancellationException("left")) }
            model.onIntent(RefreshOrders)
            runCurrent()

            assertEquals(OrderLoadState<OrderSummary>(), model.state.value)
            assertFalse(model.canRequestPickupCode)
        }
    }

    @Test
    fun `when same buyer signs in with a new generation then old model stays blocked and new model loads`() = runTest {
        withModel { oldModel ->
            assertEquals(OrderLoadState(data = readyPickup), oldModel.state.value)
            assertTrue(oldModel.canRequestPickupCode)

            session.access.value = null
            runCurrent()
            val relogin = buyer.switchAccount(buyer.userId, buyer.role, null)
            session.access.value = relogin
            oldModel.onIntent(RefreshOrders)
            runCurrent()

            assertEquals(1, requestedIds.size)
            assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.ACCESS_DENIED), oldModel.state.value)
            assertNull(oldModel.state.value.data)
            assertFalse(oldModel.canRequestPickupCode)

            val freshModel = createModel(relogin, readyPickup.orderId)
            try {
                runCurrent()
                assertEquals(2, requestedIds.size)
                assertEquals(OrderLoadState(data = readyPickup), freshModel.state.value)
                assertTrue(freshModel.canRequestPickupCode)
                assertEquals(OrderLoadState<OrderSummary>(error = OrderLoadError.ACCESS_DENIED), oldModel.state.value)
                assertFalse(oldModel.canRequestPickupCode)
            } finally {
                freshModel.viewModelScope.cancel()
                runCurrent()
            }
        }
    }

    private fun TestScope.withModel(
        origin: AccessScope = buyer,
        orderId: String = readyPickup.orderId,
        check: (OrderDetailsViewModel) -> Unit
    ) {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = createModel(origin, orderId)
            try {
                runCurrent()
                check(model)
            } finally {
                model.viewModelScope.cancel()
                runCurrent()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun createModel(origin: AccessScope, orderId: String): OrderDetailsViewModel {
        val reader = object : OrderReader {
            override suspend fun history(): Result<List<OrderSummary>> = error("Unexpected history request")

            override suspend fun order(orderId: String): Result<OrderSummary> {
                requestedIds.add(orderId)
                return read(orderId)
            }
        }
        return OrderDetailsViewModel(
            origin = origin,
            orderId = orderId,
            session = session,
            analytics = AnalyticsTracker { opened.add(it) },
            order = GetOrderUseCaseImpl(session, reader)
        )
    }
}
