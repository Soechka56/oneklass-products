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

class GetPickingTaskDetailsUseCaseTest {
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
    fun `when employee loads valid order details then returns details`() = runTest {
        val expected = details("T3JkZXI6MQ==", storeA)
        val useCase = GetPickingTaskDetailsUseCaseImpl(
            session = reader(MutableStateFlow(employee)),
            repository = stubRepository { _, _ -> Result.success(expected) }
        )

        val result = useCase(origin = employee, storeId = storeA, orderId = "T3JkZXI6MQ==")

        assertTrue(result.isSuccess)
        assertEquals(expected, result.getOrThrow())
    }

    @Test
    fun `when orderId is blank or user is not allowed then fails before repository`() = runTest {
        var calls = 0
        val repo = stubRepository { _, _ ->
            calls++
            error("Repository must not be called")
        }
        val useCase = GetPickingTaskDetailsUseCaseImpl(reader(MutableStateFlow(employee)), repo)

        assertTrue(useCase(employee, storeA, "  ").exceptionOrNull() is IllegalArgumentException)
        assertTrue(useCase(employee, storeB, "T3JkZXI6MQ==").exceptionOrNull() is PickingAccessDeniedException)
        assertEquals(0, calls)
    }

    @Test
    fun `when repository returns mismatched order id or foreign channel then fails closed`() = runTest {
        val useCase = GetPickingTaskDetailsUseCaseImpl(
            session = reader(MutableStateFlow(employee)),
            repository = stubRepository { _, _ -> Result.success(details("T3JkZXI6OTk5", storeA)) }
        )

        val result = useCase(origin = employee, storeId = storeA, orderId = "T3JkZXI6MQ==")

        assertTrue(result.exceptionOrNull() is PickingAccessDeniedException)
    }

    @Test
    fun `when session invalidates during load then throws cancellation`() = runTest {
        val session = MutableStateFlow<AccessScope?>(employee)
        val useCase = GetPickingTaskDetailsUseCaseImpl(
            session = reader(session),
            repository = stubRepository { _, _ ->
                session.value = null
                Result.success(details("T3JkZXI6MQ==", storeA))
            }
        )

        try {
            useCase(origin = employee, storeId = storeA, orderId = "T3JkZXI6MQ==")
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // Expected cancellation.
        }
    }

    private fun details(orderId: String, storeId: StoreId): PickingOrderDetails = PickingOrderDetails(
        summary = PickingOrderSummary(
            orderId = orderId,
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
        onLoadDetails: suspend (StoreId, String) -> Result<PickingOrderDetails>
    ): PickingRepository = object : PickingRepository {
        override suspend fun loadQueue(storeId: StoreId, afterCursor: String?): Result<PickingQueuePage> =
            error("Unexpected loadQueue")

        override suspend fun loadOrderDetails(storeId: StoreId, orderId: String): Result<PickingOrderDetails> =
            onLoadDetails(storeId, orderId)

        override suspend fun clearLocalSession() = Unit
    }
}
