package ru.oneklass.products.feature.cart.impl.data.repository

import io.ktor.client.engine.mock.MockEngine
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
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
import ru.oneklass.products.feature.cart.api.domain.repository.CartQuantity
import ru.oneklass.products.feature.cart.impl.data.MockEngineCartGraphQlClient
import ru.oneklass.products.feature.cart.impl.data.checkoutJson
import ru.oneklass.products.feature.cart.impl.data.checkoutLineJson
import ru.oneklass.products.feature.cart.impl.data.readGraphQlRequest
import ru.oneklass.products.feature.cart.impl.data.respondJson

class CartRepositoryConcurrencyAndRecoveryTest {
    private val store = StoreId("store-1")
    private val buyerA = AccessScope(
        userId = UserId("buyer-a"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when response is lost after server applied add then inspection reconciles without duplicate add`() = runTest {
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA)
        }
        val addCalls = AtomicInteger(0)
        val updateCalls = AtomicInteger(0)
        var networkOnline = false
        val idStore = InMemoryCheckoutIdStore().apply {
            write(CartScopeKey(buyerA.userId, store, "default-channel"), "chk-1")
        }

        val engine = MockEngine { request ->
            val opName = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
            when (opName) {
                "AddCheckoutLines" -> {
                    addCalls.incrementAndGet()
                    throw IOException("connection reset after server commit")
                }
                "GetCheckout" -> {
                    if (!networkOnline) throw IOException("still offline")
                    val line = checkoutLineJson("line-1", "var-1", "prod-1", quantity = 1)
                    val chk = checkoutJson("chk-1", linesJson = line, totalQuantity = 1)
                    respondJson("""{"data":{"checkout":$chk}}""")
                }
                "UpdateCheckoutLines" -> {
                    updateCalls.incrementAndGet()
                    val line = checkoutLineJson("line-1", "var-1", "prod-1", quantity = 2, totalAmount = "3.98")
                    respondJson(
                        """{"data":{"checkoutLinesUpdate":{"checkout":${
                            checkoutJson("chk-1", linesJson = line, totalQuantity = 2, totalAmount = "3.98")
                        },"errors":[]}}}"""
                    )
                }
                else -> error("Unexpected operation $opName")
            }
        }

        MockEngineCartGraphQlClient(engine).use { client ->
            val repository = CartRepositoryImpl(session, client, idStore)

            val lost = repository.setQuantity(CartQuantity("var-1", 1)).exceptionOrNull()
            assertTrue(lost is CartOperationException)
            assertEquals(CartErrorReason.NETWORK_UNAVAILABLE, (lost as CartOperationException).reason)

            // Сеть восстановилась: следующий вызов сперва читает checkout и использует UpdateCheckoutLines, а не Add.
            networkOnline = true
            val confirmed = repository.setQuantity(CartQuantity("var-1", 2)).getOrThrow()

            assertEquals(CartQuantity("var-1", 2), confirmed)
            assertEquals(1, addCalls.get())
            assertEquals(1, updateCalls.get())
            assertEquals(2, repository.confirmedQuantity("var-1"))
        }
    }

    @Test
    fun `when different variants mutate concurrently then they progress independently while same variant serializes`() =
        runTest {
            val session = object : SessionReader {
                override val access = MutableStateFlow<AccessScope?>(buyerA)
            }
            val idStore = InMemoryCheckoutIdStore().apply {
                write(CartScopeKey(buyerA.userId, store, "default-channel"), "chk-1")
            }
            val appleGate = CompletableDeferred<Unit>()
            val operations = mutableListOf<String>()
            val serverLines = linkedMapOf(
                "var-apple" to ("line-apple" to 1),
                "var-bread" to ("line-bread" to 1)
            )

            val engine = MockEngine { request ->
                val body = request.readGraphQlRequest()
                val opName = body["operationName"]!!.jsonPrimitive.content
                val vars = body["variables"]!!.jsonObject
                operations += opName
                when (opName) {
                    "GetCheckout" -> respondJson("""{"data":{"checkout":${renderLines("chk-1", serverLines)}}}""")
                    "UpdateCheckoutLines" -> {
                        val lineObj = vars["lines"]!!.jsonArray.single().jsonObject
                        val lineId = lineObj["lineId"]!!.jsonPrimitive.content
                        val qty = lineObj["quantity"]!!.jsonPrimitive.int
                        if (lineId == "line-apple" && qty == 2) {
                            appleGate.await()
                        }
                        val variantKey = if (lineId == "line-apple") "var-apple" else "var-bread"
                        serverLines[variantKey] = lineId to qty
                        val updated = renderLines("chk-1", serverLines)
                        respondJson("""{"data":{"checkoutLinesUpdate":{"checkout":$updated,"errors":[]}}}""")
                    }
                    else -> error("Unexpected operation $opName")
                }
            }

            MockEngineCartGraphQlClient(engine).use { client ->
                val repository = CartRepositoryImpl(session, client, idStore)
                repository.sync().getOrThrow()

                val slowApple = async(start = CoroutineStart.UNDISPATCHED) {
                    repository.setQuantity(CartQuantity("var-apple", 2))
                }
                val queuedApple = async(start = CoroutineStart.UNDISPATCHED) {
                    repository.setQuantity(CartQuantity("var-apple", 3))
                }

                // Другой вариант var-bread завершается немедленно, не ожидая блокировки var-apple.
                val fastBread = repository.setQuantity(CartQuantity("var-bread", 4)).getOrThrow()
                assertEquals(CartQuantity("var-bread", 4), fastBread)
                assertTrue(slowApple.isActive)

                appleGate.complete(Unit)
                val appleResults = listOf(slowApple, queuedApple).awaitAll().map { it.getOrThrow() }
                assertEquals(listOf(CartQuantity("var-apple", 2), CartQuantity("var-apple", 3)), appleResults)
                assertEquals(3, repository.confirmedQuantity("var-apple"))
                assertEquals(4, repository.confirmedQuantity("var-bread"))
            }
        }

    @Test
    fun `when user switches during in-flight write or coroutine cancels then stale response is discarded`() = runTest {
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA)
        }
        val gate = CompletableDeferred<Unit>()
        val engine = MockEngine { request ->
            val opName = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
            if (opName == "CreateCheckout") {
                gate.await()
                val line = checkoutLineJson("line-1", "var-1", "prod-1", quantity = 1)
                val chk = checkoutJson("chk-a", linesJson = line, totalQuantity = 1)
                respondJson("""{"data":{"checkoutCreate":{"checkout":$chk,"errors":[]}}}""")
            } else {
                error("Unexpected $opName")
            }
        }

        val idStore = InMemoryCheckoutIdStore()
        MockEngineCartGraphQlClient(engine).use { client ->
            val repository = CartRepositoryImpl(session, client, idStore)

            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                repository.setQuantity(CartQuantity("var-1", 1))
            }
            session.access.value = buyerA.switchAccount(UserId("buyer-b"), UserRole.CUSTOMER, store, setOf(store))
            gate.complete(Unit)

            val threwCancellation = try {
                pending.await()
                false
            } catch (_: CancellationException) {
                true
            }
            assertTrue(threwCancellation)
            assertNull(idStore.read(CartScopeKey(buyerA.userId, store, "default-channel")))
            assertTrue(repository.cart.value.lines.isEmpty())
        }
    }

    @Test
    fun `when local checkoutId is absent then sync recovers server checkout from me checkouts`() = runTest {
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA)
        }
        val engine = MockEngine { request ->
            val opName = request.readGraphQlRequest()["operationName"]!!.jsonPrimitive.content
            assertEquals("GetCurrentUserCheckouts", opName)
            val line = checkoutLineJson("line-rec", "var-rec", "prod-rec", quantity = 2, totalAmount = "3.98")
            val chk = checkoutJson("chk-recovered", linesJson = line, totalQuantity = 2, totalAmount = "3.98")
            respondJson("""{"data":{"me":{"id":"buyer-a","checkouts":{"edges":[{"node":$chk}]}}}}""")
        }

        val idStore = InMemoryCheckoutIdStore()
        MockEngineCartGraphQlClient(engine).use { client ->
            val repository = CartRepositoryImpl(session, client, idStore)
            val synced = repository.sync().getOrThrow()

            assertEquals(2, synced.quantityOf("var-rec"))
            assertEquals(2, repository.confirmedQuantity("var-rec"))
            assertEquals("chk-recovered", idStore.read(CartScopeKey(buyerA.userId, store, "default-channel")))
        }
    }

    private fun renderLines(checkoutId: String, lines: Map<String, Pair<String, Int>>): String {
        val items = lines.entries.joinToString(",") { (variantId, pair) ->
            checkoutLineJson(
                lineId = pair.first,
                variantId = variantId,
                productId = "prod-$variantId",
                quantity = pair.second
            )
        }
        return checkoutJson(
            checkoutId = checkoutId,
            linesJson = items,
            totalQuantity = lines.values.sumOf { it.second }
        )
    }
}
