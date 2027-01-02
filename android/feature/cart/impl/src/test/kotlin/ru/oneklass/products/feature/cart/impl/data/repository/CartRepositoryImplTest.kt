package ru.oneklass.products.feature.cart.impl.data.repository

import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartLineIssue
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.repository.CartQuantity
import ru.oneklass.products.feature.cart.impl.data.MockEngineCartGraphQlClient
import ru.oneklass.products.feature.cart.impl.data.checkoutJson
import ru.oneklass.products.feature.cart.impl.data.checkoutLineJson
import ru.oneklass.products.feature.cart.impl.data.readGraphQlRequest
import ru.oneklass.products.feature.cart.impl.data.respondJson
import ru.oneklass.products.feature.cart.impl.domain.usecase.SetCartQuantityUseCaseImpl

class CartRepositoryImplTest {
    private val storeA = StoreId("store-usd")
    private val storeB = StoreId("store-pln")
    private val buyerA = AccessScope(
        userId = UserId("buyer-a"),
        role = UserRole.CUSTOMER,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when quantity changes 0 to 1 to 2 to 0 through SetCartQuantityUseCase then exact mutations run`() = runTest {
        val operations = mutableListOf<String>()
        val secretCheckoutId = "Q2hlY2tvdXQ6c2VjcmV0LTE="
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA)
        }
        val engine = MockEngine { request ->
            val body = request.readGraphQlRequest()
            val opName = body["operationName"]!!.jsonPrimitive.content
            val query = body["query"]!!.jsonPrimitive.content
            val vars = body["variables"]!!.jsonObject
            assertFalse("Must never request channel.currencyCode", query.contains("currencyCode"))
            assertFalse("Must never request checkout.transactions", query.contains("transactions"))
            operations += opName
            when (opName) {
                "CreateCheckout" -> {
                    val checkout = singleAppleCheckout(secretCheckoutId, 1)
                    respondJson("""{"data":{"checkoutCreate":{"checkout":$checkout,"errors":[]}}}""")
                }
                "UpdateCheckoutLines" -> {
                    val lineInput = vars["lines"]!!.jsonArray.single().jsonObject
                    assertEquals("line-apple", lineInput["lineId"]!!.jsonPrimitive.content)
                    assertNull("Must not send variantId alongside lineId", lineInput["variantId"])
                    val qty = lineInput["quantity"]!!.jsonPrimitive.int
                    val checkout = singleAppleCheckout(secretCheckoutId, qty)
                    respondJson("""{"data":{"checkoutLinesUpdate":{"checkout":$checkout,"errors":[]}}}""")
                }
                "DeleteCheckoutLines" -> {
                    val emptyCheckout = checkoutJson(checkoutId = secretCheckoutId)
                    respondJson("""{"data":{"checkoutLinesDelete":{"checkout":$emptyCheckout,"errors":[]}}}""")
                }
                else -> error("Unexpected operation $opName")
            }
        }

        val idStore = InMemoryCheckoutIdStore()
        MockEngineCartGraphQlClient(engine).use { client ->
            val repository = CartRepositoryImpl(session = session, client = client, checkoutIdStore = idStore)
            val setQty = SetCartQuantityUseCaseImpl(session = session, cart = repository)

            assertEquals(CartQuantity("var-apple", 1), setQty(buyerA, CartQuantity("var-apple", 1)).getOrThrow())
            assertEquals(1, repository.confirmedQuantity("var-apple"))
            assertFalse(repository.cart.value.toString().contains(secretCheckoutId))
            assertFalse(idStore.toString().contains(secretCheckoutId))

            assertEquals(CartQuantity("var-apple", 2), setQty(buyerA, CartQuantity("var-apple", 2)).getOrThrow())
            assertEquals(2, repository.confirmedQuantity("var-apple"))

            // Повторный идентичный setQuantity(2) использует идемпотентный UpdateCheckoutLines без дублирования.
            assertEquals(CartQuantity("var-apple", 2), setQty(buyerA, CartQuantity("var-apple", 2)).getOrThrow())

            assertEquals(CartQuantity("var-apple", 0), setQty(buyerA, CartQuantity("var-apple", 0)).getOrThrow())
            assertEquals(0, repository.confirmedQuantity("var-apple"))
            assertTrue(repository.cart.value.lines.isEmpty())
        }

        assertEquals(
            listOf("CreateCheckout", "UpdateCheckoutLines", "UpdateCheckoutLines", "DeleteCheckoutLines"),
            operations
        )
    }

    @Test
    fun `when server changes price or caps quantity then snapshot exposes price change and stock issues`() = runTest {
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA)
        }
        var step = 0
        val engine = MockEngine { request ->
            val opName = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
            step++
            when (opName) {
                "CreateCheckout" -> {
                    val checkout = singleAppleCheckout("chk-1", 1, "1.99")
                    respondJson("""{"data":{"checkoutCreate":{"checkout":$checkout,"errors":[]}}}""")
                }
                "UpdateCheckoutLines" -> if (step == 2) {
                    // Сервер изменил цену на 2.49 и ограничил количество до 3 вместо 5.
                    respondJson(
                        """{"data":{"checkoutLinesUpdate":{"checkout":${
                            singleAppleCheckout("chk-1", 3, "2.49", "7.47")
                        },"errors":[]}}}"""
                    )
                } else {
                    respondJson(
                        """{"data":{"checkoutLinesUpdate":{"checkout":null,"errors":[""" +
                            """{"field":"quantity","code":"INSUFFICIENT_STOCK","message":"Only 3 left"}]}}}"""
                    )
                }
                "GetCheckout" -> respondJson(
                    """{"data":{"checkout":${singleAppleCheckout("chk-1", 3, "2.49", "7.47", avail = 3)}}}"""
                )
                else -> error("Unexpected operation $opName")
            }
        }

        MockEngineCartGraphQlClient(engine).use { client ->
            val repository = CartRepositoryImpl(session, client, InMemoryCheckoutIdStore())

            repository.setQuantity(CartQuantity("var-apple", 1)).getOrThrow()
            val capped = repository.setQuantity(CartQuantity("var-apple", 5)).getOrThrow()

            assertEquals(CartQuantity("var-apple", 3), capped)
            val line = repository.cart.value.lineForVariant("var-apple")!!
            assertEquals(Money.ofMinor(249L, CurrencyCode("USD")), line.unitPrice)
            assertEquals(Money.ofMinor(199L, CurrencyCode("USD")), line.priorUnitPrice)
            assertTrue(line.hasPriceChange)
            assertTrue(line.issues.any { it is CartLineIssue.QuantityAdjusted && it.confirmedQuantity == 3 })

            val failed = repository.setQuantity(CartQuantity("var-apple", 10)).exceptionOrNull()
            assertTrue(failed is CartOperationException)
            assertEquals(CartErrorReason.INSUFFICIENT_STOCK, (failed as CartOperationException).reason)
            assertEquals(3, failed.availableQuantity)
            // Последнее подтверждённое состояние корзины сохраняется неповреждённым.
            assertEquals(3, repository.confirmedQuantity("var-apple"))
        }
    }

    @Test
    fun `when store or channel or user switches then carts and checkoutIds stay isolated and clear on logout`() =
        runTest {
            val session = object : SessionReader {
                override val access = MutableStateFlow<AccessScope?>(buyerA)
            }
            val resolver = DefaultCartChannelResolver(
                channelByStoreId = mapOf(storeA to "default-channel", storeB to "channel-pln")
            )
            val engine = MockEngine { request ->
                val body = request.readGraphQlRequest()
                val opName = body["operationName"]!!.jsonPrimitive.content
                val channel = body["variables"]!!
                    .jsonObject["input"]
                    ?.jsonObject
                    ?.get("channel")
                    ?.jsonPrimitive
                    ?.content
                when (opName) {
                    "CreateCheckout" -> {
                        val (id, currency) = if (channel == "channel-pln") "chk-pln" to "PLN" else "chk-usd" to "USD"
                        val line = checkoutLineJson(
                            lineId = "line-$channel",
                            variantId = "var-apple",
                            productId = "prod-apple",
                            quantity = 1,
                            unitAmount = if (currency == "PLN") "5.99" else "1.99",
                            totalAmount = if (currency == "PLN") "5.99" else "1.99",
                            currency = currency
                        )
                        val json = checkoutJson(
                            checkoutId = id,
                            channelSlug = channel!!,
                            currency = currency,
                            linesJson = line,
                            totalQuantity = 1,
                            subtotalAmount = if (currency == "PLN") "5.99" else "1.99",
                            totalAmount = if (currency == "PLN") "5.99" else "1.99"
                        )
                        respondJson("""{"data":{"checkoutCreate":{"checkout":$json,"errors":[]}}}""")
                    }
                    else -> error("Unexpected operation $opName")
                }
            }

            val idStore = InMemoryCheckoutIdStore()
            MockEngineCartGraphQlClient(engine).use { client ->
                val repository = CartRepositoryImpl(session, client, idStore, resolver)

                repository.setQuantity(CartQuantity("var-apple", 1)).getOrThrow()
                assertEquals(CurrencyCode("USD"), repository.cart.value.totalPrice?.currency)

                val buyerAStoreB = buyerA.switchStore(storeB)
                session.access.value = buyerAStoreB
                repository.setQuantity(CartQuantity("var-apple", 1)).getOrThrow()
                assertEquals(CurrencyCode("PLN"), repository.cart.value.totalPrice?.currency)

                // Смена аккаунта очищает checkoutId предыдущего пользователя.
                val buyerB = buyerAStoreB.switchAccount(UserId("buyer-b"), UserRole.CUSTOMER, storeA, setOf(storeA))
                session.access.value = buyerB
                repository.setQuantity(CartQuantity("var-apple", 1)).getOrThrow()

                val oldScopeA = ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey(
                    buyerA.userId,
                    storeA,
                    "default-channel"
                )
                assertNull(idStore.read(oldScopeA))

                repository.clearLocalSession()
                assertTrue(repository.cart.value.lines.isEmpty())
                assertFalse(repository.cart.value.hasActiveCheckout)
            }
        }

    @Test
    fun `when clearCart runs then checkoutLinesDelete removes all lines without calling checkoutDelete`() = runTest {
        val operations = mutableListOf<String>()
        val deletedIds = mutableListOf<String>()
        val secretCheckoutId = "Q2hlY2tvdXQ6Y2xlYXItMQ=="
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA)
        }
        val twoLinesJson = listOf(
            checkoutLineJson("line-1", "var-1", "prod-1", quantity = 2, unitAmount = "1.99", totalAmount = "3.98"),
            checkoutLineJson("line-2", "var-2", "prod-2", quantity = 1, unitAmount = "2.50", totalAmount = "2.50")
        ).joinToString(",")
        val fullCheckout = checkoutJson(
            checkoutId = secretCheckoutId,
            linesJson = twoLinesJson,
            totalQuantity = 3,
            subtotalAmount = "6.48",
            totalAmount = "6.48"
        )
        val engine = MockEngine { request ->
            val body = request.readGraphQlRequest()
            val opName = body["operationName"]!!.jsonPrimitive.content
            val query = body["query"]!!.jsonPrimitive.content
            assertFalse("Must never call checkoutDelete", query.contains("checkoutDelete"))
            operations += opName
            when (opName) {
                "GetCurrentUserCheckouts" -> respondJson(
                    """{"data":{"me":{"id":"buyer-a","checkouts":{"edges":[{"node":$fullCheckout}]}}}}"""
                )
                "DeleteCheckoutLines" -> {
                    body["variables"]!!.jsonObject["linesIds"]!!.jsonArray.forEach {
                        deletedIds += it.jsonPrimitive.content
                    }
                    val emptyCheckout = checkoutJson(checkoutId = secretCheckoutId)
                    respondJson("""{"data":{"checkoutLinesDelete":{"checkout":$emptyCheckout,"errors":[]}}}""")
                }
                else -> error("Unexpected operation $opName")
            }
        }

        MockEngineCartGraphQlClient(engine).use { client ->
            val repository = CartRepositoryImpl(session, client, InMemoryCheckoutIdStore())

            val cleared = repository.clearCart().getOrThrow()

            assertTrue(cleared.lines.isEmpty())
            assertEquals(0, cleared.totalQuantity)
            assertTrue(repository.cart.value.lines.isEmpty())
            assertFalse(cleared.toString().contains(secretCheckoutId))
            assertEquals(listOf("line-1", "line-2"), deletedIds)
            assertEquals(listOf("GetCurrentUserCheckouts", "DeleteCheckoutLines"), operations)
        }
    }

    private fun singleAppleCheckout(
        checkoutId: String,
        quantity: Int,
        unitAmount: String = "1.99",
        totalAmount: String = if (quantity == 1) "1.99" else "3.98",
        avail: Int = 50
    ): String = checkoutJson(
        checkoutId = checkoutId,
        linesJson = checkoutLineJson(
            lineId = "line-apple",
            variantId = "var-apple",
            productId = "prod-apple",
            quantity = quantity,
            unitAmount = unitAmount,
            totalAmount = totalAmount,
            quantityAvailable = avail
        ),
        totalQuantity = quantity,
        subtotalAmount = totalAmount,
        totalAmount = totalAmount
    )
}
