package ru.oneklass.products.feature.cart.impl.presentation.basket

import androidx.lifecycle.viewModelScope
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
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
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.impl.data.MockEngineCartGraphQlClient
import ru.oneklass.products.feature.cart.impl.data.checkoutJson
import ru.oneklass.products.feature.cart.impl.data.checkoutLineJson
import ru.oneklass.products.feature.cart.impl.data.readGraphQlRequest
import ru.oneklass.products.feature.cart.impl.data.repository.CartRepositoryImpl
import ru.oneklass.products.feature.cart.impl.data.repository.InMemoryCheckoutIdStore
import ru.oneklass.products.feature.cart.impl.data.respondJson
import ru.oneklass.products.feature.cart.impl.domain.usecase.ClearCartUseCaseImpl
import ru.oneklass.products.feature.cart.impl.domain.usecase.SetCartQuantityUseCaseImpl

@OptIn(ExperimentalCoroutinesApi::class)
class CartViewModelResilienceAndPrivacyTest {
    private val store = StoreId("store-1")
    private val buyerA = AccessScope(
        userId = UserId("buyer-a"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )
    private val buyerB = buyerA.switchAccount(UserId("buyer-b"), UserRole.CUSTOMER, store, setOf(store))

    @Test
    fun `when server rejects stock or quantity limit or availability then confirmed qty and issues show`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyerA)
        var mutationAttempt = 0
        val engine = dispatchedMockEngine(dispatcher) { request ->
            when (val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content) {
                "GetCurrentUserCheckouts" -> respondJson(
                    """{"data":{"me":{"id":"buyer-a","checkouts":{"edges":[{"node":${lineCheckout(3, 3)}}]}}}}"""
                )
                "UpdateCheckoutLines" -> {
                    mutationAttempt++
                    val code = when (mutationAttempt) {
                        1 -> "INSUFFICIENT_STOCK"
                        2 -> "QUANTITY_GREATER_THAN_LIMIT"
                        else -> "PRODUCT_UNAVAILABLE_FOR_PURCHASE"
                    }
                    respondJson(
                        """{"data":{"checkoutLinesUpdate":{"checkout":null,"errors":[""" +
                            """{"field":"quantity","code":"$code","message":"Rejected $code"}]}}}"""
                    )
                }
                "GetCheckout" -> respondJson("""{"data":{"checkout":${lineCheckout(3, 3)}}}""")
                else -> error("Unexpected $op")
            }
        }
        val client = MockEngineCartGraphQlClient(engine)
        val vm = createViewModel(sessionFlow, client)
        try {
            runCurrent()
            vm.onIntent(CartIntent.SetLineQuantity("line-1", "var-1", 10))
            runCurrent()
            val afterStock = vm.state.value.lines.single()
            assertEquals(3, afterStock.confirmedQuantity)
            assertEquals(CartLineAvailability.LowStock(3), afterStock.availability)
            assertNotNull(afterStock.saveErrorMessage)
            assertNull(afterStock.retryQuantity)
            assertFalse(resolveQuantityControlState(afterStock, true).canIncrease)

            vm.onIntent(CartIntent.SetLineQuantity("line-1", "var-1", 4))
            runCurrent()
            val afterLimit = vm.state.value.lines.single()
            assertEquals(3, afterLimit.confirmedQuantity)
            assertTrue(afterLimit.availability is CartLineAvailability.LowStock)
            assertNotNull(afterLimit.saveErrorMessage)

            vm.onIntent(CartIntent.SetLineQuantity("line-1", "var-1", 2))
            runCurrent()
            val afterUnavailable = vm.state.value.lines.single()
            assertEquals(3, afterUnavailable.confirmedQuantity)
            assertEquals(CartLineAvailability.Unavailable, afterUnavailable.availability)
            assertEquals(CartCheckoutBlockReason.LINE_ISSUES, resolveCheckoutBlockReason(vm.state.value))
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            client.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when network fails and recovers then RetryLineSave reconciles and confirms quantity`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyerA)
        var online = true
        val updateCalls = AtomicInteger(0)
        val engine = dispatchedMockEngine(dispatcher) { request ->
            when (val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content) {
                "GetCurrentUserCheckouts" -> respondJson(
                    """{"data":{"me":{"id":"buyer-a","checkouts":{"edges":[{"node":${lineCheckout(1, 50)}}]}}}}"""
                )
                "UpdateCheckoutLines" -> {
                    val attempt = updateCalls.incrementAndGet()
                    if (!online) throw IOException("connection lost")
                    if (attempt == 3) throw SocketTimeoutException("read timeout after server commit")
                    respondJson(
                        """{"data":{"checkoutLinesUpdate":{"checkout":${lineCheckout(2, 50)},"errors":[]}}}"""
                    )
                }
                "GetCheckout" -> {
                    if (!online) throw IOException("offline reconcile")
                    val qty = if (updateCalls.get() >= 3) 3 else 1
                    respondJson("""{"data":{"checkout":${lineCheckout(qty, 50)}}}""")
                }
                else -> error("Unexpected $op")
            }
        }
        val client = MockEngineCartGraphQlClient(engine)
        val vm = createViewModel(sessionFlow, client)
        try {
            runCurrent()
            online = false
            vm.onIntent(CartIntent.SetLineQuantity("line-1", "var-1", 2))
            runCurrent()
            val failedLine = vm.state.value.lines.single()
            assertEquals(1, failedLine.confirmedQuantity)
            assertNotNull(failedLine.saveErrorMessage)
            assertEquals(2, failedLine.retryQuantity)
            assertTrue(canRetryLineSave(failedLine, canEditLines = true, isClearingCart = false))

            online = true
            vm.onIntent(CartIntent.RetryLineSave("line-1", "var-1", 2))
            runCurrent()
            val retriedLine = vm.state.value.lines.single()
            assertEquals(2, retriedLine.confirmedQuantity)
            assertNull(retriedLine.saveErrorMessage)
            assertNull(retriedLine.retryQuantity)

            // Таймаут, при котором сервер фактически применил qty = 3 -> reconcile возвращает подтверждённые 3.
            vm.onIntent(CartIntent.SetLineQuantity("line-1", "var-1", 3))
            runCurrent()
            val reconciledLine = vm.state.value.lines.single()
            assertEquals(3, reconciledLine.confirmedQuantity)
            assertNull(reconciledLine.saveErrorMessage)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            client.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when logging out or switching account mid-flight then stale response is discarded and storage clears`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyerA)
            val updateGate = CompletableDeferred<Unit>()
            val idStore = InMemoryCheckoutIdStore()
            val engine = dispatchedMockEngine(dispatcher) { request ->
                val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
                when (op) {
                    "GetCurrentUserCheckouts" -> {
                        val user = sessionFlow.value?.userId?.value
                        val nodeJson = if (user == "buyer-a") {
                            lineCheckout(1, 50, "Q2hlY2tvdXQ6YS0x", "line-a", "var-a")
                        } else {
                            lineCheckout(4, 50, "Q2hlY2tvdXQ6Yi0x", "line-b", "var-b")
                        }
                        val meJson = """{"id":"$user","checkouts":{"edges":[{"node":$nodeJson}]}}"""
                        respondJson("""{"data":{"me":$meJson}}""")
                    }
                    "UpdateCheckoutLines" -> {
                        updateGate.await()
                        val late = lineCheckout(
                            9,
                            50,
                            checkoutId = "Q2hlY2tvdXQ6YS0x",
                            lineId = "line-a",
                            variantId = "var-a"
                        )
                        respondJson("""{"data":{"checkoutLinesUpdate":{"checkout":$late,"errors":[]}}}""")
                    }
                    else -> error("Unexpected $op")
                }
            }
            val client = MockEngineCartGraphQlClient(engine)
            val vm = createViewModel(sessionFlow, client, idStore)
            try {
                runCurrent()
                assertEquals(listOf("line-a"), vm.state.value.lines.map { it.lineId })

                vm.onIntent(CartIntent.SetLineQuantity("line-a", "var-a", 9))
                runCurrent()
                assertTrue(vm.state.value.lines.single().isUpdating)

                sessionFlow.value = buyerB
                runCurrent()
                updateGate.complete(Unit)
                runCurrent()

                assertEquals(listOf("line-b"), vm.state.value.lines.map { it.lineId })
                assertEquals(4, vm.state.value.lines.single().confirmedQuantity)
                assertNull(idStore.read(CartScopeKey(buyerA.userId, store, "default-channel")))

                sessionFlow.value = null
                runCurrent()
                assertTrue(vm.state.value.lines.isEmpty())
                assertNull(idStore.read(CartScopeKey(buyerB.userId, store, "default-channel")))
            } finally {
                vm.viewModelScope.cancel()
                runCurrent()
                client.close()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `when server errors echo checkoutId then UI state snapshot store and error messages never leak it`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val secretCheckoutId = "Q2hlY2tvdXQ6c2VjcmV0LWlkLTQy"
        val sessionFlow = MutableStateFlow<AccessScope?>(buyerA)
        val idStore = InMemoryCheckoutIdStore()
        val engine = dispatchedMockEngine(dispatcher) { request ->
            val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
            val body = when (op) {
                "GetCurrentUserCheckouts" ->
                    """{"data":{"me":{"id":"buyer-a","checkouts":{"edges":[{"node":${
                        lineCheckout(1, 50, checkoutId = secretCheckoutId)
                    }}]}}}}"""
                "UpdateCheckoutLines" ->
                    """{"data":{"checkoutLinesUpdate":{"checkout":null,"errors":[""" +
                        """{"field":"id","code":"INSUFFICIENT_STOCK",""" +
                        """"message":"Stock error for checkoutId=$secretCheckoutId"}]}}}"""
                "GetCheckout" -> """{"data":{"checkout":${lineCheckout(1, 1, checkoutId = secretCheckoutId)}}}"""
                else -> error("Unexpected $op")
            }
            respondJson(body)
        }
        val client = MockEngineCartGraphQlClient(engine)
        val sessionReader = object : SessionReader {
            override val access = sessionFlow
        }
        val repo = CartRepositoryImpl(sessionReader, client, idStore)
        val vm = CartViewModel(
            session = sessionReader,
            cartReader = repo,
            cartRepository = repo,
            setCartQuantity = SetCartQuantityUseCaseImpl(sessionReader, repo),
            clearCart = ClearCartUseCaseImpl(sessionReader, repo),
            analytics = AnalyticsTracker { }
        )
        try {
            runCurrent()
            vm.onIntent(CartIntent.SetLineQuantity("line-1", "var-1", 5))
            runCurrent()

            assertFalse("checkoutId leaked into CartUiState", vm.state.value.toString().contains(secretCheckoutId))
            assertFalse(
                "checkoutId leaked into CartSnapshot",
                repo.cart.value.toString().contains(secretCheckoutId)
            )
            assertFalse("checkoutId leaked into CheckoutIdStore", idStore.toString().contains(secretCheckoutId))
            assertFalse("checkoutId leaked into CartRepositoryImpl", repo.toString().contains(secretCheckoutId))
            assertNotNull(vm.state.value.lines.single().saveErrorMessage)
            assertFalse(vm.state.value.lines.single().saveErrorMessage!!.contains(secretCheckoutId))
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            client.close()
            Dispatchers.resetMain()
        }
    }

    private fun dispatchedMockEngine(
        dispatcher: CoroutineDispatcher,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData
    ): MockEngine = MockEngine(
        MockEngineConfig().apply {
            this.dispatcher = dispatcher
            addHandler(handler)
        }
    )

    private fun createViewModel(
        sessionFlow: MutableStateFlow<AccessScope?>,
        client: MockEngineCartGraphQlClient,
        idStore: InMemoryCheckoutIdStore = InMemoryCheckoutIdStore()
    ): CartViewModel {
        val reader = object : SessionReader {
            override val access = sessionFlow
        }
        val repo = CartRepositoryImpl(reader, client, idStore)
        return CartViewModel(
            session = reader,
            cartReader = repo,
            cartRepository = repo,
            setCartQuantity = SetCartQuantityUseCaseImpl(reader, repo),
            clearCart = ClearCartUseCaseImpl(reader, repo),
            analytics = AnalyticsTracker { }
        )
    }

    private fun lineCheckout(
        quantity: Int,
        available: Int,
        checkoutId: String = "Q2hlY2tvdXQ6MQ==",
        lineId: String = "line-1",
        variantId: String = "var-1"
    ): String {
        val totalCents = 199L * quantity
        val totalText = "${totalCents / 100}.${(totalCents % 100).toString().padStart(2, '0')}"
        return checkoutJson(
            checkoutId = checkoutId,
            linesJson = checkoutLineJson(
                lineId = lineId,
                variantId = variantId,
                productId = "prod-1",
                quantity = quantity,
                unitAmount = "1.99",
                totalAmount = totalText,
                quantityAvailable = available
            ),
            totalQuantity = quantity,
            subtotalAmount = totalText,
            totalAmount = totalText
        )
    }
}
