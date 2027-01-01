package ru.oneklass.products.feature.orders.impl.di

import androidx.lifecycle.viewModelScope
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.feature.orders.api.domain.repository.OrderReader
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderHistoryUseCase
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderUseCase
import ru.oneklass.products.feature.orders.impl.data.MockEngineOrdersGraphQlClient
import ru.oneklass.products.feature.orders.impl.data.readGraphQlRequest
import ru.oneklass.products.feature.orders.impl.data.respondJson
import ru.oneklass.products.feature.orders.impl.data.sampleOrderJson
import ru.oneklass.products.feature.orders.impl.presentation.OrderDetailsViewModel
import ru.oneklass.products.feature.orders.impl.presentation.OrderHistoryViewModel
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError
import ru.oneklass.products.feature.orders.impl.presentation.RefreshOrders

@OptIn(ExperimentalCoroutinesApi::class)
class OrdersDataModuleAndViewModelCompatibilityTest {
    private val buyerA = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = StoreId("store-1"),
        allowedStoreIds = setOf(StoreId("store-1")),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when ordersDataModule wires into Koin then use cases and ViewModels load refresh and clear on switch`() =
        runTest {
            val session = object : SessionReader {
                override val access = MutableStateFlow<AccessScope?>(buyerA)
            }
            val testDispatcher = StandardTestDispatcher(testScheduler)
            var failHistoryWithNetwork = false
            val client = MockEngineOrdersGraphQlClient(createOrdersEngine(testDispatcher) { failHistoryWithNetwork })
            val app = koinApplication {
                modules(
                    module {
                        single<SessionReader> { session }
                        single<SaleorGraphQlClient> { client }
                    },
                    ordersDataModule,
                    ordersDomainModule
                )
            }
            Dispatchers.setMain(testDispatcher)
            try {
                assertSame(app.koin.get<OrderRepository>(), app.koin.get<OrderReader>())
                val historyVm = OrderHistoryViewModel(
                    buyerA,
                    session,
                    AnalyticsTracker { },
                    app.koin.get<GetOrderHistoryUseCase>()
                )
                val detailsVm = OrderDetailsViewModel(
                    buyerA,
                    "ord-ready",
                    session,
                    AnalyticsTracker { },
                    app.koin.get<GetOrderUseCase>()
                )
                try {
                    runCurrent()
                    assertEquals(listOf("ord-ready"), historyVm.state.value.data?.map { it.orderId })
                    assertEquals("ord-ready", detailsVm.state.value.data?.orderId)
                    assertTrue(detailsVm.canRequestPickupCode)

                    failHistoryWithNetwork = true
                    historyVm.onIntent(RefreshOrders)
                    runCurrent()
                    assertEquals(OrderLoadError.NETWORK, historyVm.state.value.error)
                    assertEquals(listOf("ord-ready"), historyVm.state.value.data?.map { it.orderId })

                    session.access.value = buyerA.switchAccount(UserId("buyer-2"), UserRole.CUSTOMER, null)
                    runCurrent()
                    assertEquals(OrderLoadError.ACCESS_DENIED, historyVm.state.value.error)
                    assertNull(historyVm.state.value.data)
                    assertEquals(OrderLoadError.ACCESS_DENIED, detailsVm.state.value.error)
                    assertFalse(detailsVm.canRequestPickupCode)
                } finally {
                    historyVm.viewModelScope.cancel()
                    detailsVm.viewModelScope.cancel()
                    runCurrent()
                }
            } finally {
                Dispatchers.resetMain()
                app.close()
                client.close()
            }
        }

    private fun createOrdersEngine(
        dispatcher: CoroutineDispatcher,
        shouldFailHistory: () -> Boolean
    ): HttpClientEngine = MockEngine(
        MockEngineConfig().apply {
            this.dispatcher = dispatcher
            addHandler { request ->
                val opName = (request.readGraphQlRequest()["operationName"] as JsonPrimitive).content
                val ord = sampleOrderJson(
                    id = "ord-ready",
                    status = "FULFILLED",
                    isPickup = true,
                    metadataJson = """{ "key": "oneklass_pickup_ready", "value": "true" }"""
                )
                when (opName) {
                    "GetCustomerOrders" -> if (shouldFailHistory()) {
                        throw IOException("offline")
                    } else {
                        respondJson(
                            """{"data":{"me":{"id":"buyer-1","orders":{"totalCount":1,""" +
                                """"pageInfo":{"hasNextPage":false,"endCursor":"c1"},"edges":[{"node":$ord}]}}}}"""
                        )
                    }
                    "GetCustomerOrderDetails" -> respondJson("""{"data":{"order":$ord}}""")
                    else -> error("Unexpected operation $opName")
                }
            }
        }
    )
}
