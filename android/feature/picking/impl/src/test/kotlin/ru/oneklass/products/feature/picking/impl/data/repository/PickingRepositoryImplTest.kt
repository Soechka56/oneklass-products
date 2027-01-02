package ru.oneklass.products.feature.picking.impl.data.repository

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
import ru.oneklass.products.feature.picking.api.domain.model.PickingAccessDeniedException
import ru.oneklass.products.feature.picking.api.domain.model.PickingIsolationScope
import ru.oneklass.products.feature.picking.impl.data.MockEnginePickingGraphQlClient
import ru.oneklass.products.feature.picking.impl.data.readGraphQlRequest
import ru.oneklass.products.feature.picking.impl.data.respondJson
import ru.oneklass.products.feature.picking.impl.data.sampleStaffOrderJson

class PickingRepositoryImplTest {
    private val storeA = StoreId("default-channel")
    private val storeB = StoreId("second-channel")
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
    fun `when employee loads allowed channel queue and details then returns channel scoped results`() = runTest {
        val session = MutableStateFlow<AccessScope?>(employee)
        var capturedChannel: String? = null
        val engine = MockEngine { request ->
            val body = request.readGraphQlRequest()
            val op = (body["operationName"] as JsonPrimitive).content
            val orderJson = sampleStaffOrderJson(id = "T3JkZXI6MTAwMQ==", number = "1001", channelSlug = storeA.value)
            when (op) {
                "GetStaffPickingQueue" -> {
                    capturedChannel = (body["variables"]!!.jsonObject["channel"] as JsonPrimitive).content
                    respondJson(
                        """{"data":{"orders":{"totalCount":1,"pageInfo":{"hasNextPage":false,"endCursor":"c1"},""" +
                            """"edges":[{"node":$orderJson}]}}}"""
                    )
                }
                "GetStaffPickingOrderDetails" -> respondJson("""{"data":{"order":$orderJson}}""")
                else -> error("Unexpected operation: $op")
            }
        }
        val client = MockEnginePickingGraphQlClient(engine)
        val repo = PickingRepositoryImpl(sessionReader(session), client)

        val queueResult = repo.loadQueue(storeA)
        val detailsResult = repo.loadOrderDetails(storeA, "T3JkZXI6MTAwMQ==")

        assertTrue(queueResult.isSuccess)
        val page = queueResult.getOrThrow()
        assertEquals(storeA.value, capturedChannel)
        assertEquals(PickingIsolationScope.CHANNEL_ONLY, page.serverIsolationScope)
        assertFalse(page.isServerWarehouseIsolationEnforced)
        assertEquals(listOf("T3JkZXI6MTAwMQ=="), page.items.map { it.orderId })

        assertTrue(detailsResult.isSuccess)
        assertEquals("1001", detailsResult.getOrThrow().orderNumber)
        client.close()
    }

    @Test
    fun `when customer or foreign channel requests picking then denied before network call`() = runTest {
        var requestsSent = 0
        val engine = MockEngine {
            requestsSent++
            respondJson("""{"data":{"orders":null}}""")
        }
        val client = MockEnginePickingGraphQlClient(engine)

        val customerRepo = PickingRepositoryImpl(sessionReader(MutableStateFlow(customer)), client)
        val guestRepo = PickingRepositoryImpl(sessionReader(MutableStateFlow(null)), client)
        val employeeRepo = PickingRepositoryImpl(sessionReader(MutableStateFlow(employee)), client)

        assertTrue(customerRepo.loadQueue(storeA).exceptionOrNull() is PickingAccessDeniedException)
        assertTrue(guestRepo.loadOrderDetails(storeA, "T3JkZXI6MQ==").exceptionOrNull() is PickingAccessDeniedException)
        assertTrue(employeeRepo.loadQueue(storeB).exceptionOrNull() is PickingAccessDeniedException)
        assertTrue(
            employeeRepo.loadOrderDetails(storeB, "T3JkZXI6MQ==").exceptionOrNull() is PickingAccessDeniedException
        )
        assertEquals(0, requestsSent)
        client.close()
    }

    @Test
    fun `when server returns order from another channel then loadOrderDetails fails closed`() = runTest {
        val engine = MockEngine {
            val foreign = sampleStaffOrderJson(id = "T3JkZXI6MQ==", channelSlug = storeB.value)
            respondJson("""{"data":{"order":$foreign}}""")
        }
        val client = MockEnginePickingGraphQlClient(engine)
        val repo = PickingRepositoryImpl(sessionReader(MutableStateFlow(employee)), client)

        val result = repo.loadOrderDetails(storeA, "T3JkZXI6MQ==")

        assertTrue(result.exceptionOrNull() is PickingAccessDeniedException)
        client.close()
    }

    @Test
    fun `when server returns PermissionDenied then repository returns PickingAccessDeniedException`() = runTest {
        val engine = MockEngine {
            respondJson(
                """{"data":{"orders":null},"errors":[{"message":"You need MANAGE_ORDERS",""" +
                    """"extensions":{"exception":{"code":"PermissionDenied"}}}]}"""
            )
        }
        val client = MockEnginePickingGraphQlClient(engine)
        val repo = PickingRepositoryImpl(sessionReader(MutableStateFlow(employee)), client)

        val result = repo.loadQueue(storeA)

        val error = result.exceptionOrNull()
        assertTrue(error is PickingAccessDeniedException)
        assertEquals("PERMISSIONDENIED", (error as PickingAccessDeniedException).errorCode)
        client.close()
    }

    @Test
    fun `when account changes during in flight request then response is discarded with cancellation`() = runTest {
        val session = MutableStateFlow<AccessScope?>(employee)
        val requestStarted = CompletableDeferred<Unit>()
        val releaseResponse = CompletableDeferred<Unit>()
        val engine = MockEngine {
            requestStarted.complete(Unit)
            releaseResponse.await()
            val orderJson = sampleStaffOrderJson(channelSlug = storeA.value)
            respondJson("""{"data":{"order":$orderJson}}""")
        }
        val client = MockEnginePickingGraphQlClient(engine)
        val repo = PickingRepositoryImpl(sessionReader(session), client)

        val deferred = async { repo.loadOrderDetails(storeA, "T3JkZXI6MTAwMQ==") }
        requestStarted.await()
        session.value = employee.switchAccount(UserId("picker-2"), UserRole.EMPLOYEE, storeA, setOf(storeA))
        releaseResponse.complete(Unit)

        try {
            deferred.await()
            fail("Expected CancellationException when account changed in flight")
        } catch (_: CancellationException) {
            // Expected fail-closed cancellation.
        } finally {
            client.close()
        }
    }

    private fun sessionReader(flow: MutableStateFlow<AccessScope?>): SessionReader = object : SessionReader {
        override val access = flow
    }
}
