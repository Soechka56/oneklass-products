package ru.oneklass.products.feature.picking.impl.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.picking.api.domain.model.PickingAccessDeniedException
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillLineRequest
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillLineStock
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillRequest
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderSummary
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository

class FulfillPickingOrderUseCaseTest {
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
    fun `when employee fulfills valid quantities within remaining then returns updated details`() = runTest {
        val expected = details("T3JkZXI6MQ==", storeA)
        val request = sampleRequest("T3JkZXI6MQ==", quantity = 2)
        val useCase = FulfillPickingOrderUseCaseImpl(
            session = reader(MutableStateFlow(employee)),
            repository = stubRepository { _, _ -> Result.success(expected) }
        )

        val result = useCase(
            origin = employee,
            storeId = storeA,
            request = request,
            expectedRemainingByLineId = mapOf("line-1" to 2)
        )

        assertTrue(result.isSuccess)
        assertEquals(expected, result.getOrThrow())
    }

    @Test
    fun `when quantity exceeds quantityToFulfill or line unknown or tracking blank then rejected before repo`() =
        runTest {
            var calls = 0
            val repo = stubRepository { _, _ ->
                calls++
                error("Repository must not be called")
            }
            val useCase = FulfillPickingOrderUseCaseImpl(reader(MutableStateFlow(employee)), repo)

            val overFulfill = useCase(
                origin = employee,
                storeId = storeA,
                request = sampleRequest("T3JkZXI6MQ==", quantity = 3),
                expectedRemainingByLineId = mapOf("line-1" to 2)
            )
            val unknownLine = useCase(
                origin = employee,
                storeId = storeA,
                request = sampleRequest("T3JkZXI6MQ==", quantity = 1),
                expectedRemainingByLineId = mapOf("line-other" to 2)
            )
            val blankTracking = useCase(
                origin = employee,
                storeId = storeA,
                request = sampleRequest("T3JkZXI6MQ==", quantity = 1, trackingNumber = "   ")
            )

            assertTrue(overFulfill.exceptionOrNull() is IllegalArgumentException)
            assertTrue(unknownLine.exceptionOrNull() is IllegalArgumentException)
            assertTrue(blankTracking.exceptionOrNull() is IllegalArgumentException)
            assertEquals(0, calls)
        }

    @Test
    fun `when customer foreign channel or stale session calls use case then denied before repo`() = runTest {
        var calls = 0
        val repo = stubRepository { _, _ ->
            calls++
            error("Repository must not be called")
        }
        val request = sampleRequest("T3JkZXI6MQ==", quantity = 1)

        val customerResult = FulfillPickingOrderUseCaseImpl(reader(MutableStateFlow(customer)), repo)(
            customer,
            storeA,
            request
        )
        val foreignResult = FulfillPickingOrderUseCaseImpl(reader(MutableStateFlow(employee)), repo)(
            employee,
            storeB,
            request
        )
        val staleResult = FulfillPickingOrderUseCaseImpl(reader(MutableStateFlow(null)), repo)(
            employee,
            storeA,
            request
        )

        assertTrue(customerResult.exceptionOrNull() is PickingAccessDeniedException)
        assertTrue(foreignResult.exceptionOrNull() is PickingAccessDeniedException)
        assertTrue(staleResult.exceptionOrNull() is PickingAccessDeniedException)
        assertEquals(0, calls)
    }

    @Test
    fun `when repository returns foreign channel or mismatched order id then fails closed`() = runTest {
        val request = sampleRequest("T3JkZXI6MQ==", quantity = 1)
        val mismatchId = FulfillPickingOrderUseCaseImpl(
            session = reader(MutableStateFlow(employee)),
            repository = stubRepository { _, _ -> Result.success(details("T3JkZXI6OTk5", storeA)) }
        )(employee, storeA, request)
        val foreignChannel = FulfillPickingOrderUseCaseImpl(
            session = reader(MutableStateFlow(employee)),
            repository = stubRepository { _, _ -> Result.success(details("T3JkZXI6MQ==", storeB)) }
        )(employee, storeA, request)

        assertTrue(mismatchId.exceptionOrNull() is PickingAccessDeniedException)
        assertTrue(foreignChannel.exceptionOrNull() is PickingAccessDeniedException)
    }

    @Test
    fun `when session changes during fulfill then throws cancellation`() = runTest {
        val session = MutableStateFlow<AccessScope?>(employee)
        val useCase = FulfillPickingOrderUseCaseImpl(
            session = reader(session),
            repository = stubRepository { _, _ ->
                session.value = null
                Result.success(details("T3JkZXI6MQ==", storeA))
            }
        )

        try {
            useCase(employee, storeA, sampleRequest("T3JkZXI6MQ==", quantity = 1))
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // Expected cancellation when session changes in flight.
        }
    }

    private fun sampleRequest(orderId: String, quantity: Int, trackingNumber: String? = null): PickingFulfillRequest =
        PickingFulfillRequest(
            orderId = orderId,
            lines = listOf(
                PickingFulfillLineRequest(
                    orderLineId = "line-1",
                    stocks = listOf(PickingFulfillLineStock(warehouseId = "wh-1", quantity = quantity))
                )
            ),
            trackingNumber = trackingNumber
        )

    private fun details(orderId: String, storeId: StoreId): PickingOrderDetails = PickingOrderDetails(
        summary = PickingOrderSummary(
            orderId = orderId,
            orderNumber = "1001",
            storeId = storeId,
            channelSlug = storeId.value,
            status = OrderStatus.Ready,
            fulfillmentType = FulfillmentType.PICKUP,
            createdAtIso = "2027-01-02T09:00:00+00:00",
            isPaid = true,
            total = Money.ofMinor(1000L, CurrencyCode.RUB)
        ),
        lines = emptyList()
    )

    private fun reader(flow: MutableStateFlow<AccessScope?>): SessionReader = object : SessionReader {
        override val access = flow
    }

    private fun stubRepository(
        onFulfill: suspend (StoreId, PickingFulfillRequest) -> Result<PickingOrderDetails>
    ): PickingRepository = object : PickingRepository {
        override suspend fun loadQueue(storeId: StoreId, afterCursor: String?): Result<PickingQueuePage> =
            error("Unexpected")

        override suspend fun loadOrderDetails(storeId: StoreId, orderId: String): Result<PickingOrderDetails> =
            error("Unexpected")

        override suspend fun fulfillOrder(storeId: StoreId, request: PickingFulfillRequest) =
            onFulfill(storeId, request)

        override suspend fun clearLocalSession() = Unit
    }
}
