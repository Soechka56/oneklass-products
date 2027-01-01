package ru.oneklass.products.feature.orders.impl.data.repository

import io.ktor.client.engine.mock.MockEngine
import io.ktor.http.HttpStatusCode
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.orders.api.domain.model.OrderAccessDeniedException
import ru.oneklass.products.feature.orders.api.domain.model.OrderNetworkException
import ru.oneklass.products.feature.orders.api.domain.model.OrderUnavailableException
import ru.oneklass.products.feature.orders.impl.data.MockEngineOrdersGraphQlClient
import ru.oneklass.products.feature.orders.impl.data.readGraphQlRequest
import ru.oneklass.products.feature.orders.impl.data.respondJson
import ru.oneklass.products.feature.orders.impl.data.sampleOrderJson

class OrderRepositoryImplTest {
    private val buyerA = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = StoreId("store-1"),
        allowedStoreIds = setOf(StoreId("store-1")),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when customer has empty history then empty list returns cleanly without error`() = runTest {
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA)
        }
        val engine = MockEngine { request ->
            val query = request.readGraphQlRequest()["query"]!!.jsonPrimitive.content
            assertFalse("Must not query privileged channel.currencyCode", query.contains("currencyCode"))
            respondJson(
                """{"data":{"me":{"id":"buyer-1","orders":{"totalCount":0,""" +
                    """"pageInfo":{"hasNextPage":false,"endCursor":null},"edges":[]}}}}"""
            )
        }

        MockEngineOrdersGraphQlClient(engine).use { client ->
            val repository = OrderRepositoryImpl(session = session, client = client)
            val page = repository.historyPage().getOrThrow()
            val full = repository.history().getOrThrow()

            assertTrue(page.items.isEmpty())
            assertFalse(page.hasNextPage)
            assertEquals(0, page.totalCount)
            assertTrue(full.isEmpty())
        }
    }

    @Test
    fun `when history spans multiple pages with duplicate IDs then cursor pagination deduplicates preserving order`() =
        runTest {
            val session = object : SessionReader {
                override val access = MutableStateFlow<AccessScope?>(buyerA)
            }
            val cursorsSeen = mutableListOf<String?>()
            val engine = MockEngine { request ->
                val vars = request.readGraphQlRequest()["variables"]!!.jsonObject
                val after = vars["after"]?.jsonPrimitive?.content
                cursorsSeen += after
                when (after) {
                    null -> {
                        val ord1 = sampleOrderJson("ord-1", status = "UNFULFILLED")
                        val ord2 = sampleOrderJson("ord-2", status = "PARTIALLY_FULFILLED")
                        respondJson(
                            """{"data":{"me":{"id":"buyer-1","orders":{"totalCount":3,""" +
                                """"pageInfo":{"hasNextPage":true,"endCursor":"c1"},""" +
                                """"edges":[{"cursor":"c0","node":$ord1},{"cursor":"c1","node":$ord2},""" +
                                """{"cursor":"c1b","node":$ord1}]}}}}"""
                        )
                    }
                    "c1" -> {
                        val ord2Dup = sampleOrderJson("ord-2", status = "PARTIALLY_FULFILLED")
                        val ord3 = sampleOrderJson("ord-3", status = "FUTURE_UNKNOWN")
                        respondJson(
                            """{"data":{"me":{"id":"buyer-1","orders":{"totalCount":3,""" +
                                """"pageInfo":{"hasNextPage":false,"endCursor":"c2"},""" +
                                """"edges":[{"cursor":"c2a","node":$ord2Dup},{"cursor":"c2","node":$ord3}]}}}}"""
                        )
                    }
                    else -> error("Unexpected cursor $after")
                }
            }

            MockEngineOrdersGraphQlClient(engine).use { client ->
                val repository = OrderRepositoryImpl(session = session, client = client, defaultPageSize = 2)
                val history = repository.history().getOrThrow()

                assertEquals(listOf(null, "c1"), cursorsSeen)
                assertEquals(listOf("ord-1", "ord-2", "ord-3"), history.map { it.orderId })
                assertEquals(OrderStatus.Placed, history[0].status)
                assertEquals(OrderStatus.Picking, history[1].status)
                assertEquals(OrderStatus.Unknown("FUTURE_UNKNOWN"), history[2].status)
            }
        }

    @Test
    fun `when network fails then OrderNetworkException returns and subsequent retry succeeds`() = runTest {
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA)
        }
        var failNext = true
        val engine = MockEngine {
            if (failNext) {
                throw IOException("socket timeout")
            } else {
                val ord1 = sampleOrderJson("ord-retry")
                respondJson(
                    """{"data":{"me":{"id":"buyer-1","orders":{"totalCount":1,""" +
                        """"pageInfo":{"hasNextPage":false,"endCursor":"c1"},"edges":[{"node":$ord1}]}}}}"""
                )
            }
        }

        MockEngineOrdersGraphQlClient(engine).use { client ->
            val repository = OrderRepositoryImpl(session = session, client = client)

            val first = repository.history().exceptionOrNull()
            assertTrue(first is OrderNetworkException)
            assertTrue(first is IOException)

            failNext = false
            val retried = repository.history().getOrThrow()
            assertEquals(listOf("ord-retry"), retried.map { it.orderId })
        }
    }

    @Test
    fun `when server denies access or returns foreign owner or missing order then strict errors apply`() = runTest {
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA)
        }
        val replies = ArrayDeque(
            listOf(
                { """{"data":{"me":null}}""" to HttpStatusCode.OK },
                {
                    """{"data":{"order":null},"errors":[{"message":"Denied",""" +
                        """"extensions":{"code":"PermissionDenied"}}]}""" to HttpStatusCode.OK
                },
                { """{"data":{"order":null}}""" to HttpStatusCode.OK },
                { """{"data":{"order":${sampleOrderJson("ord-1", ownerId = "other-buyer")}}}""" to HttpStatusCode.OK }
            )
        )
        val engine = MockEngine {
            val (body, status) = replies.removeFirst().invoke()
            respondJson(body, status)
        }

        MockEngineOrdersGraphQlClient(engine).use { client ->
            val repository = OrderRepositoryImpl(session = session, client = client)

            assertTrue(repository.history().exceptionOrNull() is OrderAccessDeniedException)
            assertTrue(repository.order("ord-1").exceptionOrNull() is OrderAccessDeniedException)
            assertTrue(repository.order("ord-missing").exceptionOrNull() is OrderUnavailableException)
            assertTrue(repository.order("ord-1").exceptionOrNull() is OrderAccessDeniedException)
        }
    }

    @Test
    fun `when account switches during in-flight request then stale response is discarded`() = runTest {
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA)
        }
        val gate = CompletableDeferred<Unit>()
        val engine = MockEngine {
            gate.await()
            respondJson("""{"data":{"order":${sampleOrderJson("ord-a", ownerId = "buyer-1")}}}""")
        }

        MockEngineOrdersGraphQlClient(engine).use { client ->
            val repository = OrderRepositoryImpl(session = session, client = client)

            val pending = async(start = CoroutineStart.UNDISPATCHED) { repository.orderDetails("ord-a") }
            session.access.value = buyerA.switchAccount(UserId("buyer-2"), UserRole.CUSTOMER, null)
            gate.complete(Unit)

            val cancelled = try {
                pending.await()
                false
            } catch (_: CancellationException) {
                true
            }
            assertTrue(cancelled)
        }
    }
}
