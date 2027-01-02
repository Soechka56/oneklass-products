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
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderSummary
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository

class CancelPickingFulfillmentUseCaseTest {
    private val storeA = StoreId("default-channel")
    private val storeB = StoreId("other-channel")
    private val employee = AccessScope(
        userId = UserId("picker-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when employee cancels valid fulfillment with warehouse then returns updated details`() = runTest {
        val expected = details(storeA)
        val useCase = CancelPickingFulfillmentUseCaseImpl(
            session = reader(MutableStateFlow(employee)),
            repository = stubRepository { _, _, _ -> Result.success(expected) }
        )

        val result = useCase(origin = employee, storeId = storeA, fulfillmentId = "ful-1", warehouseId = "wh-1")

        assertTrue(result.isSuccess)
        assertEquals(expected, result.getOrThrow())
    }

    @Test
    fun `when ids blank or employee unauthorized then fails before repository`() = runTest {
        var calls = 0
        val repo = stubRepository { _, _, _ ->
            calls++
            error("Repository must not be called")
        }
        val useCase = CancelPickingFulfillmentUseCaseImpl(reader(MutableStateFlow(employee)), repo)

        assertTrue(useCase(employee, storeA, " ", "wh-1").exceptionOrNull() is IllegalArgumentException)
        assertTrue(useCase(employee, storeA, "ful-1", " ").exceptionOrNull() is IllegalArgumentException)
        assertTrue(useCase(employee, storeB, "ful-1", "wh-1").exceptionOrNull() is PickingAccessDeniedException)
        assertEquals(0, calls)
    }

    @Test
    fun `when repository returns foreign channel then fails closed`() = runTest {
        val useCase = CancelPickingFulfillmentUseCaseImpl(
            session = reader(MutableStateFlow(employee)),
            repository = stubRepository { _, _, _ -> Result.success(details(storeB)) }
        )

        val result = useCase(employee, storeA, "ful-1", "wh-1")

        assertTrue(result.exceptionOrNull() is PickingAccessDeniedException)
    }

    @Test
    fun `when session changes during cancel then throws cancellation`() = runTest {
        val session = MutableStateFlow<AccessScope?>(employee)
        val useCase = CancelPickingFulfillmentUseCaseImpl(
            session = reader(session),
            repository = stubRepository { _, _, _ ->
                session.value = null
                Result.success(details(storeA))
            }
        )

        try {
            useCase(employee, storeA, "ful-1", "wh-1")
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // Expected cancellation.
        }
    }

    private fun details(storeId: StoreId): PickingOrderDetails = PickingOrderDetails(
        summary = PickingOrderSummary(
            orderId = "T3JkZXI6MQ==",
            orderNumber = "1001",
            storeId = storeId,
            channelSlug = storeId.value,
            status = OrderStatus.Placed,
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
        onCancel: suspend (StoreId, String, String) -> Result<PickingOrderDetails>
    ): PickingRepository = object : PickingRepository {
        override suspend fun loadQueue(storeId: StoreId, afterCursor: String?): Result<PickingQueuePage> =
            error("Unexpected")

        override suspend fun loadOrderDetails(storeId: StoreId, orderId: String): Result<PickingOrderDetails> =
            error("Unexpected")

        override suspend fun cancelFulfillment(
            storeId: StoreId,
            fulfillmentId: String,
            warehouseId: String
        ): Result<PickingOrderDetails> = onCancel(storeId, fulfillmentId, warehouseId)

        override suspend fun clearLocalSession() = Unit
    }
}
