package ru.oneklass.products.feature.cart.impl.presentation.basket

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.repository.CartQuantity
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
class CartViewModelTest {
    private val usd = CurrencyCode("USD")
    private val store = StoreId("store-baumana")
    private val buyer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when quantity transitions 0 to 1 to 2 to 1 to 0 then single line and server totals stay synced`() =
        withHarness(
            handler = { request ->
                val body = request.readGraphQlRequest()
                val op = body["operationName"]!!.jsonPrimitive.content
                val vars = body["variables"]!!.jsonObject
                when (op) {
                    "GetCurrentUserCheckouts" -> respondJson(
                        """{"data":{"me":{"id":"buyer-1","checkouts":{"edges":[]}}}}"""
                    )
                    "CreateCheckout" -> respondJson(
                        """{"data":{"checkoutCreate":{"checkout":${appleCheckout(1)},"errors":[]}}}"""
                    )
                    "UpdateCheckoutLines" -> {
                        val qty = vars["lines"]!!.jsonArray.single().jsonObject["quantity"]!!.jsonPrimitive.int
                        respondJson(
                            """{"data":{"checkoutLinesUpdate":{"checkout":${appleCheckout(qty)},"errors":[]}}}"""
                        )
                    }
                    "DeleteCheckoutLines" -> respondJson(
                        """{"data":{"checkoutLinesDelete":{"checkout":${checkoutJson()},"errors":[]}}}"""
                    )
                    else -> error("Unexpected $op")
                }
            }
        ) { harness ->
            assertEquals(listOf(AnalyticsScreen("cart_basket")), harness.openedScreens)
            assertTrue(harness.viewModel.state.value.lines.isEmpty())
            assertEquals("store-baumana", harness.viewModel.state.value.fulfillment.storeName)

            harness.setCartQuantity(buyer, CartQuantity("var-apple", 1)).getOrThrow()
            runCurrent()
            assertEquals(1, harness.viewModel.state.value.lines.size)
            assertEquals(1, harness.viewModel.state.value.lines.single().confirmedQuantity)
            assertEquals(Money.ofMinor(199L, usd), harness.viewModel.state.value.summary.total)
            assertNull(resolveCheckoutBlockReason(harness.viewModel.state.value))

            // Устаревший lineId отбрасывается без отправки запроса.
            harness.viewModel.onIntent(CartIntent.SetLineQuantity("stale-line-id", "var-apple", 5))
            runCurrent()
            assertEquals(1, harness.viewModel.state.value.lines.single().confirmedQuantity)

            harness.viewModel.onIntent(CartIntent.SetLineQuantity("line-apple", "var-apple", 2))
            runCurrent()
            assertEquals(1, harness.viewModel.state.value.lines.size)
            assertEquals(2, harness.viewModel.state.value.lines.single().confirmedQuantity)
            assertEquals(Money.ofMinor(398L, usd), harness.viewModel.state.value.lines.single().lineTotal)
            assertEquals(Money.ofMinor(398L, usd), harness.viewModel.state.value.summary.total)

            harness.viewModel.onIntent(CartIntent.SetLineQuantity("line-apple", "var-apple", 1))
            runCurrent()
            assertEquals(1, harness.viewModel.state.value.lines.single().confirmedQuantity)
            assertEquals(Money.ofMinor(199L, usd), harness.viewModel.state.value.summary.total)

            harness.viewModel.onIntent(CartIntent.SetLineQuantity("line-apple", "var-apple", 0))
            runCurrent()
            assertTrue(harness.viewModel.state.value.lines.isEmpty())
            assertEquals(0, harness.viewModel.state.value.summary.itemCount)
            assertNull(harness.viewModel.state.value.summary.total)
        }

    @Test
    fun `when two variants share productId then mutations and removal remain independent`() = runTest {
        val gateOneLiter = CompletableDeferred<Unit>()
        val quantities = linkedMapOf("var-1l" to 1, "var-500ml" to 1)
        withHarness(
            handler = { request ->
                val body = request.readGraphQlRequest()
                val op = body["operationName"]!!.jsonPrimitive.content
                val vars = body["variables"]!!.jsonObject
                when (op) {
                    "GetCurrentUserCheckouts" -> {
                        val node = twoVariantsJson(quantities)
                        respondJson("""{"data":{"me":{"id":"buyer-1","checkouts":{"edges":[{"node":$node}]}}}}""")
                    }
                    "UpdateCheckoutLines" -> {
                        val lineObj = vars["lines"]!!.jsonArray.single().jsonObject
                        val lineId = lineObj["lineId"]!!.jsonPrimitive.content
                        val qty = lineObj["quantity"]!!.jsonPrimitive.int
                        if (lineId == "line-1l") gateOneLiter.await()
                        val key = if (lineId == "line-1l") "var-1l" else "var-500ml"
                        quantities[key] = qty
                        val updated = twoVariantsJson(quantities)
                        respondJson("""{"data":{"checkoutLinesUpdate":{"checkout":$updated,"errors":[]}}}""")
                    }
                    "DeleteCheckoutLines" -> {
                        val ids = vars["linesIds"]!!.jsonArray.map { it.jsonPrimitive.content }
                        if ("line-1l" in ids) quantities.remove("var-1l")
                        val remaining = twoVariantsJson(quantities)
                        respondJson("""{"data":{"checkoutLinesDelete":{"checkout":$remaining,"errors":[]}}}""")
                    }
                    else -> error("Unexpected $op")
                }
            }
        ) { harness ->
            assertEquals(2, harness.viewModel.state.value.lines.size)

            harness.viewModel.onIntent(CartIntent.SetLineQuantity("line-1l", "var-1l", 3))
            runCurrent()
            val lockedOneLiter = harness.viewModel.state.value.lines.first { it.lineId == "line-1l" }
            val freeHalfLiter = harness.viewModel.state.value.lines.first { it.lineId == "line-500ml" }
            assertTrue(lockedOneLiter.isUpdating)
            assertFalse(freeHalfLiter.isUpdating)

            harness.viewModel.onIntent(CartIntent.SetLineQuantity("line-500ml", "var-500ml", 2))
            runCurrent()
            assertEquals(2, harness.viewModel.state.value.lines.first { it.lineId == "line-500ml" }.confirmedQuantity)
            assertTrue(harness.viewModel.state.value.lines.first { it.lineId == "line-1l" }.isUpdating)

            gateOneLiter.complete(Unit)
            runCurrent()
            assertEquals(3, harness.viewModel.state.value.lines.first { it.lineId == "line-1l" }.confirmedQuantity)

            harness.viewModel.onIntent(CartIntent.RemoveLine("line-1l", "var-1l"))
            runCurrent()
            assertEquals(listOf("line-500ml"), harness.viewModel.state.value.lines.map { it.lineId })
            assertEquals(2, harness.viewModel.state.value.lines.single().confirmedQuantity)
        }
    }

    @Test
    fun `when double tapping same line before server response then duplicate action is blocked`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val updateCalls = AtomicInteger(0)
        withHarness(
            handler = { request ->
                val body = request.readGraphQlRequest()
                when (val op = body["operationName"]!!.jsonPrimitive.content) {
                    "GetCurrentUserCheckouts" -> respondJson(
                        """{"data":{"me":{"id":"buyer-1","checkouts":{"edges":[{"node":${appleCheckout(1)}}]}}}}"""
                    )
                    "UpdateCheckoutLines" -> {
                        updateCalls.incrementAndGet()
                        gate.await()
                        val qty = body["variables"]!!.jsonObject["lines"]!!
                            .jsonArray.single().jsonObject["quantity"]!!.jsonPrimitive.int
                        respondJson(
                            """{"data":{"checkoutLinesUpdate":{"checkout":${appleCheckout(qty)},"errors":[]}}}"""
                        )
                    }
                    else -> error("Unexpected $op")
                }
            }
        ) { harness ->
            harness.viewModel.onIntent(CartIntent.SetLineQuantity("line-apple", "var-apple", 2))
            runCurrent()
            assertTrue(harness.viewModel.state.value.lines.single().isUpdating)
            assertEquals(1, harness.viewModel.state.value.lines.single().confirmedQuantity)
            assertEquals(CartCheckoutBlockReason.UPDATING, resolveCheckoutBlockReason(harness.viewModel.state.value))

            harness.viewModel.onIntent(CartIntent.SetLineQuantity("line-apple", "var-apple", 3))
            harness.viewModel.onIntent(CartIntent.RemoveLine("line-apple", "var-apple"))
            runCurrent()
            assertEquals(1, updateCalls.get())

            gate.complete(Unit)
            runCurrent()
            assertFalse(harness.viewModel.state.value.lines.single().isUpdating)
            assertEquals(2, harness.viewModel.state.value.lines.single().confirmedQuantity)
        }
    }

    @Test
    fun `when user requests and confirms clear cart then checkoutLinesDelete removes all lines`() = runTest {
        val deletedLineIds = mutableListOf<String>()
        val quantities = linkedMapOf("var-1l" to 2, "var-500ml" to 1)
        withHarness(
            handler = { request ->
                val body = request.readGraphQlRequest()
                val op = body["operationName"]!!.jsonPrimitive.content
                assertFalse(body["query"]!!.jsonPrimitive.content.contains("checkoutDelete"))
                when (op) {
                    "GetCurrentUserCheckouts" -> {
                        val node = twoVariantsJson(quantities)
                        respondJson("""{"data":{"me":{"id":"buyer-1","checkouts":{"edges":[{"node":$node}]}}}}""")
                    }
                    "DeleteCheckoutLines" -> {
                        body["variables"]!!.jsonObject["linesIds"]!!.jsonArray.forEach {
                            deletedLineIds += it.jsonPrimitive.content
                        }
                        respondJson(
                            """{"data":{"checkoutLinesDelete":{"checkout":${checkoutJson()},"errors":[]}}}"""
                        )
                    }
                    else -> error("Unexpected $op")
                }
            }
        ) { harness ->
            harness.viewModel.onIntent(CartIntent.RequestClearCart)
            assertTrue(harness.viewModel.state.value.isClearConfirmationVisible)

            harness.viewModel.onIntent(CartIntent.DismissClearCart)
            assertFalse(harness.viewModel.state.value.isClearConfirmationVisible)
            assertTrue(deletedLineIds.isEmpty())

            harness.viewModel.onIntent(CartIntent.RequestClearCart)
            harness.viewModel.onIntent(CartIntent.ConfirmClearCart)
            runCurrent()

            assertFalse(harness.viewModel.state.value.isClearConfirmationVisible)
            assertFalse(harness.viewModel.state.value.isClearingCart)
            assertTrue(harness.viewModel.state.value.lines.isEmpty())
            assertEquals(listOf("line-1l", "line-500ml"), deletedLineIds)
        }
    }

    @Test
    fun `when reopening cart with new ViewModel then state is restored from server via sync`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyer)
        }
        val engine = dispatchedMockEngine(dispatcher) { request ->
            val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
            when (op) {
                "GetCurrentUserCheckouts" -> respondJson(
                    """{"data":{"me":{"id":"buyer-1","checkouts":{"edges":[{"node":${appleCheckout(2)}}]}}}}"""
                )
                "GetCheckout" -> respondJson("""{"data":{"checkout":${appleCheckout(2)}}}""")
                else -> error("Unexpected $op")
            }
        }
        val client = MockEngineCartGraphQlClient(engine)
        val repo = CartRepositoryImpl(session, client, InMemoryCheckoutIdStore())
        val firstVm = CartViewModel(
            session = session,
            cartReader = repo,
            cartRepository = repo,
            setCartQuantity = SetCartQuantityUseCaseImpl(session, repo),
            clearCart = ClearCartUseCaseImpl(session, repo),
            analytics = AnalyticsTracker { }
        )
        var reopenedVm: CartViewModel? = null
        try {
            runCurrent()
            assertEquals(2, firstVm.state.value.lines.single().confirmedQuantity)
            firstVm.viewModelScope.cancel()
            runCurrent()

            val freshRepo = CartRepositoryImpl(session, client, InMemoryCheckoutIdStore())
            reopenedVm = CartViewModel(
                session = session,
                cartReader = freshRepo,
                cartRepository = freshRepo,
                setCartQuantity = SetCartQuantityUseCaseImpl(session, freshRepo),
                clearCart = ClearCartUseCaseImpl(session, freshRepo),
                analytics = AnalyticsTracker { }
            )
            runCurrent()
            assertEquals(2, reopenedVm.state.value.lines.single().confirmedQuantity)
            assertEquals(Money.ofMinor(398L, usd), reopenedVm.state.value.summary.total)
            assertEquals("store-baumana", reopenedVm.state.value.fulfillment.storeName)
        } finally {
            firstVm.viewModelScope.cancel()
            reopenedVm?.viewModelScope?.cancel()
            runCurrent()
            client.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when server changes price before checkout then changes revision requires fresh consent before navigating`() =
        runTest {
            var syncStep = 0
            withHarness(
                handler = { request ->
                    when (val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content) {
                        "GetCurrentUserCheckouts" -> {
                            val node = appleCheckout(2, "1.99", "3.98")
                            respondJson("""{"data":{"me":{"id":"buyer-1","checkouts":{"edges":[{"node":$node}]}}}}""")
                        }
                        "GetCheckout" -> {
                            syncStep++
                            val json = when (syncStep) {
                                1 -> appleCheckout(2, "2.49", "4.98", priorUnit = "1.99")
                                2 -> appleCheckout(2, "2.99", "5.98", priorUnit = "2.49")
                                else -> appleCheckout(2, "2.99", "5.98", priorUnit = "2.49")
                            }
                            respondJson("""{"data":{"checkout":$json}}""")
                        }
                        else -> error("Unexpected $op")
                    }
                }
            ) { harness ->
                harness.viewModel.effects.test {
                    harness.viewModel.onIntent(CartIntent.SelectFulfillment(FulfillmentType.DELIVERY))
                    assertEquals(FulfillmentType.DELIVERY, harness.viewModel.state.value.fulfillment.selected)
                    assertNull(harness.viewModel.state.value.summary.deliveryFee)

                    harness.viewModel.onIntent(CartIntent.ChangeStore)
                    assertEquals(CartEffect.OpenStorePicker, awaitItem())
                    harness.viewModel.onIntent(CartIntent.NavigateToCatalog)
                    assertEquals(CartEffect.NavigateToCatalog, awaitItem())

                    harness.viewModel.onIntent(CartIntent.ProceedToCheckout)
                    runCurrent()
                    val firstSheet = harness.viewModel.state.value.changesSheet
                    assertNotNull(firstSheet)
                    assertFalse(firstSheet!!.canConfirm)
                    assertEquals(Money.ofMinor(199L, usd), firstSheet.items.single().previousUnitPrice)
                    assertEquals(Money.ofMinor(249L, usd), firstSheet.items.single().updatedUnitPrice)

                    harness.viewModel.onIntent(CartIntent.SetChangesConsent(firstSheet.revision, true))
                    assertTrue(harness.viewModel.state.value.changesSheet!!.canConfirm)

                    // Цена изменилась повторно — согласие от старой ревизии инвалидируется.
                    harness.viewModel.onIntent(CartIntent.ConfirmChanges(firstSheet.revision))
                    runCurrent()
                    val secondSheet = harness.viewModel.state.value.changesSheet!!
                    assertTrue(secondSheet.revision != firstSheet.revision)
                    assertTrue(secondSheet.isConsentInvalidated)
                    assertFalse(secondSheet.canConfirm)

                    harness.viewModel.onIntent(CartIntent.DismissChanges)
                    assertNull(harness.viewModel.state.value.changesSheet)

                    harness.viewModel.onIntent(CartIntent.ProceedToCheckout)
                    runCurrent()
                    val reopenedSheet = harness.viewModel.state.value.changesSheet!!
                    harness.viewModel.onIntent(CartIntent.SetChangesConsent(reopenedSheet.revision, true))
                    harness.viewModel.onIntent(CartIntent.ConfirmChanges(reopenedSheet.revision))
                    runCurrent()

                    assertNull(harness.viewModel.state.value.changesSheet)
                    assertEquals(CartEffect.OpenCheckout(FulfillmentType.DELIVERY), awaitItem())

                    // После подтверждения повторный переход без расхождений сразу открывает checkout.
                    harness.viewModel.onIntent(CartIntent.ProceedToCheckout)
                    runCurrent()
                    assertNull(harness.viewModel.state.value.changesSheet)
                    assertEquals(CartEffect.OpenCheckout(FulfillmentType.DELIVERY), awaitItem())
                }
            }
        }

    private fun appleCheckout(
        quantity: Int,
        unit: String = "1.99",
        total: String = if (quantity == 1) "1.99" else "3.98",
        priorUnit: String? = null
    ): String = checkoutJson(
        linesJson = checkoutLineJson(
            lineId = "line-apple",
            variantId = "var-apple",
            productId = "prod-apple",
            quantity = quantity,
            unitAmount = unit,
            totalAmount = total,
            priorUnitAmount = priorUnit
        ),
        totalQuantity = quantity,
        subtotalAmount = total,
        totalAmount = total
    )

    private fun twoVariantsJson(quantities: Map<String, Int>): String {
        val lines = quantities.entries.map { (variantId, qty) ->
            val isOneLiter = variantId == "var-1l"
            val unitCents = if (isOneLiter) 199L else 120L
            checkoutLineJson(
                lineId = if (isOneLiter) "line-1l" else "line-500ml",
                variantId = variantId,
                productId = "prod-milk",
                productName = "Milk 3.2%",
                variantName = if (isOneLiter) "1L" else "500ml",
                quantity = qty,
                unitAmount = formatUsd(unitCents),
                totalAmount = formatUsd(unitCents * qty)
            )
        }
        val totalCents = quantities.entries.sumOf { (v, q) -> (if (v == "var-1l") 199L else 120L) * q }
        val totalText = formatUsd(totalCents)
        return checkoutJson(
            linesJson = lines.joinToString(","),
            totalQuantity = quantities.values.sum(),
            subtotalAmount = totalText,
            totalAmount = totalText
        )
    }

    private fun formatUsd(cents: Long): String = "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"

    private data class CartHarness(
        val session: MutableStateFlow<AccessScope?>,
        val repository: CartRepositoryImpl,
        val setCartQuantity: SetCartQuantityUseCaseImpl,
        val viewModel: CartViewModel,
        val openedScreens: List<AnalyticsScreen>
    )

    private fun dispatchedMockEngine(
        dispatcher: CoroutineDispatcher,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData
    ): MockEngine = MockEngine(
        MockEngineConfig().apply {
            this.dispatcher = dispatcher
            addHandler(handler)
        }
    )

    private fun withHarness(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
        block: suspend TestScope.(CartHarness) -> Unit
    ) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val sessionReader = object : SessionReader {
            override val access = sessionFlow
        }
        val openedScreens = mutableListOf<AnalyticsScreen>()
        val client = MockEngineCartGraphQlClient(dispatchedMockEngine(dispatcher, handler))
        val repo = CartRepositoryImpl(sessionReader, client, InMemoryCheckoutIdStore())
        val setQty = SetCartQuantityUseCaseImpl(sessionReader, repo)
        val clearCart = ClearCartUseCaseImpl(sessionReader, repo)
        val vm = CartViewModel(
            session = sessionReader,
            cartReader = repo,
            cartRepository = repo,
            setCartQuantity = setQty,
            clearCart = clearCart,
            analytics = AnalyticsTracker { openedScreens += it }
        )
        try {
            runCurrent()
            block(CartHarness(sessionFlow, repo, setQty, vm, openedScreens))
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            client.close()
            Dispatchers.resetMain()
        }
    }
}
