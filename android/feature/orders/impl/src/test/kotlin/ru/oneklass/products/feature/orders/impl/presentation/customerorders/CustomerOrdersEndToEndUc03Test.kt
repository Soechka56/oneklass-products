package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.lifecycle.viewModelScope
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.http.HttpStatusCode
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import ru.oneklass.products.feature.orders.impl.data.MockEngineOrdersGraphQlClient
import ru.oneklass.products.feature.orders.impl.data.readGraphQlRequest
import ru.oneklass.products.feature.orders.impl.data.repository.OrderRepositoryImpl
import ru.oneklass.products.feature.orders.impl.data.respondJson
import ru.oneklass.products.feature.orders.impl.data.sampleOrderJson
import ru.oneklass.products.feature.orders.impl.domain.usecase.GetCustomerOrderDetailsUseCaseImpl
import ru.oneklass.products.feature.orders.impl.domain.usecase.GetOrderHistoryPageUseCaseImpl
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError

@OptIn(ExperimentalCoroutinesApi::class)
class CustomerOrdersEndToEndUc03Test {
    private val buyerA = AccessScope(
        userId = UserId("VXNlcjox"),
        role = UserRole.CUSTOMER,
        activeStoreId = StoreId("store-central"),
        allowedStoreIds = setOf(StoreId("store-central")),
        generation = SessionGeneration.INITIAL
    )
    private val buyerB = buyerA.switchAccount(
        userId = UserId("VXNlcjoy"),
        role = UserRole.CUSTOMER,
        activeStoreId = StoreId("store-central"),
        allowedStoreIds = setOf(StoreId("store-central"))
    )
    private val foreignOrderId = "T3JkZXI6OTk5"

    @Test
    fun `when buyer A requests foreign order then permission denied 403 null and mismatched payloads fail closed`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val session = object : SessionReader {
                override val access = MutableStateFlow<AccessScope?>(buyerA).asStateFlow()
            }
            val replies = foreignOrderReplyQueue()
            val client = MockEngineOrdersGraphQlClient(createQueueEngine(dispatcher, replies))
            val repository = OrderRepositoryImpl(session = session, client = client)
            val detailsUseCase = GetCustomerOrderDetailsUseCaseImpl(session = session, orders = repository)
            try {
                // Прогреваем кэш собственным заказом Покупателя A.
                assertEquals("T3JkZXI6MTAx", detailsUseCase(buyerA, "T3JkZXI6MTAx").getOrThrow().summary.orderId)
                assertEquals(setOf("T3JkZXI6MTAx"), repository.cacheSnapshot().detailOrderIds)

                // Вариант 1a: GraphQL PermissionDenied -> ACCESS_DENIED, кэш очищен.
                verifyForeignOrderBlocked(buyerA, foreignOrderId, session, detailsUseCase, OrderLoadError.ACCESS_DENIED)
                assertTrue(repository.cacheSnapshot().detailOrderIds.isEmpty())

                // Вариант 1b: HTTP 403 -> ACCESS_DENIED, кэш не загрязняется.
                verifyForeignOrderBlocked(buyerA, foreignOrderId, session, detailsUseCase, OrderLoadError.ACCESS_DENIED)
                assertFalse(foreignOrderId in repository.cacheSnapshot().detailOrderIds)

                // Вариант 2: data.order = null -> UNAVAILABLE, кэш не загрязняется.
                verifyForeignOrderBlocked(buyerA, foreignOrderId, session, detailsUseCase, OrderLoadError.UNAVAILABLE)
                assertFalse(foreignOrderId in repository.cacheSnapshot().detailOrderIds)

                // Вариант 3a/3b (defense-in-depth): чужой user.id или другой order.id -> ACCESS_DENIED.
                verifyForeignOrderBlocked(buyerA, foreignOrderId, session, detailsUseCase, OrderLoadError.ACCESS_DENIED)
                assertTrue(repository.cacheSnapshot().detailOrderIds.isEmpty())
                verifyForeignOrderBlocked(buyerA, foreignOrderId, session, detailsUseCase, OrderLoadError.ACCESS_DENIED)
                assertTrue(repository.cacheSnapshot().detailOrderIds.isEmpty())
            } finally {
                client.close()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `when account switches via logout or directly then old UI and cache clear and stale response is discarded`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyerA)
            val session = object : SessionReader {
                override val access = sessionFlow.asStateFlow()
            }
            val delayedRefreshGate = CompletableDeferred<Unit>()
            var blockNextHistory = false
            val engine = createAccountSwitchEngine(dispatcher, sessionFlow, delayedRefreshGate) { blockNextHistory }
            val client = MockEngineOrdersGraphQlClient(engine)
            val repository = OrderRepositoryImpl(session = session, client = client)
            val historyUseCase = GetOrderHistoryPageUseCaseImpl(session = session, orders = repository)
            val detailsUseCase = GetCustomerOrderDetailsUseCaseImpl(session = session, orders = repository)
            val historyVmA = CustomerOrderHistoryViewModel(buyerA, session, historyUseCase, AnalyticsTracker { })
            val detailsVmA = createDetailsVm(buyerA, "T3JkZXI6QTE=", session, detailsUseCase)
            try {
                runCurrent()
                assertEquals(listOf("T3JkZXI6QTE="), historyVmA.state.value.loadState.data?.map { it.orderId })
                assertEquals("501", historyVmA.state.value.metadataByOrderId["T3JkZXI6QTE="]?.displayNumber)
                assertEquals(setOf("T3JkZXI6QTE="), repository.cacheSnapshot().detailOrderIds)

                blockNextHistory = true
                historyVmA.onIntent(OrderHistoryIntent.Refresh)
                runCurrent()

                // A -> выход -> B: мгновенная очистка UI и кэша; запоздавший ответ A отбрасывается.
                sessionFlow.value = null
                repository.clearCache()
                runCurrent()
                assertHistoryAndDetailsCleared(historyVmA, detailsVmA, repository)

                blockNextHistory = false
                sessionFlow.value = buyerB
                delayedRefreshGate.complete(Unit)
                runCurrent()
                assertNull(historyVmA.state.value.loadState.data)

                verifyBuyerBAndDirectSwitch(sessionFlow, session, historyUseCase, detailsUseCase)
            } finally {
                historyVmA.viewModelScope.cancel()
                detailsVmA.viewModelScope.cancel()
                runCurrent()
                client.close()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `when pickup and delivery orders load across currencies then full Saleor contract matches UI`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA).asStateFlow()
        }
        val client = MockEngineOrdersGraphQlClient(createOrderDetailsEngine(dispatcher, multiCurrencyOrderPayloads()))
        val repository = OrderRepositoryImpl(session = session, client = client)
        val detailsUseCase = GetCustomerOrderDetailsUseCaseImpl(session = session, orders = repository)
        try {
            verifyPickupUsdContract(session, detailsUseCase)
            verifyDeliveryPlnContract(session, detailsUseCase)
            verifyPickupRubContract(session, detailsUseCase)
        } finally {
            client.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when history paginates and hits network error then metadata double-click guard and recovery hold`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA).asStateFlow()
        }
        val page2Gate = CompletableDeferred<Unit>()
        var networkCalls = 0
        var failRefresh = false
        val engine = createPaginationEngine(dispatcher, page2Gate, { networkCalls++ }, { failRefresh })
        val client = MockEngineOrdersGraphQlClient(engine)
        val repository = OrderRepositoryImpl(session = session, client = client, defaultPageSize = 1)
        val historyUseCase = GetOrderHistoryPageUseCaseImpl(session = session, orders = repository)
        val vm = CustomerOrderHistoryViewModel(buyerA, session, historyUseCase, AnalyticsTracker { }, pageSize = 1)
        try {
            runCurrent()
            assertEquals(1, networkCalls)
            assertEquals(listOf("T3JkZXI6MQ=="), vm.state.value.loadState.data?.map { it.orderId })
            val meta1 = vm.state.value.metadataByOrderId["T3JkZXI6MQ=="]
            assertEquals("101", meta1?.displayNumber)
            assertEquals("2027-01-01", meta1?.createdAtLabel)
            assertEquals(1, meta1?.lineCount)
            assertEquals("1K Central", meta1?.storeName)
            assertTrue(vm.state.value.hasNextPage)

            // Повторный клик «Показать ещё» во время загрузки не дублирует сетевой запрос.
            vm.onIntent(OrderHistoryIntent.LoadNextPage)
            vm.onIntent(OrderHistoryIntent.LoadNextPage)
            runCurrent()
            assertEquals(2, networkCalls)
            assertTrue(vm.state.value.isLoadingMore)
            assertFalse(vm.canLoadMore)

            page2Gate.complete(Unit)
            runCurrent()
            assertEquals(listOf("T3JkZXI6MQ==", "T3JkZXI6Mg=="), vm.state.value.loadState.data?.map { it.orderId })
            assertEquals("102", vm.state.value.metadataByOrderId["T3JkZXI6Mg=="]?.displayNumber)
            assertFalse(vm.state.value.hasNextPage)

            failRefresh = true
            vm.onIntent(OrderHistoryIntent.Refresh)
            runCurrent()
            assertEquals(OrderLoadError.NETWORK, vm.state.value.loadState.error)
            assertEquals(listOf("T3JkZXI6MQ==", "T3JkZXI6Mg=="), vm.state.value.loadState.data?.map { it.orderId })
            assertEquals("101", vm.state.value.metadataByOrderId["T3JkZXI6MQ=="]?.displayNumber)

            failRefresh = false
            vm.onIntent(OrderHistoryIntent.Refresh)
            runCurrent()
            assertNull(vm.state.value.loadState.error)
            assertEquals(listOf("T3JkZXI6MQ=="), vm.state.value.loadState.data?.map { it.orderId })
            assertTrue(vm.state.value.hasNextPage)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            client.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when history is empty or details hit network error then empty state and details refresh recovery work`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val session = object : SessionReader {
                override val access = MutableStateFlow<AccessScope?>(buyerA).asStateFlow()
            }
            var failDetails = true
            val engine = MockEngine(
                MockEngineConfig().apply {
                    this.dispatcher = dispatcher
                    addHandler { request ->
                        when (request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content) {
                            "GetCustomerOrders" -> respondJson(
                                """{"data":{"me":{"id":"${buyerA.userId.value}","orders":{"totalCount":0,""" +
                                    """"pageInfo":{"hasNextPage":false,"endCursor":null},"edges":[]}}}}"""
                            )
                            "GetCustomerOrderDetails" -> if (failDetails) {
                                throw IOException("offline")
                            } else {
                                val ord = sampleOrderJson("T3JkZXI6NzA=", ownerId = buyerA.userId.value, number = "70")
                                respondJson("""{"data":{"order":$ord}}""")
                            }
                            else -> error("Unexpected op")
                        }
                    }
                }
            )
            val client = MockEngineOrdersGraphQlClient(engine)
            val repository = OrderRepositoryImpl(session = session, client = client)
            val historyVm = CustomerOrderHistoryViewModel(
                buyerA,
                session,
                GetOrderHistoryPageUseCaseImpl(session, repository),
                AnalyticsTracker { }
            )
            val detailsVm = createDetailsVm(
                buyerA,
                "T3JkZXI6NzA=",
                session,
                GetCustomerOrderDetailsUseCaseImpl(session, repository)
            )
            try {
                runCurrent()
                val emptyDisplay = buildOrderHistoryDisplay(historyVm.state.value)
                assertTrue(emptyDisplay.isEmpty)
                assertFalse(emptyDisplay.canLoadMore)
                assertNull(emptyDisplay.blockingError)

                assertEquals(OrderLoadError.NETWORK, detailsVm.state.value.loadState.error)
                assertNull(detailsVm.state.value.loadState.data)

                failDetails = false
                detailsVm.onIntent(OrderDetailsIntent.Refresh)
                runCurrent()
                assertNull(detailsVm.state.value.loadState.error)
                assertEquals("T3JkZXI6NzA=", detailsVm.state.value.loadState.data?.orderId)
                assertEquals("70", detailsVm.state.value.displayNumber)
            } finally {
                historyVm.viewModelScope.cancel()
                detailsVm.viewModelScope.cancel()
                runCurrent()
                client.close()
                Dispatchers.resetMain()
            }
        }

    private fun foreignOrderReplyQueue(): ArrayDeque<() -> Pair<String, HttpStatusCode>> = ArrayDeque(
        listOf(
            {
                """{"data":{"order":${sampleOrderJson("T3JkZXI6MTAx", ownerId = buyerA.userId.value)}}}""" to
                    HttpStatusCode.OK
            },
            {
                """{"data":{"order":null},"errors":[{"message":"Forbidden",""" +
                    """"extensions":{"code":"PermissionDenied"}}]}""" to HttpStatusCode.OK
            },
            { """{"error":"forbidden"}""" to HttpStatusCode.Forbidden },
            { """{"data":{"order":null}}""" to HttpStatusCode.OK },
            {
                """{"data":{"order":${
                    sampleOrderJson(foreignOrderId, ownerId = buyerB.userId.value, number = "9999")
                }}}""" to HttpStatusCode.OK
            },
            {
                """{"data":{"order":${
                    sampleOrderJson("T3JkZXI6ODg4", ownerId = buyerA.userId.value, number = "8888")
                }}}""" to HttpStatusCode.OK
            }
        )
    )

    private fun multiCurrencyOrderPayloads(): Map<String, String> = mapOf(
        "T3JkZXI6MTA=" to sampleOrderJson(
            id = "T3JkZXI6MTA=",
            ownerId = buyerA.userId.value,
            number = "2042",
            status = "PARTIALLY_FULFILLED",
            paymentStatus = "FULLY_CHARGED",
            isPaid = true,
            isPickup = true,
            totalAmount = "12.50",
            currency = "USD"
        ),
        "T3JkZXI6MjA=" to sampleOrderJson(
            id = "T3JkZXI6MjA=",
            ownerId = buyerA.userId.value,
            number = "2043",
            status = "FULFILLED",
            paymentStatus = "NOT_CHARGED",
            isPaid = false,
            isPickup = false,
            totalAmount = "12.50",
            currency = "PLN",
            fulfillmentsJson = """{ "id": "f-20", "status": "FULFILLED", "trackingNumber": "TRK-PLN-77" }"""
        ),
        "T3JkZXI6MzA=" to sampleOrderJson(
            id = "T3JkZXI6MzA=",
            ownerId = buyerA.userId.value,
            number = "2044",
            status = "UNFULFILLED",
            paymentStatus = "PENDING",
            isPaid = false,
            isPickup = true,
            totalAmount = "12.50",
            currency = "RUB"
        )
    )

    private fun TestScope.verifyPickupUsdContract(
        session: SessionReader,
        detailsUseCase: GetCustomerOrderDetailsUseCaseImpl
    ) {
        val vm = CustomerOrderDetailsViewModel(
            origin = buyerA,
            orderId = "T3JkZXI6MTA=",
            session = session,
            getCustomerOrderDetails = detailsUseCase,
            paymentLabelProvider = OrderPaymentLabelProvider { "Оплачен" },
            analytics = AnalyticsTracker { },
            assemblyLabelProvider = OrderAssemblyLabelProvider { info ->
                "В процессе (${info.totalFulfilledQuantity} из ${info.totalOrderedQuantity})"
            }
        )
        try {
            runCurrent()
            val display = buildOrderDetailsDisplay(vm.state.value) as OrderDetailsDisplayState.Content
            assertEquals("T3JkZXI6MTA=", display.content.orderId)
            assertEquals("2042", display.content.displayNumber)
            assertEquals(FulfillmentType.PICKUP, display.content.fulfillment)
            assertEquals("1K Central", display.content.placeLabel)
            assertEquals(CustomerOrderStatusKey.PICKING, display.content.statusKey)
            assertEquals("Оплачен", display.content.paymentStatusLabel)
            assertEquals("В процессе (1 из 2)", display.content.assemblyStatusLabel)
            assertEquals("10,50\u00A0USD", display.content.subtotalFormatted)
            assertEquals("2,00\u00A0USD", display.content.shippingPriceFormatted)
            assertEquals("12,50\u00A0USD", display.content.totalFormatted)
            assertEquals("FRESH10", display.content.promo?.code)
            val line = display.content.lines.single()
            assertEquals("Apple Juice · 1L", line.title)
            assertEquals(2, line.orderedQuantity)
            assertEquals(1, line.pickedQuantity)
            assertEquals(Money.ofMinor(525L, CurrencyCode("USD")), line.unitPrice)
            assertEquals(Money.ofMinor(1050L, CurrencyCode("USD")), line.lineTotal)
            assertNull(display.content.pickupHandoff)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
        }
    }

    private fun TestScope.verifyDeliveryPlnContract(
        session: SessionReader,
        detailsUseCase: GetCustomerOrderDetailsUseCaseImpl
    ) {
        val vm = CustomerOrderDetailsViewModel(
            origin = buyerA,
            orderId = "T3JkZXI6MjA=",
            session = session,
            getCustomerOrderDetails = detailsUseCase,
            paymentLabelProvider = OrderPaymentLabelProvider { "Не оплачен" },
            analytics = AnalyticsTracker { },
            assemblyLabelProvider = OrderAssemblyLabelProvider { "Завершена" }
        )
        try {
            runCurrent()
            val display = buildOrderDetailsDisplay(vm.state.value) as OrderDetailsDisplayState.Content
            assertEquals("T3JkZXI6MjA=", display.content.orderId)
            assertEquals("2043", display.content.displayNumber)
            assertEquals(FulfillmentType.DELIVERY, display.content.fulfillment)
            assertEquals("Kazan, Lenina 10, Apt 4", display.content.placeLabel)
            assertEquals("Partner Courier", display.content.partnerLabel)
            assertEquals(listOf("TRK-PLN-77"), display.content.trackingNumbers)
            assertEquals(CustomerOrderStatusKey.DELIVERED, display.content.statusKey)
            assertEquals("Не оплачен", display.content.paymentStatusLabel)
            assertEquals("Завершена", display.content.assemblyStatusLabel)
            assertEquals("12,50\u00A0PLN", display.content.totalFormatted)
            assertNull(display.content.pickupHandoff)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
        }
    }

    private fun TestScope.verifyPickupRubContract(
        session: SessionReader,
        detailsUseCase: GetCustomerOrderDetailsUseCaseImpl
    ) {
        val vm = createDetailsVm(buyerA, "T3JkZXI6MzA=", session, detailsUseCase)
        try {
            runCurrent()
            val display = buildOrderDetailsDisplay(vm.state.value) as OrderDetailsDisplayState.Content
            assertEquals("T3JkZXI6MzA=", display.content.orderId)
            assertEquals("2044", display.content.displayNumber)
            assertEquals(OrderStatus.Placed, vm.state.value.loadState.data?.status)
            assertEquals("12,50\u00A0₽", display.content.totalFormatted)
            assertEquals("10,50\u00A0₽", display.content.subtotalFormatted)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
        }
    }

    private suspend fun assertHistoryAndDetailsCleared(
        historyVm: CustomerOrderHistoryViewModel,
        detailsVm: CustomerOrderDetailsViewModel,
        repository: OrderRepositoryImpl
    ) {
        assertEquals(OrderLoadError.ACCESS_DENIED, historyVm.state.value.loadState.error)
        assertNull(historyVm.state.value.loadState.data)
        assertTrue(historyVm.state.value.metadataByOrderId.isEmpty())
        assertEquals(OrderLoadError.ACCESS_DENIED, detailsVm.state.value.loadState.error)
        assertNull(detailsVm.state.value.loadState.data)
        assertTrue(detailsVm.state.value.lines.isEmpty())
        assertNull(detailsVm.state.value.deliveryAddress)
        assertTrue(repository.cacheSnapshot().detailOrderIds.isEmpty())
        assertTrue(repository.cacheSnapshot().historyOrderIds.isEmpty())
    }

    private fun TestScope.verifyBuyerBAndDirectSwitch(
        sessionFlow: MutableStateFlow<AccessScope?>,
        session: SessionReader,
        historyUseCase: GetOrderHistoryPageUseCaseImpl,
        detailsUseCase: GetCustomerOrderDetailsUseCaseImpl
    ) {
        val historyVmB = CustomerOrderHistoryViewModel(buyerB, session, historyUseCase, AnalyticsTracker { })
        val detailsVmB = createDetailsVm(buyerB, "T3JkZXI6QjE=", session, detailsUseCase)
        try {
            runCurrent()
            assertEquals(listOf("T3JkZXI6QjE="), historyVmB.state.value.loadState.data?.map { it.orderId })
            assertEquals("601", historyVmB.state.value.metadataByOrderId["T3JkZXI6QjE="]?.displayNumber)
            assertEquals("T3JkZXI6QjE=", detailsVmB.state.value.loadState.data?.orderId)
            assertEquals("601", detailsVmB.state.value.displayNumber)

            // Прямая смена аккаунта B -> A' мгновенно очищает экраны B.
            sessionFlow.value = buyerB.switchAccount(buyerA.userId, UserRole.CUSTOMER, buyerA.activeStoreId)
            runCurrent()
            assertEquals(OrderLoadError.ACCESS_DENIED, historyVmB.state.value.loadState.error)
            assertNull(historyVmB.state.value.loadState.data)
            assertEquals(OrderLoadError.ACCESS_DENIED, detailsVmB.state.value.loadState.error)
            assertNull(detailsVmB.state.value.loadState.data)
        } finally {
            historyVmB.viewModelScope.cancel()
            detailsVmB.viewModelScope.cancel()
            runCurrent()
        }
    }

    private fun TestScope.verifyForeignOrderBlocked(
        origin: AccessScope,
        orderId: String,
        session: SessionReader,
        useCase: GetCustomerOrderDetailsUseCaseImpl,
        expectedError: OrderLoadError
    ) {
        val vm = createDetailsVm(origin, orderId, session, useCase)
        try {
            runCurrent()
            val ui = vm.state.value
            assertEquals(expectedError, ui.loadState.error)
            assertNull(ui.loadState.data)
            assertTrue(ui.lines.isEmpty())
            assertNull(ui.deliveryAddress)
            assertNull(ui.subtotal)
            assertNull(ui.paymentStatusLabel)
            assertEquals(OrderDetailsDisplayState.Error(expectedError), buildOrderDetailsDisplay(ui))
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
        }
    }

    private fun createDetailsVm(
        origin: AccessScope,
        orderId: String,
        session: SessionReader,
        useCase: GetCustomerOrderDetailsUseCaseImpl
    ): CustomerOrderDetailsViewModel = CustomerOrderDetailsViewModel(
        origin = origin,
        orderId = orderId,
        session = session,
        getCustomerOrderDetails = useCase,
        paymentLabelProvider = OrderPaymentLabelProvider { it.name },
        analytics = AnalyticsTracker { }
    )
}

private fun createQueueEngine(
    dispatcher: CoroutineDispatcher,
    replies: ArrayDeque<() -> Pair<String, HttpStatusCode>>
): MockEngine = MockEngine(
    MockEngineConfig().apply {
        this.dispatcher = dispatcher
        addHandler {
            val (body, status) = replies.removeFirst().invoke()
            respondJson(body, status)
        }
    }
)

private fun createOrderDetailsEngine(dispatcher: CoroutineDispatcher, ordersById: Map<String, String>): MockEngine =
    MockEngine(
        MockEngineConfig().apply {
            this.dispatcher = dispatcher
            addHandler { request ->
                val vars = request.readGraphQlRequest()["variables"]!!.jsonObject
                val id = vars["id"]!!.jsonPrimitive.content
                val body = ordersById[id]
                if (body ==
                    null
                ) {
                    respondJson("""{"data":{"order":null}}""")
                } else {
                    respondJson("""{"data":{"order":$body}}""")
                }
            }
        }
    )

private fun createAccountSwitchEngine(
    dispatcher: CoroutineDispatcher,
    sessionFlow: MutableStateFlow<AccessScope?>,
    delayedRefreshGate: CompletableDeferred<Unit>,
    shouldBlockHistory: () -> Boolean
): MockEngine = MockEngine(
    MockEngineConfig().apply {
        this.dispatcher = dispatcher
        addHandler { request ->
            val opName = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
            if (opName == "GetCustomerOrders" && shouldBlockHistory()) {
                delayedRefreshGate.await()
                val staleA = sampleOrderJson("T3JkZXI6QTE=", ownerId = "VXNlcjox", number = "501")
                respondJson(singleOrderPageJson("VXNlcjox", "cA", staleA))
            } else {
                val currentUser = sessionFlow.value?.userId?.value.orEmpty()
                val orderId = if (currentUser == "VXNlcjox") "T3JkZXI6QTE=" else "T3JkZXI6QjE="
                val number = if (currentUser == "VXNlcjox") "501" else "601"
                val ord = sampleOrderJson(orderId, ownerId = currentUser, number = number)
                when (opName) {
                    "GetCustomerOrders" -> respondJson(singleOrderPageJson(currentUser, "c1", ord))
                    "GetCustomerOrderDetails" -> respondJson("""{"data":{"order":$ord}}""")
                    else -> error("Unexpected op $opName")
                }
            }
        }
    }
)

private fun createPaginationEngine(
    dispatcher: CoroutineDispatcher,
    page2Gate: CompletableDeferred<Unit>,
    onCall: () -> Unit,
    shouldFail: () -> Boolean
): MockEngine = MockEngine(
    MockEngineConfig().apply {
        this.dispatcher = dispatcher
        addHandler { request ->
            onCall()
            val after = request.readGraphQlRequest()["variables"]!!.jsonObject["after"]?.jsonPrimitive?.content
            if (shouldFail()) throw IOException("temporary outage")
            when (after) {
                null -> {
                    val ord1 = sampleOrderJson("T3JkZXI6MQ==", ownerId = "VXNlcjox", number = "101")
                    respondJson(
                        """{"data":{"me":{"id":"VXNlcjox","orders":{"totalCount":2,""" +
                            """"pageInfo":{"hasNextPage":true,"endCursor":"cur-1"},""" +
                            """"edges":[{"cursor":"cur-1","node":$ord1}]}}}}"""
                    )
                }
                "cur-1" -> {
                    page2Gate.await()
                    val ord2 = sampleOrderJson("T3JkZXI6Mg==", ownerId = "VXNlcjox", number = "102", isPickup = false)
                    respondJson(
                        """{"data":{"me":{"id":"VXNlcjox","orders":{"totalCount":2,""" +
                            """"pageInfo":{"hasNextPage":false,"endCursor":"cur-2"},""" +
                            """"edges":[{"cursor":"cur-2","node":$ord2}]}}}}"""
                    )
                }
                else -> error("Unexpected cursor $after")
            }
        }
    }
)

private fun singleOrderPageJson(userId: String, cursor: String, orderJson: String): String =
    """{"data":{"me":{"id":"$userId","orders":{"totalCount":1,""" +
        """"pageInfo":{"hasNextPage":false,"endCursor":"$cursor"},"edges":[{"node":$orderJson}]}}}}"""
