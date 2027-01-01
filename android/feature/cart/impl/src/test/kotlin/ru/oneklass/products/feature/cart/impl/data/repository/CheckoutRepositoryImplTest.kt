package ru.oneklass.products.feature.cart.impl.data.repository

import io.ktor.client.engine.mock.MockEngine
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

    @Test
    fun `when checkout flow loads updates address selects delivery and verifies UC-02 order then contracts match`() =
        runTest {
            val session = object : SessionReader {
                override val access = MutableStateFlow<AccessScope?>(buyer)
            }
            val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, "chk-c3-1") }
            val operations = mutableListOf<String>()
            val engine = MockEngine { request ->
                val body = request.readGraphQlRequest()
                val op = body["operationName"]!!.jsonPrimitive.content
                val query = body["query"]!!.jsonPrimitive.content
                assertFalse(query.contains("currencyCode"))
                assertFalse(query.contains("transactions"))
                assertFalse(query.contains("checkoutComplete"))
                operations += op
                when (op) {
                    "GetCheckoutFlow" -> respondJson(
                        """{"data":{"checkout":${flowCheckoutJson(selectedMethodId = null)},""" +
                            """"shop":{"name":"Saleor","availablePaymentGateways":[]}}}"""
                    )
                    "UpdateCheckoutShippingAddress" -> respondJson(
                        """{"data":{"checkoutShippingAddressUpdate":{"checkout":${
                            flowCheckoutJson(selectedMethodId = null, addressCity = "Kazan")
                        },"errors":[]}}}"""
                    )
                    "UpdateCheckoutDeliveryMethod" -> respondJson(
                        """{"data":{"checkoutDeliveryMethodUpdate":{"checkout":${
                            flowCheckoutJson(
                                selectedMethodId = "sm-courier",
                                shippingAmount = "3.00",
                                totalAmount = "6.98"
                            )
                        },"errors":[]}}}"""
                    )
                    "VerifyCheckoutOrder" -> respondJson(
                        """{"data":{"me":{"id":"buyer-1","orders":{"edges":[""" +
                            """{"node":{"id":"ord-99","number":"1099","status":"UNFULFILLED",""" +
                            """"checkoutId":"chk-c3-1"}}]}}}}"""
                    )
                    else -> error("Unexpected op $op")
                }
            }

            MockEngineCartGraphQlClient(engine).use { client ->
                val repository = CheckoutRepositoryImpl(session, client, idStore)

                val initial = repository.loadCheckoutFlow().getOrThrow()
                assertEquals(CheckoutPaymentReadiness.Unavailable, initial.paymentReadiness)
                assertEquals(1, initial.collectionPoints.size)
                assertTrue(initial.hasClickAndCollect)
                assertEquals(Money.ofMinor(-398L, CurrencyCode("USD")), initial.totalBalance)

                val withAddress = repository.updateShippingAddress(
                    CheckoutAddressInput(
                        streetAddress1 = "Lenina 10",
                        city = "Kazan",
                        postalCode = "420000",
                        countryCode = "RU"
                    )
                ).getOrThrow()
                assertEquals("Kazan, Lenina 10", withAddress.shippingAddressSummary)
                assertEquals(1, withAddress.shippingRates.size)

                val withRate = repository.selectDeliveryMethod("sm-courier").getOrThrow()
                assertEquals(FulfillmentType.DELIVERY, withRate.activeFulfillment)
                assertEquals(Money.ofMinor(300L, CurrencyCode("USD")), withRate.snapshot.shippingPrice)
                assertEquals(Money.ofMinor(698L, CurrencyCode("USD")), withRate.snapshot.totalPrice)

                val recovered = repository.verifySubmittedOrder().getOrThrow()
                assertEquals(CheckoutOrderRecoveryResult.OrderConfirmed("ord-99", "1099"), recovered)
                assertNull("Confirmed checkoutId must be cleared locally", idStore.read(scopeKey))
            }

            assertEquals(
                listOf(
                    "GetCheckoutFlow",
                    "UpdateCheckoutShippingAddress",
                    "UpdateCheckoutDeliveryMethod",
                    "VerifyCheckoutOrder"
                ),
                operations
            )
        }

    @Test
    fun `when UC-02 verify finds no order then active checkout draft is returned`() = runTest {
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyer)
        }
        val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, "chk-c3-1") }
        val engine = MockEngine { request ->
            val body = request.readGraphQlRequest()
            when (val op = body["operationName"]!!.jsonPrimitive.content) {
                "VerifyCheckoutOrder" -> respondJson(
                    """{"data":{"me":{"id":"buyer-1","orders":{"edges":[]}}}}"""
                )
                "GetCheckoutFlow" -> respondJson(
                    """{"data":{"checkout":${flowCheckoutJson(selectedMethodId = null)},""" +
                        """"shop":{"name":"Saleor","availablePaymentGateways":[]}}}"""
                )
                else -> error("Unexpected op $op")
            }
        }

        MockEngineCartGraphQlClient(engine).use { client ->
            val repository = CheckoutRepositoryImpl(session, client, idStore)
            val result = repository.verifySubmittedOrder().getOrThrow()
            assertTrue(result is CheckoutOrderRecoveryResult.DraftStillActive)
            assertEquals("chk-c3-1", idStore.read(scopeKey))
        }
    }

    @Test
    fun `when session changes mid-request then checkout load fails with cancellation without leaking scope`() =
        runTest {
            val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
            val session = object : SessionReader {
                override val access = sessionFlow
            }
            val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, "chk-c3-1") }
            val engine = MockEngine {
                sessionFlow.value = null
                respondJson(
                    """{"data":{"checkout":${flowCheckoutJson(selectedMethodId = null)},""" +
                        """"shop":{"name":"Saleor","availablePaymentGateways":[]}}}"""
                )
            }

            MockEngineCartGraphQlClient(engine).use { client ->
                val repository = CheckoutRepositoryImpl(session, client, idStore)
                val cancelled = try {
                    repository.loadCheckoutFlow()
                    false
                } catch (_: kotlinx.coroutines.CancellationException) {
                    true
                }
                assertTrue("Session switch mid-request must cancel stale response", cancelled)
            }
        }

    @Test
    fun `when mutation returns checkout error then failure surfaces and staff session is rejected`() = runTest {
        val staff = buyer.copy(role = UserRole.EMPLOYEE)
        val staffSession = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(staff)
        }
        val buyerSession = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyer)
        }
        val idStore = InMemoryCheckoutIdStore().apply { write(scopeKey, "chk-c3-1") }
        val engine = MockEngine {
            respondJson(
                """{"data":{"checkoutCustomerNoteUpdate":{"checkout":null,""" +
                    """"errors":[{"field":"customerNote","code":"INVALID","message":"Too long"}]}}}"""
            )
        }

        MockEngineCartGraphQlClient(engine).use { client ->
            val staffRepo = CheckoutRepositoryImpl(staffSession, client, idStore)
            assertTrue(staffRepo.loadCheckoutFlow().isFailure)

            val buyerRepo = CheckoutRepositoryImpl(buyerSession, client, idStore)
            assertTrue(buyerRepo.updateCustomerNote("very long note").isFailure)
        }
    }

    private fun flowCheckoutJson(
        selectedMethodId: String?,
        addressCity: String? = null,
        shippingAmount: String = "0.00",
        totalAmount: String = "3.98"
    ): String {
        val deliveryJson = selectedMethodId?.let {
            """{"__typename":"Delivery","id":"del-1","shippingMethod":{"id":"$it","name":"Courier",""" +
                """"price":{"amount":$shippingAmount,"currency":"USD"}}}"""
        } ?: "null"
        val addrJson = addressCity?.let {
            """{"streetAddress1":"Lenina 10","streetAddress2":null,"city":"$it","postalCode":"420000"}"""
        } ?: "null"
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
              "id": "chk-c3-1",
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
