package ru.oneklass.products.feature.picking.impl.data.repository

import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.picking.api.domain.model.PickingAccessDeniedException
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillLineRequest
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillLineStock
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillRequest
import ru.oneklass.products.feature.picking.api.domain.model.PickingUnavailableException
import ru.oneklass.products.feature.picking.impl.data.MockEnginePickingGraphQlClient
import ru.oneklass.products.feature.picking.impl.data.api.SaleorPickingMutations
import ru.oneklass.products.feature.picking.impl.data.readGraphQlRequest
import ru.oneklass.products.feature.picking.impl.data.respondJson
import ru.oneklass.products.feature.picking.impl.data.sampleStaffOrderJson

class PickingRepositoryMutationsTest {
    private val storeA = StoreId("default-channel")
    private val storeB = StoreId("second-channel")
    private val employee = AccessScope(
        userId = UserId("picker-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration.INITIAL
    )
    private val customer = employee.copy(userId = UserId("buyer-1"), role = UserRole.CUSTOMER)

    @Test
    fun `when executing fulfill and approve then exact GraphQL contracts and orders map`() = runTest {
        val capturedOps = mutableListOf<String>()
        val capturedVars = mutableMapOf<String, JsonObject>()
        val engine = MockEngine { request ->
            val body = request.readGraphQlRequest()
            val op = (body["operationName"] as JsonPrimitive).content
            capturedOps += op
            capturedVars[op] = body["variables"]!!.jsonObject
            when (op) {
                SaleorPickingMutations.OP_ORDER_FULFILL -> {
                    val orderJson = sampleStaffOrderJson(
                        id = "T3JkZXI6MTAwMQ==",
                        status = "FULFILLED",
                        fulfillmentsJson = """{"id":"ful-1","status":"FULFILLED","trackingNumber":"TRK-1"}"""
                    )
                    respondJson("""{"data":{"orderFulfill":{"fulfillments":[],"order":$orderJson,"errors":[]}}}""")
                }
                SaleorPickingMutations.OP_FULFILLMENT_APPROVE -> {
                    val orderJson = sampleStaffOrderJson(
                        id = "T3JkZXI6MTAwMQ==",
                        status = "FULFILLED",
                        fulfillmentsJson = """{"id":"ful-1","status":"FULFILLED"}"""
                    )
                    respondJson(
                        """{"data":{"orderFulfillmentApprove":{"fulfillment":{"id":"ful-1","status":"FULFILLED"},""" +
                            """"order":$orderJson,"errors":[]}}}"""
                    )
                }
                else -> error("Unexpected operation $op")
            }
        }
        val client = MockEnginePickingGraphQlClient(engine)
        val repo = PickingRepositoryImpl(sessionReader(MutableStateFlow(employee)), client)

        val fulfillRequest = PickingFulfillRequest(
            orderId = "T3JkZXI6MTAwMQ==",
            lines = listOf(
                PickingFulfillLineRequest(
                    orderLineId = "line-1",
                    stocks = listOf(PickingFulfillLineStock(warehouseId = "wh-1", quantity = 1))
                )
            ),
            notifyCustomer = true,
            allowStockToBeExceeded = false,
            trackingNumber = "TRK-1"
        )
        val fulfillResult = repo.fulfillOrder(storeA, fulfillRequest)
        val approveResult = repo.approveFulfillment(storeA, "ful-1", notifyCustomer = true)

        assertEquals(
            listOf(SaleorPickingMutations.OP_ORDER_FULFILL, SaleorPickingMutations.OP_FULFILLMENT_APPROVE),
            capturedOps
        )
        val fulfillVars = capturedVars.getValue(SaleorPickingMutations.OP_ORDER_FULFILL)
        assertEquals("T3JkZXI6MTAwMQ==", (fulfillVars["order"] as JsonPrimitive).content)
        val fulfillInput = fulfillVars["input"]!!.jsonObject
        assertTrue((fulfillInput["notifyCustomer"] as JsonPrimitive).boolean)
        assertEquals("TRK-1", (fulfillInput["trackingNumber"] as JsonPrimitive).content)
        val sentLine = (fulfillInput["lines"] as JsonArray).first().jsonObject
        assertEquals("line-1", (sentLine["orderLineId"] as JsonPrimitive).content)
        val sentStock = sentLine["stocks"]!!.jsonArray.first().jsonObject
        assertEquals(1, (sentStock["quantity"] as JsonPrimitive).int)
        assertEquals("wh-1", (sentStock["warehouse"] as JsonPrimitive).content)
        assertEquals(OrderStatus.Issued, fulfillResult.getOrThrow().status)
        assertTrue(approveResult.isSuccess)
        client.close()
    }

    @Test
    fun `when executing cancel and tracking update then exact GraphQL contracts and orders map`() = runTest {
        val capturedOps = mutableListOf<String>()
        val capturedVars = mutableMapOf<String, JsonObject>()
        val engine = MockEngine { request ->
            val body = request.readGraphQlRequest()
            val op = (body["operationName"] as JsonPrimitive).content
            capturedOps += op
            capturedVars[op] = body["variables"]!!.jsonObject
            when (op) {
                SaleorPickingMutations.OP_FULFILLMENT_CANCEL -> {
                    val orderJson = sampleStaffOrderJson(
                        id = "T3JkZXI6MTAwMQ==",
                        status = "UNFULFILLED",
                        fulfillmentsJson = """{"id":"ful-1","status":"CANCELED"}"""
                    )
                    respondJson(
                        """{"data":{"orderFulfillmentCancel":{"fulfillment":{"id":"ful-1","status":"CANCELED"},""" +
                            """"order":$orderJson,"errors":[]}}}"""
                    )
                }
                SaleorPickingMutations.OP_FULFILLMENT_UPDATE_TRACKING -> {
                    val orderJson = sampleStaffOrderJson(
                        id = "T3JkZXI6MTAwMQ==",
                        status = "FULFILLED",
                        isPickup = false,
                        fulfillmentsJson = """{"id":"ful-1","status":"FULFILLED","trackingNumber":"TRK-2027"}"""
                    )
                    val fulJson = """{"id":"ful-1","status":"FULFILLED","trackingNumber":"TRK-2027"}"""
                    val payload = """{"fulfillment":$fulJson,"order":$orderJson,"errors":[]}"""
                    respondJson("""{"data":{"orderFulfillmentUpdateTracking":$payload}}""")
                }
                else -> error("Unexpected operation $op")
            }
        }
        val client = MockEnginePickingGraphQlClient(engine)
        val repo = PickingRepositoryImpl(sessionReader(MutableStateFlow(employee)), client)

        val cancelResult = repo.cancelFulfillment(storeA, "ful-1", "wh-1")
        val trackingResult = repo.updateFulfillmentTracking(storeA, "ful-1", " TRK-2027 ", notifyCustomer = true)

        assertEquals(
            listOf(
                SaleorPickingMutations.OP_FULFILLMENT_CANCEL,
                SaleorPickingMutations.OP_FULFILLMENT_UPDATE_TRACKING
            ),
            capturedOps
        )
        val cancelVars = capturedVars.getValue(SaleorPickingMutations.OP_FULFILLMENT_CANCEL)
        assertEquals("ful-1", (cancelVars["id"] as JsonPrimitive).content)
        assertEquals("wh-1", (cancelVars["input"]!!.jsonObject["warehouseId"] as JsonPrimitive).content)
        val trackVars = capturedVars.getValue(SaleorPickingMutations.OP_FULFILLMENT_UPDATE_TRACKING)
        assertEquals("TRK-2027", (trackVars["input"]!!.jsonObject["trackingNumber"] as JsonPrimitive).content)
        assertEquals(OrderStatus.Placed, cancelResult.getOrThrow().status)
        assertEquals(listOf("TRK-2027"), trackingResult.getOrThrow().trackingNumbers)
        client.close()
    }

    @Test
    fun `when mutation returns Saleor business errors or permission errors then maps properly`() = runTest {
        var step = 0
        val engine = MockEngine {
            step++
            if (step == 1) {
                respondJson(
                    """{"data":{"orderFulfill":{"fulfillments":null,"order":null,""" +
                        """"errors":[{"field":"lines","code":"INSUFFICIENT_STOCK","message":"Not enough stock"}]}}}"""
                )
            } else {
                respondJson(
                    """{"data":{"orderFulfillmentApprove":{"fulfillment":null,"order":null,""" +
                        """"errors":[{"field":null,"code":"PERMISSION_DENIED","message":"Missing MANAGE_ORDERS"}]}}}"""
                )
            }
        }
        val client = MockEnginePickingGraphQlClient(engine)
        val repo = PickingRepositoryImpl(sessionReader(MutableStateFlow(employee)), client)
        val req = PickingFulfillRequest(
            orderId = "T3JkZXI6MTAwMQ==",
            lines = listOf(
                PickingFulfillLineRequest("line-1", listOf(PickingFulfillLineStock("wh-1", 1)))
            )
        )

        val stockErr = repo.fulfillOrder(storeA, req).exceptionOrNull()
        val permErr = repo.approveFulfillment(storeA, "ful-1").exceptionOrNull()

        assertTrue(stockErr is PickingUnavailableException)
        assertEquals("INSUFFICIENT_STOCK", (stockErr as PickingUnavailableException).errorCode)
        assertTrue(permErr is PickingAccessDeniedException)
        assertEquals("PERMISSION_DENIED", (permErr as PickingAccessDeniedException).errorCode)
        client.close()
    }

    @Test
    fun `when mutation returns foreign channel order then fails closed`() = runTest {
        val engine = MockEngine {
            val foreignOrder = sampleStaffOrderJson(id = "T3JkZXI6MTAwMQ==", channelSlug = storeB.value)
            respondJson(
                """{"data":{"orderFulfillmentUpdateTracking":{"fulfillment":{"id":"ful-1","status":"FULFILLED"},""" +
                    """"order":$foreignOrder,"errors":[]}}}"""
            )
        }
        val client = MockEnginePickingGraphQlClient(engine)
        val repo = PickingRepositoryImpl(sessionReader(MutableStateFlow(employee)), client)

        val result = repo.updateFulfillmentTracking(storeA, "ful-1", "TRK-1")

        assertTrue(result.exceptionOrNull() is PickingAccessDeniedException)
        client.close()
    }

    @Test
    fun `when customer or foreign channel or blank ids invoke mutations then blocked before network`() = runTest {
        var calls = 0
        val engine = MockEngine {
            calls++
            respondJson("""{"data":{}}""")
        }
        val client = MockEnginePickingGraphQlClient(engine)
        val customerRepo = PickingRepositoryImpl(sessionReader(MutableStateFlow(customer)), client)
        val employeeRepo = PickingRepositoryImpl(sessionReader(MutableStateFlow(employee)), client)

        assertTrue(customerRepo.approveFulfillment(storeA, "ful-1").exceptionOrNull() is PickingAccessDeniedException)
        assertTrue(
            employeeRepo.cancelFulfillment(storeB, "ful-1", "wh-1").exceptionOrNull() is PickingAccessDeniedException
        )
        assertTrue(employeeRepo.approveFulfillment(storeA, " ").exceptionOrNull() is IllegalArgumentException)
        assertTrue(employeeRepo.cancelFulfillment(storeA, "ful-1", " ").exceptionOrNull() is IllegalArgumentException)
        assertTrue(
            employeeRepo.updateFulfillmentTracking(storeA, "ful-1", "  ").exceptionOrNull() is IllegalArgumentException
        )
        assertEquals(0, calls)
        client.close()
    }

    @Test
    fun `when session changes during in flight mutation then cancels fail-closed`() = runTest {
        val session = MutableStateFlow<AccessScope?>(employee)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val engine = MockEngine {
            started.complete(Unit)
            release.await()
            val orderJson = sampleStaffOrderJson(channelSlug = storeA.value)
            respondJson(
                """{"data":{"orderFulfillmentApprove":{"fulfillment":{"id":"ful-1","status":"FULFILLED"},""" +
                    """"order":$orderJson,"errors":[]}}}"""
            )
        }
        val client = MockEnginePickingGraphQlClient(engine)
        val repo = PickingRepositoryImpl(sessionReader(session), client)

        val deferred = async { repo.approveFulfillment(storeA, "ful-1") }
        started.await()
        session.value = employee.switchAccount(UserId("picker-2"), UserRole.EMPLOYEE, storeA, setOf(storeA))
        release.complete(Unit)

        try {
            deferred.await()
            fail("Expected CancellationException when session changed during mutation")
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
