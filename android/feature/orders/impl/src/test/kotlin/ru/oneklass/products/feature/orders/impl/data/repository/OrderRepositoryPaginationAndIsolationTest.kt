package ru.oneklass.products.feature.orders.impl.data.repository

import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.paging.CursorPage
import ru.oneklass.products.core.common.paging.CursorPages
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.orders.api.domain.model.OrderAccessDeniedException
import ru.oneklass.products.feature.orders.api.domain.model.OrderUnavailableException
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.impl.data.MockEngineOrdersGraphQlClient
import ru.oneklass.products.feature.orders.impl.data.readGraphQlRequest
import ru.oneklass.products.feature.orders.impl.data.respondJson
import ru.oneklass.products.feature.orders.impl.data.sampleOrderJson

class OrderRepositoryPaginationAndIsolationTest {
    private val buyerA = AccessScope(
        userId = UserId("buyer-a"),
        role = UserRole.CUSTOMER,
        activeStoreId = StoreId("store-1"),
        allowedStoreIds = setOf(StoreId("store-1")),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when CursorPages drives historyPage then incremental pagination and account switch clear cleanly`() = runTest {
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA)
        }
        val engine = MockEngine { request ->
            val vars = request.readGraphQlRequest()["variables"]!!.jsonObject
            val after = vars["after"]?.jsonPrimitive?.content
            val activeUser = session.access.value!!.userId.value
            when {
                activeUser == "buyer-a" && after == null -> {
                    val ord1 = sampleOrderJson("ord-a1", ownerId = "buyer-a")
                    respondJson(
                        """{"data":{"me":{"id":"buyer-a","orders":{"totalCount":2,""" +
                            """"pageInfo":{"hasNextPage":true,"endCursor":"cur-1"},""" +
                            """"edges":[{"node":$ord1}]}}}}"""
                    )
                }
                activeUser == "buyer-a" && after == "cur-1" -> {
                    val ord2 = sampleOrderJson("ord-a2", ownerId = "buyer-a")
                    respondJson(
                        """{"data":{"me":{"id":"buyer-a","orders":{"totalCount":2,""" +
                            """"pageInfo":{"hasNextPage":false,"endCursor":"cur-2"},""" +
                            """"edges":[{"node":$ord2}]}}}}"""
                    )
                }
                else -> respondJson(
                    """{"data":{"me":{"id":"$activeUser","orders":{"totalCount":0,""" +
                        """"pageInfo":{"hasNextPage":false,"endCursor":null},"edges":[]}}}}"""
                )
            }
        }

        MockEngineOrdersGraphQlClient(engine).use { client ->
            val repository = OrderRepositoryImpl(session = session, client = client)
            val pages = CursorPages<Unit, OrderSummary, String>(
                idOf = OrderSummary::orderId,
                load = { _, _, cursor ->
                    repository.historyPage(first = 1, afterCursor = cursor).map { page ->
                        CursorPage(page.items, page.nextCursor.takeIf { page.hasNextPage })
                    }
                }
            )

            pages.select(Unit, buyerA)
            pages.loadNext()
            assertEquals(listOf("ord-a1"), pages.state.value.items.map { it.orderId })
            assertTrue(pages.state.value.hasNext)

            pages.loadNext()
            assertEquals(listOf("ord-a1", "ord-a2"), pages.state.value.items.map { it.orderId })
            assertFalse(pages.state.value.hasNext)

            // Смена аккаунта немедленно очищает список предыдущего покупателя и грузит новый аккаунт.
            val buyerB = buyerA.switchAccount(UserId("buyer-b"), UserRole.CUSTOMER, null)
            session.access.value = buyerB
            pages.select(Unit, buyerB)
            assertTrue(pages.state.value.items.isEmpty())
            pages.loadNext()
            assertTrue(pages.state.value.items.isEmpty())
            assertFalse(pages.state.value.hasNext)
        }
    }

    @Test
    fun `when server repeats identical cursor or employee requests orders then repository fails safely`() = runTest {
        val session = object : SessionReader {
            override val access = MutableStateFlow<AccessScope?>(buyerA)
        }
        val engine = MockEngine {
            val ord1 = sampleOrderJson("ord-loop", ownerId = "buyer-a")
            respondJson(
                """{"data":{"me":{"id":"buyer-a","orders":{"totalCount":2,""" +
                    """"pageInfo":{"hasNextPage":true,"endCursor":"same-cursor"},""" +
                    """"edges":[{"node":$ord1}]}}}}"""
            )
        }

        MockEngineOrdersGraphQlClient(engine).use { client ->
            val repository = OrderRepositoryImpl(session = session, client = client)
            val loopError = repository.historyPage(first = 1, afterCursor = "same-cursor").exceptionOrNull()
            assertTrue(loopError is OrderUnavailableException)

            val staff = buyerA.switchAccount(
                UserId("staff-1"),
                UserRole.EMPLOYEE,
                StoreId("store-1"),
                setOf(StoreId("store-1"))
            )
            session.access.value = staff
            assertTrue(repository.history().exceptionOrNull() is OrderAccessDeniedException)
            assertTrue(repository.orderDetails("ord-1").exceptionOrNull() is OrderAccessDeniedException)
        }
    }
}
