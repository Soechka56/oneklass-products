package ru.oneklass.products.feature.cart.impl.data.repository

import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutAddressInput
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutOrderRecoveryResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentReadiness
import ru.oneklass.products.feature.cart.impl.data.MockEngineCartGraphQlClient
import ru.oneklass.products.feature.cart.impl.data.checkoutLineJson
import ru.oneklass.products.feature.cart.impl.data.readGraphQlRequest
import ru.oneklass.products.feature.cart.impl.data.respondJson

class CheckoutRepositoryImplTest {
    private val store = StoreId("store-1")
    private val buyer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )
    private val scopeKey = CartScopeKey(buyer.userId, store, "default-channel")
    private val wrapperOnlyDelivery =
        """{"__typename":"Delivery","id":"RGVsaXZlcnk6OTk=","shippingMethod":null}"""

    @Test
    fun `when loading flow selecting pickup warehouse delivery rate and verifying UC-02 then contracts match`() =
        runTest {
            val session = object : SessionReader {
                override val access = MutableStateFlow<AccessScope?>(buyer)
            }
            val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, "chk-c3-1") }
            val operations = mutableListOf<String>()
            var deliveryMethodCallCount = 0
            val engine = MockEngine { request ->
                val body = request.readGraphQlRequest()
                val op = body["operationName"]!!.jsonPrimitive.content
                assertQuerySafety(body["query"]!!.jsonPrimitive.content, op)
                operations += op
                val payload = when (op) {
                    "GetCheckoutFlow" -> getFlowResponseJson()
                    "UpdateCheckoutDeliveryMethod" -> {
                        deliveryMethodCallCount += 1
                        deliveryMethodResponseJson(isPickup = deliveryMethodCallCount == 1)
                    }
                    "UpdateCheckoutShippingAddress" ->
                        """{"data":{"checkoutShippingAddressUpdate":{"checkout":${
                            flowCheckoutJson(addressCity = "New York")
                        },"errors":[]}}}"""
                    "VerifyCheckoutOrder" ->
                        """{"data":{"me":{"id":"buyer-1","orders":{"edges":[""" +
                            """{"node":{"id":"ord-99","number":"1099","status":"UNFULFILLED",""" +
                            """"checkoutId":"chk-c3-1"}}]}}}}"""
                    else -> error("Unexpected op $op")
                }
                respondJson(payload)
            }

            MockEngineCartGraphQlClient(engine).use { client ->
                val repository = CheckoutRepositoryImpl(session, client, idStore)

                val initial = repository.loadCheckoutFlow().getOrThrow()
                assertEquals(CheckoutPaymentReadiness.Unavailable, initial.paymentReadiness)
                assertEquals("US", initial.defaultCountryCode)
                assertNull("Wrapper Delivery.id must not leak as selected method", initial.selectedDeliveryMethodId)
                assertFalse(initial.toString().contains("chk-c3-1"))

                val withPickup = repository.selectDeliveryMethod("wh-1").getOrThrow()
                assertEquals(FulfillmentType.PICKUP, withPickup.activeFulfillment)
                assertEquals("wh-1", withPickup.selectedDeliveryMethodId)
                assertEquals("US", withPickup.defaultCountryCode)

                val withAddress = repository.updateShippingAddress(
                    CheckoutAddressInput("123 Main St", city = "New York", postalCode = "10001", countryCode = "US")
                ).getOrThrow()
                assertEquals("New York, 123 Main St", withAddress.shippingAddressSummary)

                val withRate = repository.selectDeliveryMethod("sm-courier").getOrThrow()
                assertEquals(FulfillmentType.DELIVERY, withRate.activeFulfillment)
                assertEquals("sm-courier", withRate.selectedDeliveryMethodId)
                assertEquals(Money.ofMinor(300L, CurrencyCode("USD")), withRate.snapshot.shippingPrice)
                assertEquals(Money.ofMinor(698L, CurrencyCode("USD")), withRate.snapshot.totalPrice)

                val recovered = repository.verifySubmittedOrder().getOrThrow()
                assertEquals(CheckoutOrderRecoveryResult.OrderConfirmed("ord-99", "1099"), recovered)
                assertNull("Confirmed checkoutId must be cleared locally", idStore.read(scopeKey))
            }

            assertEquals(
                listOf(
                    "GetCheckoutFlow",
                    "UpdateCheckoutDeliveryMethod",
                    "UpdateCheckoutShippingAddress",
                    "UpdateCheckoutDeliveryMethod",
                    "VerifyCheckoutOrder"
                ),
                operations
            )
        }

    @Test
    fun `when UC-02 verify finds no order then active draft is returned or orders are rechecked after checkout loss`() =
        runTest {
            val session = object : SessionReader {
                override val access = MutableStateFlow<AccessScope?>(buyer)
            }
            val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, "chk-c3-1") }
            var orderVerifyCalls = 0
            val engine = MockEngine { request ->
                val body = request.readGraphQlRequest()
                when (val op = body["operationName"]!!.jsonPrimitive.content) {
                    "VerifyCheckoutOrder" -> {
                        orderVerifyCalls += 1
                        if (orderVerifyCalls == 1) {
                            respondJson("""{"data":{"me":{"id":"buyer-1","orders":{"edges":[]}}}}""")
                        } else {
                            respondJson(
                                """{"data":{"me":{"id":"buyer-1","orders":{"edges":[""" +
                                    """{"node":{"id":"ord-late","number":"1100","status":"UNFULFILLED",""" +
                                    """"checkoutId":"chk-c3-1"}}]}}}}"""
                            )
                        }
                    }
                    "GetCheckoutFlow" -> respondJson(
                        """{"data":{"checkout":null,"shop":{"name":"Saleor","availablePaymentGateways":[]}}}"""
                    )
                    else -> error("Unexpected op $op")
                }
            }

            MockEngineCartGraphQlClient(engine).use { client ->
                val repository = CheckoutRepositoryImpl(session, client, idStore)
                val result = repository.verifySubmittedOrder().getOrThrow()
                assertEquals(CheckoutOrderRecoveryResult.OrderConfirmed("ord-late", "1100"), result)
                assertEquals(2, orderVerifyCalls)
                assertNull(idStore.read(scopeKey))
            }
        }

    @Test
    fun `when user switches or checkoutId store clears then cached flow is isolated with no cross-user leakage`() =
        runTest {
            val buyerTwo = buyer.switchAccount(
                userId = UserId("buyer-2"),
                role = UserRole.CUSTOMER,
                activeStoreId = store,
                allowedStoreIds = setOf(store)
            )
            val scopeTwo = CartScopeKey(buyerTwo.userId, store, "default-channel")
            val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
            val session = object : SessionReader {
                override val access = sessionFlow
            }
            val idStore = InMemoryCheckoutIdStore().apply {
                write(scopeKey, "chk-buyer-1")
                write(scopeTwo, "chk-buyer-2")
            }
            var loadCount = 0
            val engine = MockEngine {
                loadCount += 1
                when (loadCount) {
                    1 -> respondJson(
                        """{"data":{"checkout":${
                            flowCheckoutJson(checkoutId = "chk-buyer-1", unitAmount = "1.99", totalAmount = "3.98")
                        },"shop":{"name":"Saleor","defaultCountry":{"code":"US"},""" +
                            """"availablePaymentGateways":[{"id":"gw-1","name":"Test"}]}}}"""
                    )
                    2 -> respondJson(
                        """{"data":{"checkout":${
                            flowCheckoutJson(checkoutId = "chk-buyer-2", unitAmount = "2.50", totalAmount = "5.00")
                        },"shop":{"name":"Saleor","defaultCountry":{"code":"PL"},""" +
                            """"availablePaymentGateways":[]}}}"""
                    )
                    else -> respondJson(
                        """{"data":{"checkout":${
                            flowCheckoutJson(
                                checkoutId = "chk-buyer-2-fresh",
                                unitAmount = "3.00",
                                totalAmount = "6.00"
                            )
                        },"shop":null}}"""
                    )
                }
            }

            MockEngineCartGraphQlClient(engine).use { client ->
                val repository = CheckoutRepositoryImpl(session, client, idStore)

                val firstFlow = repository.loadCheckoutFlow().getOrThrow()
                assertTrue(firstFlow.paymentReadiness is CheckoutPaymentReadiness.Available)

                sessionFlow.value = buyerTwo
                val secondFlow = repository.loadCheckoutFlow().getOrThrow()
                assertNull("Previous user checkoutId must be cleared on user switch", idStore.read(scopeKey))
                assertEquals(CheckoutPaymentReadiness.Unavailable, secondFlow.paymentReadiness)
                assertEquals("PL", secondFlow.defaultCountryCode)
                assertFalse("New user must not get false price change from prior user", secondFlow.requiresPriceReview)

                // Симулируем внешнюю очистку CheckoutIdStore (например, через CartRepository.clearLocalSession).
                idStore.clearAll()
                idStore.write(scopeTwo, "chk-buyer-2-fresh")
                // Сначала вызовем без checkoutId (кэш сбросится), затем с новым checkoutId.
                idStore.remove(scopeTwo)
                assertTrue(repository.verifySubmittedOrder().getOrThrow() is CheckoutOrderRecoveryResult.NotFound)

                idStore.write(scopeTwo, "chk-buyer-2-fresh")
                val freshFlow = repository.loadCheckoutFlow().getOrThrow()
                assertFalse("Cleared checkout store must drop previous snapshot cache", freshFlow.requiresPriceReview)
            }
        }

    @Test
    fun `when session changes mid-request then checkout load cancels without leaking scope`() = runTest {
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val session = object : SessionReader {
            override val access = sessionFlow
        }
        val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, "chk-c3-1") }
        val engine = MockEngine {
            sessionFlow.value = null
            respondJson(
                """{"data":{"checkout":${flowCheckoutJson()},"shop":{"name":"Saleor","availablePaymentGateways":[]}}}"""
            )
        }

        MockEngineCartGraphQlClient(engine).use { client ->
            val repository = CheckoutRepositoryImpl(session, client, idStore)
            val cancelled = try {
                repository.loadCheckoutFlow()
                false
            } catch (_: CancellationException) {
                true
            }
            assertTrue("Session switch mid-request must cancel stale response", cancelled)
        }
    }

    @Test
    fun `when error message echoes checkoutId then it is redacted and staff session is rejected`() = runTest {
        val secretCheckoutId = "Q2hlY2tvdXQ6c2VjcmV0LTk5"
        val staff = buyer.copy(role = UserRole.EMPLOYEE)
        val staffSession = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(staff)
        }
        val buyerSession = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyer)
        }
        val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, secretCheckoutId) }
        val engine = MockEngine {
            respondJson(
                """{"data":{"checkoutCustomerNoteUpdate":{"checkout":null,""" +
                    """"errors":[{"field":"id","code":"INVALID",""" +
                    """"message":"Cannot update $secretCheckoutId"}]}}}"""
            )
        }

        MockEngineCartGraphQlClient(engine).use { client ->
            val staffRepo = CheckoutRepositoryImpl(staffSession, client, idStore)
            assertTrue(staffRepo.loadCheckoutFlow().isFailure)

            val buyerRepo = CheckoutRepositoryImpl(buyerSession, client, idStore)
            val failure = buyerRepo.updateCustomerNote("note").exceptionOrNull()!!
            assertFalse(
                "Error message must never leak checkoutId",
                failure.message.orEmpty().contains(secretCheckoutId)
            )
            assertTrue(failure.message.orEmpty().contains("[REDACTED]"))
        }
    }

    private fun assertQuerySafety(query: String, operationName: String) {
        assertFalse(query.contains("currencyCode"))
        assertFalse(query.contains("transactions"))
        assertFalse(query.contains("checkoutComplete"))
        assertFalse(query.contains("checkoutPaymentCreate"))
        assertFalse(query.contains("transactionInitialize"))
        if (operationName == "GetCheckoutFlow") {
            assertTrue(query.contains("deliveryMethod"))
            assertTrue(query.contains("... on Warehouse"))
            assertTrue(query.contains("... on ShippingMethod"))
            assertTrue(query.contains("defaultCountry"))
            assertTrue(query.contains("fulfillmentAllowUnpaid"))
        }
    }

    private fun getFlowResponseJson(): String =
        """{"data":{"checkout":${flowCheckoutJson(deliveryJson = wrapperOnlyDelivery)},""" +
            """"shop":{"name":"Saleor","defaultCountry":{"code":"US"},"availablePaymentGateways":[]}}}"""

    private fun deliveryMethodResponseJson(isPickup: Boolean): String = if (isPickup) {
        """{"data":{"checkoutDeliveryMethodUpdate":{"checkout":${
            flowCheckoutJson(
                deliveryJson = wrapperOnlyDelivery,
                deliveryMethodJson = """{"__typename":"Warehouse","id":"wh-1","name":"1K"}"""
            )
        },"errors":[]}}}"""
    } else {
        """{"data":{"checkoutDeliveryMethodUpdate":{"checkout":${
            flowCheckoutJson(
                deliveryJson = shippingDelivery("sm-courier", "3.00"),
                deliveryMethodJson = """{"__typename":"ShippingMethod","id":"sm-courier","name":"Courier"}""",
                shippingAmount = "3.00",
                totalAmount = "6.98"
            )
        },"errors":[]}}}"""
    }

    private fun shippingDelivery(rateId: String, shippingAmount: String): String =
        """{"__typename":"Delivery","id":"del-1","shippingMethod":{"id":"$rateId","name":"Courier",""" +
            """"price":{"amount":$shippingAmount,"currency":"USD"}}}"""

    private fun flowCheckoutJson(
        checkoutId: String = "chk-c3-1",
        deliveryJson: String = "null",
        deliveryMethodJson: String = "null",
        addressCity: String? = null,
        unitAmount: String = "1.99",
        shippingAmount: String = "0.00",
        totalAmount: String = "3.98"
    ): String {
        val addrJson = addressCity?.let {
            """{"streetAddress1":"123 Main St","streetAddress2":null,"city":"$it","postalCode":"10001"}"""
        } ?: "null"
        val line = checkoutLineJson(
            lineId = "line-1",
            variantId = "var-1",
            productId = "prod-1",
            quantity = 2,
            unitAmount = unitAmount,
            totalAmount = totalAmount
        )
        return """
            {
              "id": "$checkoutId",
              "quantity": 2,
              "updatedAt": "2027-01-01T12:00:00+00:00",
              "isShippingRequired": true,
              "customerNote": "",
              "authorizeStatus": "NONE",
              "chargeStatus": "NONE",
              "channel": { "slug": "default-channel" },
              "discount": { "amount": 0.00, "currency": "USD" },
              "totalBalance": { "amount": -3.98, "currency": "USD" },
              "subtotalPrice": { "gross": { "amount": 3.98, "currency": "USD" } },
              "shippingPrice": { "gross": { "amount": $shippingAmount, "currency": "USD" } },
              "totalPrice": { "gross": { "amount": $totalAmount, "currency": "USD" } },
              "shippingAddress": $addrJson,
              "delivery": $deliveryJson,
              "deliveryMethod": $deliveryMethodJson,
              "availableCollectionPoints": [
                {
                  "id": "wh-1",
                  "name": "1K Central",
                  "isPrivate": false,
                  "clickAndCollectOption": "LOCAL",
                  "address": { "streetAddress1": "Baumana 1", "city": "Kazan" }
                }
              ],
              "shippingMethods": [
                {
                  "id": "sm-courier",
                  "name": "Partner Courier",
                  "minimumDeliveryDays": 1,
                  "maximumDeliveryDays": 2,
                  "price": { "amount": 3.00, "currency": "USD" }
                }
              ],
              "lines": [$line]
            }
        """.trimIndent()
    }
}
