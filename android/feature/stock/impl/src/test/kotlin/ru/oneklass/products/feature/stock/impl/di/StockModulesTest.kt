package ru.oneklass.products.feature.stock.impl.di

import androidx.lifecycle.viewModelScope
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.core.parameter.parametersOf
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
import ru.oneklass.products.feature.stock.api.domain.repository.StockRepository
import ru.oneklass.products.feature.stock.api.domain.usecase.GetStockPositionUseCase
import ru.oneklass.products.feature.stock.api.domain.usecase.GetStoreStockUseCase
import ru.oneklass.products.feature.stock.impl.data.MockEngineStockGraphQlClient
import ru.oneklass.products.feature.stock.impl.data.respondJson
import ru.oneklass.products.feature.stock.impl.data.sampleStockNodeJson
import ru.oneklass.products.feature.stock.impl.presentation.inventory.BatchTrackingState
import ru.oneklass.products.feature.stock.impl.presentation.inventory.StockInventoryViewModel
import ru.oneklass.products.feature.stock.impl.presentation.inventory.StockLoadState

@OptIn(ExperimentalCoroutinesApi::class)
class StockModulesTest {
    private val storeA = StoreId("default-channel")
    private val employee = AccessScope(
        userId = UserId("picker-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when stock Koin modules assemble then repository use cases and ViewModels resolve for list and details`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val session = MutableStateFlow<AccessScope?>(employee)
            val engine = MockEngine(
                MockEngineConfig().apply {
                    this.dispatcher = dispatcher
                    addHandler {
                        val node = sampleStockNodeJson(
                            variantId = "var-1",
                            quantity = 10,
                            quantityAllocated = 2,
                            quantityReserved = 0
                        )
                        respondJson(
                            """{"data":{"stocks":{"totalCount":1,"pageInfo":{"hasNextPage":false,"endCursor":"c1"},""" +
                                """"edges":[{"node":$node}]}}}"""
                        )
                    }
                }
            )
            val client = MockEngineStockGraphQlClient(engine)
            val app = koinApplication {
                modules(
                    module {
                        single<SessionReader> {
                            object : SessionReader {
                                override val access = session
                            }
                        }
                        single<SaleorGraphQlClient> { client }
                        single<AnalyticsTracker> { AnalyticsTracker { } }
                    },
                    stockDataModule,
                    stockDomainModule,
                    stockPresentationModule
                )
            }
            try {
                assertNotNull(app.koin.get<StockRepository>())
                assertNotNull(app.koin.get<GetStoreStockUseCase>())
                assertNotNull(app.koin.get<GetStockPositionUseCase>())

                val listVm = app.koin.get<StockInventoryViewModel> { parametersOf(storeA) }
                val detailsVm = app.koin.get<StockInventoryViewModel> { parametersOf(storeA, "var-1") }
                try {
                    runCurrent()
                    assertEquals(StockLoadState.Ready, listVm.state.value.loadState)
                    assertEquals(listOf("var-1"), listVm.state.value.items.map { it.variantId })

                    val details = detailsVm.state.value.selectedDetails
                    assertNotNull(details)
                    assertEquals(StockLoadState.Ready, details?.loadState)
                    assertEquals("var-1", details?.position?.variantId)
                    assertTrue(details?.batchTracking is BatchTrackingState.Unsupported)
                } finally {
                    listVm.viewModelScope.cancel()
                    detailsVm.viewModelScope.cancel()
                    runCurrent()
                }
            } finally {
                app.close()
                client.close()
                Dispatchers.resetMain()
            }
        }
}
