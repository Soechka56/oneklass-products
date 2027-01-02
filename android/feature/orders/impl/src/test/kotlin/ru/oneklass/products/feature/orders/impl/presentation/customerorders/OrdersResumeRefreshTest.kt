package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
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
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyState
import ru.oneklass.products.feature.orders.api.domain.model.OrderDeliveryInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentState
import ru.oneklass.products.feature.orders.api.domain.model.OrderPickupReadiness
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary

@OptIn(ExperimentalCoroutinesApi::class)
class OrdersResumeRefreshTest {
    private val store = StoreId("store-1")
    private val buyer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )
    private val rub = CurrencyCode.RUB

    @Test
    fun `when lifecycle events arrive then initial resume skips refresh and subsequent resumes trigger refresh`() {
        val gate = ResumeRefreshGate()
        assertFalse(gate.hasCompletedInitialResume)
        assertFalse(gate.onLifecycleEvent(Lifecycle.Event.ON_CREATE))
        assertFalse(gate.onLifecycleEvent(Lifecycle.Event.ON_START))
        assertFalse(gate.onLifecycleEvent(Lifecycle.Event.ON_RESUME))
        assertTrue(gate.hasCompletedInitialResume)

        assertFalse(gate.onLifecycleEvent(Lifecycle.Event.ON_PAUSE))
        assertFalse(gate.onLifecycleEvent(Lifecycle.Event.ON_STOP))
        assertFalse(gate.onLifecycleEvent(Lifecycle.Event.ON_START))
        assertTrue(gate.onLifecycleEvent(Lifecycle.Event.ON_RESUME))
        assertTrue(gate.onLifecycleEvent(Lifecycle.Event.ON_RESUME))
    }

    @Test
    fun `when order history and details screens resume after leaving then both dispatch single refresh on return`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val session = object : SessionReader {
                override val access = MutableStateFlow<AccessScope?>(buyer).asStateFlow()
            }
            val repo = CountingOrderRepository(buyer.userId, store, rub)
            val historyVm = CustomerOrderHistoryViewModel(buyer, session, repo, AnalyticsTracker { })
            val detailsVm = CustomerOrderDetailsViewModel(
                origin = buyer,
                orderId = "ord-1",
                session = session,
                repository = repo,
                paymentLabelProvider = OrderPaymentLabelProvider { "Оплачен" },
                analytics = AnalyticsTracker { }
            )
            val owner = TestLifecycleOwner()
            val historyObserver = LifecycleEventObserver { _, event ->
                if (historyVm.resumeRefreshGate.onLifecycleEvent(event)) {
                    historyVm.onIntent(OrderHistoryIntent.Refresh)
                }
            }
            val detailsObserver = LifecycleEventObserver { _, event ->
                if (detailsVm.resumeRefreshGate.onLifecycleEvent(event)) {
                    detailsVm.onIntent(OrderDetailsIntent.Refresh)
                }
            }
            try {
                owner.registry.addObserver(historyObserver)
                owner.registry.addObserver(detailsObserver)
                owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
                owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
                owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
                runCurrent()

                // Первичный вход не дублирует стартовый запрос из init.
                assertEquals(1, repo.historyCalls)
                assertEquals(1, repo.detailsCalls)

                // Возврат из фона или с другого экрана запускает обновление.
                owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
                owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
                runCurrent()

                assertEquals(2, repo.historyCalls)
                assertEquals(2, repo.detailsCalls)

                // Повторная подписка (возврат в композицию Nav3 с сохранённой ViewModel) сразу обновляет экран.
                owner.registry.removeObserver(historyObserver)
                owner.registry.addObserver(historyObserver)
                runCurrent()
                assertEquals(3, repo.historyCalls)
            } finally {
                owner.registry.removeObserver(historyObserver)
                owner.registry.removeObserver(detailsObserver)
                historyVm.viewModelScope.cancel()
                detailsVm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    private class TestLifecycleOwner : LifecycleOwner {
        val registry: LifecycleRegistry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private class CountingOrderRepository(
        private val ownerId: UserId,
        private val storeId: StoreId,
        private val currency: CurrencyCode
    ) : OrderRepository {
        var historyCalls: Int = 0
        var detailsCalls: Int = 0

        override suspend fun historyPage(first: Int, afterCursor: String?): Result<OrderHistoryPage> {
            historyCalls += 1
            val summary = OrderSummary(
                orderId = "ord-1",
                ownerId = ownerId,
                storeId = storeId,
                fulfillment = FulfillmentType.PICKUP,
                status = OrderStatus.Placed,
                total = Money.ofMinor(1000L, currency)
            )
            return Result.success(OrderHistoryPage(items = listOf(summary), nextCursor = null, hasNextPage = false))
        }

        override suspend fun orderDetails(orderId: String): Result<CustomerOrderDetails> {
            detailsCalls += 1
            val total = Money.ofMinor(1000L, currency)
            return Result.success(
                CustomerOrderDetails(
                    summary = OrderSummary(
                        orderId = orderId,
                        ownerId = ownerId,
                        storeId = storeId,
                        fulfillment = FulfillmentType.PICKUP,
                        status = OrderStatus.Placed,
                        total = total
                    ),
                    number = "1001",
                    createdAtIso = "2027-01-01T10:00:00+00:00",
                    subtotal = total,
                    total = total,
                    currency = currency,
                    lines = emptyList(),
                    delivery = OrderDeliveryInfo(FulfillmentType.PICKUP, storeId, storeName = "1K Central"),
                    payment = OrderPaymentInfo(state = OrderPaymentState.PAID, isPaid = true),
                    assembly = OrderAssemblyInfo(OrderAssemblyState.NOT_STARTED, 0, 0),
                    pickupReadiness = OrderPickupReadiness.NOT_READY
                )
            )
        }

        override suspend fun clearCache() = Unit

        override suspend fun history(): Result<List<OrderSummary>> = error("Unused")

        override suspend fun order(orderId: String): Result<OrderSummary> = error("Unused")
    }
}
