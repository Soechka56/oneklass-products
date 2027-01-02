package ru.oneklass.products.feature.picking.impl.di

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
import kotlinx.serialization.json.JsonPrimitive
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
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.api.domain.usecase.ApprovePickingFulfillmentUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.CancelPickingFulfillmentUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.FulfillPickingOrderUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingQueueUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingTaskDetailsUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.UpdatePickingTrackingUseCase
import ru.oneklass.products.feature.picking.impl.data.MockEnginePickingGraphQlClient
import ru.oneklass.products.feature.picking.impl.data.readGraphQlRequest
import ru.oneklass.products.feature.picking.impl.data.respondJson
import ru.oneklass.products.feature.picking.impl.data.sampleStaffOrderJson
import ru.oneklass.products.feature.picking.impl.presentation.assembly.PickingQueueContentState
import ru.oneklass.products.feature.picking.impl.presentation.assembly.PickingQueueViewModel
import ru.oneklass.products.feature.picking.impl.presentation.assembly.PickingTaskContentState
import ru.oneklass.products.feature.picking.impl.presentation.assembly.PickingTaskViewModel

@OptIn(ExperimentalCoroutinesApi::class)
class PickingModulesTest {
    private val storeA = StoreId("default-channel")
    private val employee = AccessScope(
        userId = UserId("picker-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when picking Koin modules assemble then repository use cases and ViewModels resolve and load`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val session = MutableStateFlow<AccessScope?>(employee)
        val engine = MockEngine(
            MockEngineConfig().apply {
                this.dispatcher = dispatcher
                addHandler { request ->
                    val op = (request.readGraphQlRequest()["operationName"] as JsonPrimitive).content
                    val orderJson =
                        sampleStaffOrderJson(id = "T3JkZXI6NzE=", number = "1071", channelSlug = storeA.value)
                    when (op) {
                        "GetStaffPickingQueue" -> respondJson(
                            """{"data":{"orders":{"totalCount":1,"pageInfo":{"hasNextPage":false,"endCursor":"c1"},""" +
                                """"edges":[{"node":$orderJson}]}}}"""
                        )
                        "GetStaffPickingOrderDetails" -> respondJson("""{"data":{"order":$orderJson}}""")
                        else -> error("Unexpected operation $op")
                    }
                }
            }
        )
        val client = MockEnginePickingGraphQlClient(engine)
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
                pickingDataModule,
                pickingDomainModule,
                pickingPresentationModule
            )
        }
        try {
            assertNotNull(app.koin.get<PickingRepository>())
            assertNotNull(app.koin.get<GetPickingQueueUseCase>())
            assertNotNull(app.koin.get<GetPickingTaskDetailsUseCase>())
            assertNotNull(app.koin.get<FulfillPickingOrderUseCase>())
            assertNotNull(app.koin.get<ApprovePickingFulfillmentUseCase>())
            assertNotNull(app.koin.get<CancelPickingFulfillmentUseCase>())
            assertNotNull(app.koin.get<UpdatePickingTrackingUseCase>())

            val queueVm = app.koin.get<PickingQueueViewModel> { parametersOf(storeA) }
            val taskVm = app.koin.get<PickingTaskViewModel> { parametersOf(storeA, "T3JkZXI6NzE=") }
            try {
                runCurrent()
                val queueReady = queueVm.state.value.content as PickingQueueContentState.Ready
                assertEquals(listOf("T3JkZXI6NzE="), queueReady.items.map { it.taskId })
                val taskReady = taskVm.state.value.content as PickingTaskContentState.Ready
                assertEquals("1071", taskReady.task.orderNumber)
                assertTrue(taskReady.task.lines.isNotEmpty())
            } finally {
                queueVm.viewModelScope.cancel()
                taskVm.viewModelScope.cancel()
                runCurrent()
            }
        } finally {
            app.close()
            client.close()
            Dispatchers.resetMain()
        }
    }
}
