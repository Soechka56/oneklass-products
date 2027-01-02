package ru.oneklass.products.feature.cart.impl.data.repository

import io.ktor.client.engine.mock.MockEngine
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutCompletionOutcome
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutOrderRecoveryResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentReadiness
import ru.oneklass.products.feature.cart.impl.data.MockEngineCartGraphQlClient
import ru.oneklass.products.feature.cart.impl.data.checkoutJson
import ru.oneklass.products.feature.cart.impl.data.checkoutLineJson
import ru.oneklass.products.feature.cart.impl.data.readGraphQlRequest
import ru.oneklass.products.feature.cart.impl.data.respondJson

class CheckoutCompletionRepositoryTest {
    private val store = StoreId("store-1")
    private val otherStore = StoreId("store-2")
    private val buyer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store, otherStore),
        generation = SessionGeneration.INITIAL
    )
    private val scopeKey = CartScopeKey(buyer.userId, store, "default-channel")
    private val otherScopeKey = CartScopeKey(buyer.userId, otherStore, "default-channel")
    private val rawUuid = "11223344-5566-7788-9900-aabbccddeeff"
    private val relayCheckoutId = Base64.getEncoder()
        .encodeToString("Checkout:$rawUuid".toByteArray(StandardCharsets.UTF_8))

    @Test
    fun `when payment gateway is available then completeCheckout confirms order and clears only confirmed scope`() =
        runTest {
            val session = sessionOf(buyer)
            val idStore = InMemoryCheckoutIdStore().apply {
                write(scopeKey, relayCheckoutId)
                write(otherScopeKey, "chk-other-store")
            }
            val engine = MockEngine { request ->
                val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
                when (op) {
                    "GetCheckout" -> respondJson("""{"data":{"checkout":${baseCartJson(relayCheckoutId)}}}""")
                    "GetCheckoutFlow" -> respondJson(
                        flowResponseJson(gatewaysJson = """[{"id":"gw-1","name":"Test"}]""")
                    )
                    "CompleteCheckout" -> respondJson(
                        """{"data":{"checkoutComplete":{"order":{"id":"T3JkZXI6MTAx","number":"1101",""" +
                            """"status":"UNFULFILLED","checkoutId":"$relayCheckoutId"},""" +
                            """"confirmationNeeded":false,"confirmationData":null,"errors":[]}}}"""
                    )
                    else -> error("Unexpected op $op")
                }
            }

            MockEngineCartGraphQlClient(engine).use { client ->
                val cartRepo = CartRepositoryImpl(session, client, idStore)
                cartRepo.sync().getOrThrow()
                assertEquals(2, cartRepo.cart.value.totalQuantity)

                val checkoutRepo = CheckoutRepositoryImpl(
                    session = session,
                    client = client,
                    checkoutIdStore = idStore,
                    onOrderConfirmed = cartRepo::clearConfirmedCheckout
                )
                val loaded = checkoutRepo.loadCheckoutFlow().getOrThrow()
                assertTrue(loaded.paymentReadiness is CheckoutPaymentReadiness.Available)

                val outcome = checkoutRepo.completeCheckout().getOrThrow()
                assertEquals(CheckoutCompletionOutcome.Confirmed("T3JkZXI6MTAx", "1101"), outcome)
                assertNull("Confirmed scope checkoutId must be cleared", idStore.read(scopeKey))
                assertEquals(
                    "Other store checkoutId must remain intact",
                    "chk-other-store",
                    idStore.read(otherScopeKey)
                )
                assertTrue("Confirmed cart snapshot must be cleared", cartRepo.cart.value.lines.isEmpty())
                assertEquals(0, cartRepo.cart.value.totalQuantity)
            }
        }

    @Test
    fun `when fulfillmentAllowUnpaid is true without gateways then completeCheckout succeeds and clears cart`() =
        runTest {
            val session = sessionOf(buyer)
            val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, relayCheckoutId) }
            val clearedScopes = mutableListOf<CartScopeKey>()
            val engine = MockEngine { request ->
                val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
                when (op) {
                    "GetCheckoutFlow" -> respondJson(flowResponseJson(allowUnpaid = true, gatewaysJson = "[]"))
                    "CompleteCheckout" -> respondJson(
                        """{"data":{"checkoutComplete":{"order":{"id":"T3JkZXI6MjAy","number":"1202",""" +
                            """"status":"UNFULFILLED","checkoutId":"$rawUuid"},""" +
                            """"confirmationNeeded":false,"confirmationData":null,"errors":[]}}}"""
                    )
                    else -> error("Unexpected op $op")
                }
            }

            MockEngineCartGraphQlClient(engine).use { client ->
                val repo = CheckoutRepositoryImpl(
                    session = session,
                    client = client,
                    checkoutIdStore = idStore,
                    onOrderConfirmed = { clearedScopes += it }
                )
                val flow = repo.loadCheckoutFlow().getOrThrow()
                assertTrue(flow.paymentReadiness is CheckoutPaymentReadiness.UnpaidAllowed)

                val outcome = repo.completeCheckout().getOrThrow()
                assertEquals(CheckoutCompletionOutcome.Confirmed("T3JkZXI6MjAy", "1202"), outcome)
                assertNull(idStore.read(scopeKey))
                assertEquals(listOf(scopeKey), clearedScopes)
            }
        }

    @Test
    fun `when gateways empty and fulfillmentAllowUnpaid false then checkoutComplete is never called`() = runTest {
        val session = sessionOf(buyer)
        val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, relayCheckoutId) }
        var completeCalls = 0
        var clearedCalls = 0
        val engine = MockEngine { request ->
            val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
            when (op) {
                "GetCheckoutFlow" -> respondJson(flowResponseJson(allowUnpaid = false, gatewaysJson = "[]"))
                "CompleteCheckout" -> {
                    completeCalls += 1
                    error("checkoutComplete must never be called when payment is unavailable")
                }
                else -> error("Unexpected op $op")
            }
        }

        MockEngineCartGraphQlClient(engine).use { client ->
            val repo = CheckoutRepositoryImpl(
                session = session,
                client = client,
                checkoutIdStore = idStore,
                onOrderConfirmed = { clearedCalls += 1 }
            )
            // Даже без предварительного loadCheckoutFlow репозиторий проверяет shop и блокирует мутацию.
            val outcome = repo.completeCheckout().getOrThrow()
            assertTrue(outcome is CheckoutCompletionOutcome.BlockedPaymentUnavailable)
            assertEquals(0, completeCalls)
            assertEquals(0, clearedCalls)
            assertEquals(relayCheckoutId, idStore.read(scopeKey))
        }
    }

    @Test
    fun `when confirmationNeeded is true then cart stays intact until verifySubmittedOrder confirms`() = runTest {
        val session = sessionOf(buyer)
        val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, relayCheckoutId) }
        var clearedCalls = 0
        var completeCalls = 0
        val engine = MockEngine { request ->
            val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
            when (op) {
                "GetCheckoutFlow" -> respondJson(flowResponseJson(gatewaysJson = """[{"id":"gw-1","name":"3DS"}]"""))
                "CompleteCheckout" -> {
                    completeCalls += 1
                    respondJson(
                        """{"data":{"checkoutComplete":{"order":null,"confirmationNeeded":true,""" +
                            """"confirmationData":"{\"action\":\"3ds\"}","errors":[]}}}"""
                    )
                }
                "VerifyCheckoutOrder" -> respondJson(
                    """{"data":{"me":{"id":"buyer-1","orders":{"edges":[{"node":{"id":"T3JkZXI6MzAz",""" +
                        """"number":"1303","status":"UNFULFILLED","checkoutId":"${rawUuid.uppercase()}"}}]}}}}"""
                )
                else -> error("Unexpected op $op")
            }
        }

        MockEngineCartGraphQlClient(engine).use { client ->
            val repo = CheckoutRepositoryImpl(
                session = session,
                client = client,
                checkoutIdStore = idStore,
                onOrderConfirmed = { clearedCalls += 1 }
            )
            repo.loadCheckoutFlow().getOrThrow()

            val outcome = repo.completeCheckout().getOrThrow()
            assertEquals(
                CheckoutCompletionOutcome.ConfirmationRequired(
                    confirmationData = """{"action":"3ds"}""",
                    orderId = null,
                    orderNumber = null
                ),
                outcome
            )
            assertEquals(relayCheckoutId, idStore.read(scopeKey))
            assertEquals(0, clearedCalls)

            val verified = repo.verifySubmittedOrder().getOrThrow()
            assertEquals(CheckoutOrderRecoveryResult.OrderConfirmed("T3JkZXI6MzAz", "1303"), verified)
            assertEquals(1, completeCalls)
            assertNull(idStore.read(scopeKey))
            assertEquals(1, clearedCalls)
        }
    }

    @Test
    fun `when completeCheckout is called concurrently then exactly one checkoutComplete request is sent`() = runTest {
        val session = sessionOf(buyer)
        val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, relayCheckoutId) }
        val enteredMutation = CompletableDeferred<Unit>()
        val releaseMutation = CompletableDeferred<Unit>()
        var completeCalls = 0
        val engine = MockEngine { request ->
            val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
            when (op) {
                "GetCheckoutFlow" -> respondJson(flowResponseJson(allowUnpaid = true))
                "CompleteCheckout" -> {
                    completeCalls += 1
                    enteredMutation.complete(Unit)
                    releaseMutation.await()
                    respondJson(
                        """{"data":{"checkoutComplete":{"order":{"id":"T3JkZXI6NDA0","number":"1404",""" +
                            """"status":"UNFULFILLED","checkoutId":"$relayCheckoutId"},""" +
                            """"confirmationNeeded":false,"confirmationData":null,"errors":[]}}}"""
                    )
                }
                else -> error("Unexpected op $op")
            }
        }

        MockEngineCartGraphQlClient(engine).use { client ->
            val repo = CheckoutRepositoryImpl(session, client, idStore)
            repo.loadCheckoutFlow().getOrThrow()

            val first = async { repo.completeCheckout() }
            enteredMutation.await()
            val second = async { repo.completeCheckout() }
            releaseMutation.complete(Unit)

            val firstOutcome = first.await().getOrThrow()
            val secondOutcome = second.await().getOrThrow()
            assertEquals(CheckoutCompletionOutcome.Confirmed("T3JkZXI6NDA0", "1404"), firstOutcome)
            assertEquals(firstOutcome, secondOutcome)
            assertEquals("Concurrent double-tap must send exactly 1 checkoutComplete", 1, completeCalls)
        }
    }

    @Test
    fun `when completeCheckout times out and order exists by raw UUID then recovery confirms without duplicate`() =
        runTest {
            val session = sessionOf(buyer)
            val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, relayCheckoutId) }
            var completeCalls = 0
            var clearedCalls = 0
            val engine = MockEngine { request ->
                val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
                when (op) {
                    "GetCheckoutFlow" -> respondJson(flowResponseJson(allowUnpaid = true))
                    "CompleteCheckout" -> {
                        completeCalls += 1
                        throw SocketTimeoutException("Response lost")
                    }
                    "VerifyCheckoutOrder" -> respondJson(
                        """{"data":{"me":{"id":"buyer-1","orders":{"edges":[{"node":{"id":"T3JkZXI6NTA1",""" +
                            """"number":"1505","status":"UNFULFILLED","checkoutId":"${rawUuid.uppercase()}"}}]}}}}"""
                    )
                    else -> error("Unexpected op $op")
                }
            }

            MockEngineCartGraphQlClient(engine).use { client ->
                val repo = CheckoutRepositoryImpl(
                    session = session,
                    client = client,
                    checkoutIdStore = idStore,
                    onOrderConfirmed = { clearedCalls += 1 }
                )
                repo.loadCheckoutFlow().getOrThrow()

                val outcome = repo.completeCheckout().getOrThrow()
                assertEquals(CheckoutCompletionOutcome.Confirmed("T3JkZXI6NTA1", "1505"), outcome)
                assertEquals(1, completeCalls)
                assertEquals(1, clearedCalls)
                assertNull(idStore.read(scopeKey))
            }
        }

    @Test
    fun `when response and immediate verify both lose network then retry verifies without duplicating mutation`() =
        runTest {
            val session = sessionOf(buyer)
            val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, relayCheckoutId) }
            var completeCalls = 0
            var verifyCalls = 0
            var clearedCalls = 0
            val engine = MockEngine { request ->
                val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
                when (op) {
                    "GetCheckoutFlow" -> respondJson(flowResponseJson(allowUnpaid = true))
                    "CompleteCheckout" -> {
                        completeCalls += 1
                        throw IOException("Network dropped")
                    }
                    "VerifyCheckoutOrder" -> {
                        verifyCalls += 1
                        if (verifyCalls == 1) {
                            throw IOException("Still offline")
                        }
                        respondJson(
                            """{"data":{"me":{"id":"buyer-1","orders":{"edges":[{"node":{"id":"T3JkZXI6NjA2",""" +
                                """"number":"1606","status":"UNFULFILLED","checkoutId":"$relayCheckoutId"}}]}}}}"""
                        )
                    }
                    else -> error("Unexpected op $op")
                }
            }

            MockEngineCartGraphQlClient(engine).use { client ->
                val repo = CheckoutRepositoryImpl(
                    session = session,
                    client = client,
                    checkoutIdStore = idStore,
                    onOrderConfirmed = { clearedCalls += 1 }
                )
                repo.loadCheckoutFlow().getOrThrow()

                val firstAttempt = repo.completeCheckout().getOrThrow()
                assertTrue(firstAttempt is CheckoutCompletionOutcome.VerificationRequired)
                assertEquals(1, completeCalls)
                assertEquals(0, clearedCalls)
                assertEquals(relayCheckoutId, idStore.read(scopeKey))

                // Повторный вызов при pendingVerification обязан выполнить сверку, а не вторую мутацию.
                val secondAttempt = repo.completeCheckout().getOrThrow()
                assertEquals(CheckoutCompletionOutcome.Confirmed("T3JkZXI6NjA2", "1606"), secondAttempt)
                assertEquals("Blind duplicate checkoutComplete is forbidden", 1, completeCalls)
                assertEquals(2, verifyCalls)
                assertEquals(1, clearedCalls)
                assertNull(idStore.read(scopeKey))
            }
        }

    @Test
    fun `when timeout recovery confirms draft is still active then pending flag clears without duplicate`() = runTest {
        val session = sessionOf(buyer)
        val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, relayCheckoutId) }
        var completeCalls = 0
        val engine = MockEngine { request ->
            val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
            when (op) {
                "GetCheckoutFlow" -> respondJson(flowResponseJson(allowUnpaid = true))
                "CompleteCheckout" -> {
                    completeCalls += 1
                    if (completeCalls == 1) {
                        throw SocketTimeoutException("Timeout before server processed")
                    }
                    respondJson(
                        """{"data":{"checkoutComplete":{"order":{"id":"T3JkZXI6NzA3","number":"1707",""" +
                            """"status":"UNFULFILLED","checkoutId":"$relayCheckoutId"},""" +
                            """"confirmationNeeded":false,"confirmationData":null,"errors":[]}}}"""
                    )
                }
                "VerifyCheckoutOrder" -> respondJson("""{"data":{"me":{"id":"buyer-1","orders":{"edges":[]}}}}""")
                else -> error("Unexpected op $op")
            }
        }

        MockEngineCartGraphQlClient(engine).use { client ->
            val repo = CheckoutRepositoryImpl(session, client, idStore)
            repo.loadCheckoutFlow().getOrThrow()

            val firstFailure = repo.completeCheckout().exceptionOrNull() as CartOperationException
            assertEquals(CartErrorReason.TIMEOUT, firstFailure.reason)
            assertEquals(1, completeCalls)
            assertEquals(relayCheckoutId, idStore.read(scopeKey))

            // После снятия pendingVerification явная повторная попытка завершает заказ.
            val confirmed = repo.completeCheckout().getOrThrow()
            assertEquals(CheckoutCompletionOutcome.Confirmed("T3JkZXI6NzA3", "1707"), confirmed)
            assertEquals(2, completeCalls)
            assertNull(idStore.read(scopeKey))
        }
    }

    @Test
    fun `when business errors happen then cart stays intact and checkoutId plus uuid are redacted`() = runTest {
        val session = sessionOf(buyer)
        val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, relayCheckoutId) }
        var clearedCalls = 0
        var attempt = 0
        val engine = MockEngine { request ->
            val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
            when (op) {
                "GetCheckoutFlow" -> respondJson(flowResponseJson(allowUnpaid = true))
                "CompleteCheckout" -> {
                    attempt += 1
                    val (code, msg) = if (attempt == 1) {
                        "CHECKOUT_NOT_FULLY_PAID" to "Checkout $relayCheckoutId is not paid"
                    } else {
                        "INSUFFICIENT_STOCK" to "Checkout $rawUuid has insufficient stock"
                    }
                    respondJson(
                        """{"data":{"checkoutComplete":{"order":null,"confirmationNeeded":false,""" +
                            """"confirmationData":null,"errors":[{"field":"id","code":"$code","message":"$msg"}]}}}"""
                    )
                }
                else -> error("Unexpected op $op")
            }
        }

        MockEngineCartGraphQlClient(engine).use { client ->
            val repo = CheckoutRepositoryImpl(
                session = session,
                client = client,
                checkoutIdStore = idStore,
                onOrderConfirmed = { clearedCalls += 1 }
            )
            repo.loadCheckoutFlow().getOrThrow()

            val unpaidError = repo.completeCheckout().exceptionOrNull() as CartOperationException
            assertEquals("CHECKOUT_NOT_FULLY_PAID", unpaidError.errorCode)
            assertFalse(unpaidError.message.orEmpty().contains(relayCheckoutId))
            assertTrue(unpaidError.message.orEmpty().contains("[REDACTED]"))

            val stockError = repo.completeCheckout().exceptionOrNull() as CartOperationException
            assertEquals(CartErrorReason.INSUFFICIENT_STOCK, stockError.reason)
            assertEquals("INSUFFICIENT_STOCK", stockError.errorCode)
            assertFalse(stockError.message.orEmpty().contains(rawUuid, ignoreCase = true))
            assertTrue(stockError.message.orEmpty().contains("[REDACTED]"))

            assertEquals(0, clearedCalls)
            assertNotNull(idStore.read(scopeKey))
        }
    }

    @Test
    fun `when session switches mid-completeCheckout then cancellation discards result without clearing new session`() =
        runTest {
            val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
            val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, relayCheckoutId) }
            var clearedCalls = 0
            val engine = MockEngine { request ->
                val op = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
                when (op) {
                    "GetCheckoutFlow" -> respondJson(flowResponseJson(allowUnpaid = true))
                    "CompleteCheckout" -> {
                        sessionFlow.value = null
                        respondJson(
                            """{"data":{"checkoutComplete":{"order":{"id":"T3JkZXI6ODA4","number":"1808",""" +
                                """"status":"UNFULFILLED","checkoutId":"$relayCheckoutId"},""" +
                                """"confirmationNeeded":false,"confirmationData":null,"errors":[]}}}"""
                        )
                    }
                    else -> error("Unexpected op $op")
                }
            }

            MockEngineCartGraphQlClient(engine).use { client ->
                val repo = CheckoutRepositoryImpl(
                    session = object : SessionReader {
                        override val access = sessionFlow
                    },
                    client = client,
                    checkoutIdStore = idStore,
                    onOrderConfirmed = { clearedCalls += 1 }
                )
                repo.loadCheckoutFlow().getOrThrow()

                val cancelled = try {
                    repo.completeCheckout()
                    false
                } catch (_: CancellationException) {
                    true
                }
                assertTrue(cancelled)
                assertEquals(0, clearedCalls)
            }
        }

    @Test
    fun `when matching checkoutId across exact relay and uuid formats then equivalence works safely`() {
        assertTrue(CheckoutIdMatcher.matches(relayCheckoutId, relayCheckoutId))
        assertTrue(CheckoutIdMatcher.matches(relayCheckoutId, rawUuid))
        assertTrue(CheckoutIdMatcher.matches(relayCheckoutId, rawUuid.uppercase()))
        assertTrue(CheckoutIdMatcher.matches(rawUuid, relayCheckoutId))
        assertTrue(CheckoutIdMatcher.matches("Checkout:$rawUuid", relayCheckoutId))
        assertFalse(CheckoutIdMatcher.matches(relayCheckoutId, "22223344-5566-7788-9900-aabbccddeeff"))
        assertFalse(CheckoutIdMatcher.matches(relayCheckoutId, "not-valid-base64!!!"))
        assertFalse(CheckoutIdMatcher.matches(relayCheckoutId, null))
        assertFalse(CheckoutIdMatcher.matches(" ", relayCheckoutId))
    }

    private fun sessionOf(scope: AccessScope?): SessionReader = object : SessionReader {
        override val access = MutableStateFlow(scope)
    }

    private fun baseCartJson(checkoutId: String): String = checkoutJson(
        checkoutId = checkoutId,
        linesJson = checkoutLineJson(
            lineId = "line-1",
            variantId = "var-1",
            productId = "prod-1",
            quantity = 2,
            unitAmount = "1.99",
            totalAmount = "3.98"
        ),
        totalQuantity = 2,
        subtotalAmount = "3.98",
        totalAmount = "3.98"
    )

    private fun flowResponseJson(allowUnpaid: Boolean = false, gatewaysJson: String = "[]"): String {
        val line = checkoutLineJson(
            lineId = "line-1",
            variantId = "var-1",
            productId = "prod-1",
            quantity = 2,
            unitAmount = "1.99",
            totalAmount = "3.98"
        )
        return """
            {
              "data": {
                "checkout": {
                  "id": "$relayCheckoutId",
                  "quantity": 2,
                  "updatedAt": "2027-01-02T10:00:00+00:00",
                  "isShippingRequired": true,
                  "customerNote": "",
                  "authorizeStatus": "NONE",
                  "chargeStatus": "NONE",
                  "channel": { "slug": "default-channel" },
                  "discount": { "amount": 0.00, "currency": "USD" },
                  "totalBalance": { "amount": -3.98, "currency": "USD" },
                  "subtotalPrice": { "gross": { "amount": 3.98, "currency": "USD" } },
                  "shippingPrice": { "gross": { "amount": 0.00, "currency": "USD" } },
                  "totalPrice": { "gross": { "amount": 3.98, "currency": "USD" } },
                  "shippingAddress": null,
                  "delivery": null,
                  "deliveryMethod": {"__typename":"Warehouse","id":"wh-1","name":"1K Central"},
                  "availableCollectionPoints": [
                    {
                      "id": "wh-1",
                      "name": "1K Central",
                      "isPrivate": false,
                      "clickAndCollectOption": "LOCAL",
                      "address": { "streetAddress1": "Baumana 1", "city": "Kazan" }
                    }
                  ],
                  "shippingMethods": [],
                  "lines": [$line]
                },
                "shop": {
                  "name": "Saleor",
                  "defaultCountry": { "code": "US" },
                  "fulfillmentAllowUnpaid": $allowUnpaid,
                  "availablePaymentGateways": $gatewaysJson
                }
              }
            }
        """.trimIndent()
    }
}
