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

class GetPickingQueueUseCaseTest {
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
    fun `when employee requests allowed channel then returns queue page`() = runTest {
        val session = MutableStateFlow<AccessScope?>(employee)
        val expectedPage = PickingQueuePage(
            storeId = storeA,
            items = listOf(summary("ord-1", storeA)),
            nextCursor = "c1",
            hasNextPage = true
        )
        val useCase = GetPickingQueueUseCaseImpl(
            session = reader(session),
            repository = stubRepository(onLoadQueue = { _, _ -> Result.success(expectedPage) })
        )

        val result = useCase(origin = employee, storeId = storeA, afterCursor = null)

        assertTrue(result.isSuccess)
        assertEquals(expectedPage, result.getOrThrow())
    }

    @Test
    fun `when customer or foreign channel calls use case then denied without hitting repository`() = runTest {
        var repoCalls = 0
        val customer = AccessScope(
            userId = UserId("buyer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = storeA,
            allowedStoreIds = setOf(storeA),
            generation = SessionGeneration.INITIAL
        )
        val repo = stubRepository(
            onLoadQueue = { _, _ ->
                repoCalls++
                error("Repository must not be called")
            }
        )

        val customerResult = GetPickingQueueUseCaseImpl(reader(MutableStateFlow(customer)), repo)(customer, storeA)
        val foreignResult = GetPickingQueueUseCaseImpl(reader(MutableStateFlow(employee)), repo)(employee, storeB)

        assertTrue(customerResult.exceptionOrNull() is PickingAccessDeniedException)
        assertTrue(foreignResult.exceptionOrNull() is PickingAccessDeniedException)
        assertEquals(0, repoCalls)
    }

    @Test
    fun `when repository leaks foreign channel item then use case rejects response`() = runTest {
        val session = MutableStateFlow<AccessScope?>(employee)
        val leakedPage = PickingQueuePage(
            storeId = storeA,
            items = listOf(summary("ord-foreign", storeB)),
            nextCursor = null,
            hasNextPage = false
        )
        val useCase = GetPickingQueueUseCaseImpl(
            session = reader(session),
            repository = stubRepository(onLoadQueue = { _, _ -> Result.success(leakedPage) })
        )

        val result = useCase(origin = employee, storeId = storeA)

        assertTrue(result.exceptionOrNull() is PickingAccessDeniedException)
    }

    @Test
    fun `when session changes during repository call then use case throws cancellation`() = runTest {
        val session = MutableStateFlow<AccessScope?>(employee)
        val useCase = GetPickingQueueUseCaseImpl(
            session = reader(session),
            repository = stubRepository(
                onLoadQueue = { _, _ ->
                    session.value = null
                    Result.success(PickingQueuePage(storeA, emptyList(), nextCursor = null, hasNextPage = false))
                }
            )
        )

        try {
            useCase(origin = employee, storeId = storeA)
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // Expected cancellation when session changes.
        }
    }

    private fun summary(orderId: String, storeId: StoreId): PickingOrderSummary = PickingOrderSummary(
        orderId = orderId,
        orderNumber = "1001",
        storeId = storeId,
        channelSlug = storeId.value,
        status = OrderStatus.Placed,
        fulfillmentType = FulfillmentType.PICKUP,
        createdAtIso = "2027-01-02T09:00:00+00:00",
        isPaid = true,
        total = Money.ofMinor(1000L, CurrencyCode.RUB)
    )

    private fun reader(flow: MutableStateFlow<AccessScope?>): SessionReader = object : SessionReader {
        override val access = flow
    }

    private fun stubRepository(onLoadQueue: suspend (StoreId, String?) -> Result<PickingQueuePage>): PickingRepository =
        object : PickingRepository {
            override suspend fun loadQueue(storeId: StoreId, afterCursor: String?): Result<PickingQueuePage> =
                onLoadQueue(storeId, afterCursor)

            override suspend fun loadOrderDetails(storeId: StoreId, orderId: String): Result<PickingOrderDetails> =
                error("Unexpected loadOrderDetails")

            override suspend fun clearLocalSession() = Unit
        }
}
