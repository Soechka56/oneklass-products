package ru.oneklass.products.feature.orders.impl.presentation.customerorders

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
import org.junit.Assert.assertNull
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
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryItemMeta
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage
import ru.oneklass.products.feature.orders.api.domain.model.OrderNetworkException
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentState
import ru.oneklass.products.feature.orders.api.domain.model.OrderPickupReadiness
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError

@OptIn(ExperimentalCoroutinesApi::class)
class CustomerOrdersViewModelsTest {
    private val buyer =
        AccessScope(UserId("buyer-1"), UserRole.CUSTOMER, StoreId("store-1"), generation = SessionGeneration.INITIAL)
    private val usd = CurrencyCode("USD")

    @Test
    fun `when history loads multiple pages hits network failure and switches account then state stays safe`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
            var failRefresh = false
            val repository = createStubRepository(
                onHistoryPage = { _, cursor -> stubPagedHistory(cursor, failRefresh) }
            )
            val vm = CustomerOrderHistoryViewModel(
                origin = buyer,
                session = object : SessionReader {
                    override val access = sessionFlow.asStateFlow()
                },
                repository = repository,
                analytics = AnalyticsTracker { }
            )
            try {
                runCurrent()
                assertEquals(listOf("ord-1"), vm.state.value.loadState.data?.map { it.orderId })
                assertEquals("1001", vm.state.value.metadataByOrderId["ord-1"]?.displayNumber)
                assertEquals("2027-01-01", vm.state.value.metadataByOrderId["ord-1"]?.createdAtLabel)
                assertEquals(2, vm.state.value.metadataByOrderId["ord-1"]?.lineCount)
                assertTrue(vm.state.value.hasNextPage)
                assertTrue(vm.canLoadMore)

                vm.onIntent(OrderHistoryIntent.LoadNextPage)
                runCurrent()
                assertEquals(listOf("ord-1", "ord-2"), vm.state.value.loadState.data?.map { it.orderId })
                assertEquals("1002", vm.state.value.metadataByOrderId["ord-2"]?.displayNumber)
                assertFalse(vm.state.value.hasNextPage)
                assertFalse(vm.canLoadMore)

                failRefresh = true
                vm.onIntent(OrderHistoryIntent.Refresh)
                runCurrent()
                assertEquals(OrderLoadError.NETWORK, vm.state.value.loadState.error)
                assertEquals(listOf("ord-1", "ord-2"), vm.state.value.loadState.data?.map { it.orderId })
                assertEquals("1001", vm.state.value.metadataByOrderId["ord-1"]?.displayNumber)

                sessionFlow.value = buyer.switchAccount(UserId("buyer-2"), UserRole.CUSTOMER, null)
                runCurrent()
                assertEquals(OrderLoadError.ACCESS_DENIED, vm.state.value.loadState.error)
                assertNull(vm.state.value.loadState.data)
                assertTrue(vm.state.value.metadataByOrderId.isEmpty())
            } finally {
                vm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    private fun stubPagedHistory(cursor: String?, failRefresh: Boolean): Result<OrderHistoryPage> = when {
        failRefresh -> Result.failure(OrderNetworkException("offline"))
        cursor == null -> Result.success(
            OrderHistoryPage(
                listOf(summary("ord-1")),
                nextCursor = "c1",
                hasNextPage = true,
                totalCount = 2,
                metadataByOrderId = mapOf(
                    "ord-1" to OrderHistoryItemMeta(
                        displayNumber = "1001",
                        createdAtIso = "2027-01-01T10:00:00+00:00",
                        lineCount = 2,
                        storeName = "1K Central"
                    )
                )
            )
        )
        else -> Result.success(
            OrderHistoryPage(
                listOf(summary("ord-2")),
                nextCursor = null,
                hasNextPage = false,
                totalCount = 2,
                metadataByOrderId = mapOf(
                    "ord-2" to OrderHistoryItemMeta(
                        displayNumber = "1002",
                        createdAtIso = "2027-01-02T11:00:00+00:00",
                        lineCount = 1
                    )
                )
            )
        )
    }

    @Test
    fun `when details view model loads order then details render and clear immediately on logout`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val summary = summary("ord-1")
        val details = CustomerOrderDetails(
            summary = summary,
            number = "1001",
            createdAtIso = "2027-01-01T10:00:00+00:00",
            subtotal = Money.ofMinor(398L, usd),
            total = Money.ofMinor(398L, usd),
            currency = usd,
            lines = emptyList(),
            delivery = OrderDeliveryInfo(FulfillmentType.PICKUP, StoreId("store-1"), storeName = "1K Central"),
            payment = OrderPaymentInfo(state = OrderPaymentState.PAID, isPaid = true),
            assembly = OrderAssemblyInfo(OrderAssemblyState.NOT_STARTED, 0, 0),
            pickupReadiness = OrderPickupReadiness.NOT_READY
        )
        val vm = CustomerOrderDetailsViewModel(
            origin = buyer,
            orderId = "ord-1",
            session = object : SessionReader {
                override val access = sessionFlow.asStateFlow()
            },
            repository = createStubRepository(onOrderDetails = { Result.success(details) }),
            paymentLabelProvider = OrderPaymentLabelProvider { "Оплачен" },
            analytics = AnalyticsTracker { }
        )
        try {
            runCurrent()
            assertEquals("1001", vm.state.value.displayNumber)
            assertEquals("Оплачен", vm.state.value.paymentStatusLabel)
            assertFalse(vm.state.value.pickupHandoff.canRequestCode)

            sessionFlow.value = null
            runCurrent()
            assertEquals(OrderLoadError.ACCESS_DENIED, vm.state.value.loadState.error)
            assertNull(vm.state.value.loadState.data)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private fun summary(id: String): OrderSummary = OrderSummary(
        id,
        buyer.userId,
        StoreId("store-1"),
        FulfillmentType.PICKUP,
        OrderStatus.Placed,
        Money.ofMinor(398L, usd)
    )

    private fun createStubRepository(
        onHistoryPage: suspend (Int, String?) -> Result<OrderHistoryPage> = { _, _ -> error("Unexpected historyPage") },
        onOrderDetails: suspend (String) -> Result<CustomerOrderDetails> = { error("Unexpected orderDetails") }
    ): OrderRepository = object : OrderRepository {
        override suspend fun historyPage(first: Int, afterCursor: String?): Result<OrderHistoryPage> =
            onHistoryPage(first, afterCursor)

        override suspend fun orderDetails(orderId: String): Result<CustomerOrderDetails> = onOrderDetails(orderId)

        override suspend fun clearCache() = Unit

        override suspend fun history(): Result<List<OrderSummary>> = error("Unexpected history")

        override suspend fun order(orderId: String): Result<OrderSummary> = error("Unexpected order")
    }
}
