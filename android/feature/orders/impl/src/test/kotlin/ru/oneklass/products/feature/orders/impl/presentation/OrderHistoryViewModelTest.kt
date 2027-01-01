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
import ru.oneklass.products.feature.orders.impl.domain.usecase.GetOrderHistoryUseCaseImpl

@OptIn(ExperimentalCoroutinesApi::class)
class OrderHistoryViewModelTest {
    private val buyer = AccessScope(UserId("buyer"), UserRole.CUSTOMER, null, generation = SessionGeneration.INITIAL)
    private val session = object : SessionReader {
        override val access = MutableStateFlow<AccessScope?>(buyer)
    }
    private val row = OrderSummary(
        "opaque",
        buyer.userId,
        StoreId("a"),
        FulfillmentType.PICKUP,
        OrderStatus.Ready,
        Money(100, CurrencyCode.RUB)
    )
    private var calls = 0
    private val opened = mutableListOf<AnalyticsScreen>()
    private var read: suspend () -> Result<List<OrderSummary>> = { Result.success(listOf(row)) }

    @Test
    fun `when repeated refresh overlaps loading then a single request records one screen opening`() = runTest {
        val gate = CompletableDeferred<List<OrderSummary>>()
        read = { Result.success(gate.await()) }
        withModel { model ->
            model.onIntent(RefreshOrders)
            model.onIntent(RefreshOrders)
            runCurrent()

            assertEquals(1, calls)
            assertTrue(model.state.value.loading)
            gate.complete(emptyList())
            runCurrent()
            assertEquals(OrderLoadState(data = emptyList<OrderSummary>()), model.state.value)
            assertEquals(listOf(AnalyticsScreen("order_history")), opened)
        }
    }

    @Test
    fun `when refresh loses network then keep history and retry only on intent`() = runTest {
        withModel { model ->
            read = { throw IOException("private server message") }
            model.onIntent(RefreshOrders)
            runCurrent()

            assertEquals(OrderLoadState(data = listOf(row), error = OrderLoadError.NETWORK), model.state.value)
            assertEquals(2, calls)
            read = { Result.success(emptyList()) }
            model.onIntent(RefreshOrders)
            runCurrent()
            assertEquals(3, calls)
            assertEquals(OrderLoadState(data = emptyList<OrderSummary>()), model.state.value)
        }
    }

    @Test
    fun `when a refresh contains another owner then even previously visible rows disappear`() = runTest {
        withModel { model ->
            read = { Result.success(listOf(row.copy(ownerId = UserId("other")))) }
            model.onIntent(RefreshOrders)
            runCurrent()
            assertEquals(OrderLoadError.ACCESS_DENIED, model.state.value.error)
            assertNull(model.state.value.data)
        }
    }

    @Test
    fun `when logout interrupts a refresh then cancel it and never reload from this model`() = runTest {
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
            session.access.value = buyer.switchAccount(buyer.userId, buyer.role, null)
            model.onIntent(RefreshOrders)
            runCurrent()

            assertEquals(2, calls)
            assertEquals(OrderLoadError.ACCESS_DENIED, model.state.value.error)
            assertNull(model.state.value.data)
            assertFalse(model.state.value.loading)
        }
    }

    @Test
    fun `when cancellation is reported then loading stops without showing a failure`() = runTest {
        read = { Result.failure(CancellationException("left")) }
        withModel { model ->
            assertFalse(model.state.value.loading)
            assertNull(model.state.value.error)
            read = { Result.failure(IllegalStateException("private")) }
            model.onIntent(RefreshOrders)
            runCurrent()
            assertEquals(OrderLoadError.UNAVAILABLE, model.state.value.error)
            assertFalse(model.state.value.toString().contains("private"))
        }
    }

    @Test
    fun `when the starting scope is already obsolete then no load occurs`() = runTest {
        session.access.value = buyer.switchStore(StoreId("other"))
        withModel { model ->
            assertEquals(0, calls)
            assertEquals(OrderLoadError.ACCESS_DENIED, model.state.value.error)
        }
    }

    private fun TestScope.withModel(check: (OrderHistoryViewModel) -> Unit) {
        val reader = object : OrderReader {
            override suspend fun history(): Result<List<OrderSummary>> {
                calls++
                return read()
            }

            override suspend fun order(orderId: String): Result<OrderSummary> = error("Unexpected order request")
        }
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = OrderHistoryViewModel(
                buyer,
                session,
                AnalyticsTracker { opened.add(it) },
                GetOrderHistoryUseCaseImpl(session, reader)
            )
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
}
