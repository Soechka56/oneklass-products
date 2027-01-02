package ru.oneklass.products.feature.stock.impl.data.repository

import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.stock.api.domain.model.StockAccessDeniedException
import ru.oneklass.products.feature.stock.api.domain.model.StockAmount
import ru.oneklass.products.feature.stock.impl.data.MockEngineStockGraphQlClient
import ru.oneklass.products.feature.stock.impl.data.readGraphQlRequest
import ru.oneklass.products.feature.stock.impl.data.respondJson
import ru.oneklass.products.feature.stock.impl.data.sampleStockNodeJson

class StockRepositoryImplTest {
    private val storeA = StoreId("default-channel")
    private val storeB = StoreId("other-channel")
    private val employee = AccessScope(
        userId = UserId("picker-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration.INITIAL
    )
    private val customer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when employee loads inventory with search and loads position then returns mapped stock`() = runTest {
        val capturedSearches = mutableListOf<String?>()
        val engine = MockEngine { request ->
            val vars = request.readGraphQlRequest()["variables"]!!.jsonObject
            capturedSearches += (vars["filter"]?.jsonObject?.get("search") as? JsonPrimitive)?.content
            val node = sampleStockNodeJson(
                variantId = "var-milk",
                quantity = 10,
                quantityAllocated = 2,
                quantityReserved = 1
            )
            respondJson(
                """{"data":{"stocks":{"totalCount":1,"pageInfo":{"hasNextPage":false,"endCursor":"c1"},""" +
                    """"edges":[{"node":$node}]}}}"""
            )
        }
        val client = MockEngineStockGraphQlClient(engine)
        val repo = StockRepositoryImpl(sessionReader(MutableStateFlow(employee)), client)

        val pageResult = repo.loadInventory(storeA, query = "Молоко")
        val posResult = repo.loadPosition(storeA, "var-milk")

        assertTrue(pageResult.isSuccess)
        assertEquals(listOf("Молоко", null), capturedSearches)
        assertFalse(pageResult.getOrThrow().isServerWarehouseIsolationEnforced)
        assertEquals(StockAmount.Exact(7), pageResult.getOrThrow().items.first().available)

        assertTrue(posResult.isSuccess)
        assertEquals("var-milk", posResult.getOrThrow().variantId)
        client.close()
    }

    @Test
    fun `when customer guest or unauthorized store requests stock then denied without network call`() = runTest {
        var requestsSent = 0
        val engine = MockEngine {
            requestsSent++
            respondJson("""{"data":{"stocks":null}}""")
        }
        val client = MockEngineStockGraphQlClient(engine)

        val customerRepo = StockRepositoryImpl(sessionReader(MutableStateFlow(customer)), client)
        val guestRepo = StockRepositoryImpl(sessionReader(MutableStateFlow(null)), client)
        val employeeRepo = StockRepositoryImpl(sessionReader(MutableStateFlow(employee)), client)

        assertTrue(customerRepo.loadInventory(storeA).exceptionOrNull() is StockAccessDeniedException)
        assertTrue(guestRepo.loadPosition(storeA, "var-1").exceptionOrNull() is StockAccessDeniedException)
        assertTrue(employeeRepo.loadInventory(storeB).exceptionOrNull() is StockAccessDeniedException)
        assertTrue(employeeRepo.loadPosition(storeB, "var-1").exceptionOrNull() is StockAccessDeniedException)
        assertEquals(0, requestsSent)
        client.close()
    }

    @Test
    fun `when server returns PermissionDenied then repository returns StockAccessDeniedException`() = runTest {
        val engine = MockEngine {
            respondJson(
                """{"data":{"stocks":null},"errors":[{"message":"Denied",""" +
                    """"extensions":{"exception":{"code":"PermissionDenied"}}}]}"""
            )
        }
        val client = MockEngineStockGraphQlClient(engine)
        val repo = StockRepositoryImpl(sessionReader(MutableStateFlow(employee)), client)

        val error = repo.loadInventory(storeA).exceptionOrNull()

        assertTrue(error is StockAccessDeniedException)
        assertEquals("PERMISSIONDENIED", (error as StockAccessDeniedException).errorCode)
        client.close()
    }

    @Test
    fun `when session changes during in flight stock load then throws cancellation`() = runTest {
        val session = MutableStateFlow<AccessScope?>(employee)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val engine = MockEngine {
            started.complete(Unit)
            release.await()
            val node = sampleStockNodeJson()
            respondJson(
                """{"data":{"stocks":{"totalCount":1,"pageInfo":{"hasNextPage":false,"endCursor":"c1"},""" +
                    """"edges":[{"node":$node}]}}}"""
            )
        }
        val client = MockEngineStockGraphQlClient(engine)
        val repo = StockRepositoryImpl(sessionReader(session), client)

        val deferred = async { repo.loadInventory(storeA) }
        started.await()
        session.value = null
        release.complete(Unit)

        try {
            deferred.await()
            fail("Expected CancellationException on logout during in-flight request")
        } catch (_: CancellationException) {
            // Expected cancellation.
        } finally {
            client.close()
        }
    }

    private fun sessionReader(flow: MutableStateFlow<AccessScope?>): SessionReader = object : SessionReader {
        override val access = flow
    }
}
