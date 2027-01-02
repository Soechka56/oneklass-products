package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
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
import ru.oneklass.products.feature.picking.api.domain.model.PickingIsolationScope
import ru.oneklass.products.feature.picking.api.domain.model.PickingNetworkException
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderSummary
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingQueueUseCase

@OptIn(ExperimentalCoroutinesApi::class)
class PickingQueueViewModelTest {
    private val storeA = StoreId("default-channel")
    private val employee = AccessScope(
        userId = UserId("picker-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when queue loads filters blocks fake claim and logs out then state stays honest and clears`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val tracked = mutableListOf<AnalyticsScreen>()
        val session = MutableStateFlow<AccessScope?>(employee)
        var clearedCount = 0
        var failNext = false
        val repository = object : PickingRepository {
            override suspend fun loadQueue(storeId: StoreId, afterCursor: String?): Result<PickingQueuePage> =
                error("Use case stubbed")

            override suspend fun loadOrderDetails(storeId: StoreId, orderId: String): Result<PickingOrderDetails> =
                error("Unused")

            override suspend fun clearLocalSession() {
                clearedCount++
            }
        }
        val useCase = object : GetPickingQueueUseCase {
            override suspend fun invoke(
                origin: AccessScope,
                storeId: StoreId,
                afterCursor: String?
            ): Result<PickingQueuePage> = when {
                failNext -> Result.failure(PickingNetworkException("offline"))
                afterCursor == null -> Result.success(
                    PickingQueuePage(
                        storeId = storeA,
                        items = listOf(summary("ord-1", "1001", OrderStatus.Placed)),
                        nextCursor = "c1",
                        hasNextPage = true
                    )
                )
                else -> Result.success(
                    PickingQueuePage(
                        storeId = storeA,
                        items = listOf(summary("ord-2", "1002", OrderStatus.Ready)),
                        nextCursor = null,
                        hasNextPage = false
                    )
                )
            }
        }
        val vm = PickingQueueViewModel(
            requestedStoreId = storeA,
            session = object : SessionReader {
                override val access = session
            },
            getPickingQueue = useCase,
            repository = repository,
            analytics = AnalyticsTracker { tracked += it }
        )
        try {
            runCurrent()
            assertEquals(listOf(AnalyticsScreen("picking_queue")), tracked)
            assertEquals(PickingIsolationScope.CHANNEL_ONLY, vm.serverIsolationScope)
            assertFalse(vm.isServerWarehouseIsolationEnforced)
            val ready1 = vm.state.value.content as PickingQueueContentState.Ready
            assertEquals(listOf("ord-1"), ready1.items.map { it.taskId })
            assertTrue(vm.canLoadMore)

            vm.loadNextPage()
            runCurrent()
            val ready2 = vm.state.value.content as PickingQueueContentState.Ready
            assertEquals(listOf("ord-1", "ord-2"), ready2.items.map { it.taskId })
            assertFalse(vm.canLoadMore)

            vm.onIntent(PickingQueueIntent.SelectFilter(PickingQueueFilter.READY))
            assertEquals(PickingQueueFilter.READY, vm.state.value.selectedFilter)

            vm.effects.test {
                vm.onIntent(PickingQueueIntent.ClaimTask("ord-1"))
                runCurrent()
                val blocked = awaitItem() as PickingQueueEffect.ActionBlocked
                assertTrue(blocked.message.isNotBlank())
                // Claim state must not switch to CLAIMED_BY_CURRENT_EMPLOYEE locally.
                val afterClaim = vm.state.value.content as PickingQueueContentState.Ready
                assertEquals(PickingClaimState.AVAILABLE, afterClaim.items.first().claimState)

                vm.onIntent(PickingQueueIntent.OpenTask("ord-1"))
                runCurrent()
                assertEquals(PickingQueueEffect.OpenTask(storeA, "ord-1"), awaitItem())
            }

            failNext = true
            vm.onIntent(PickingQueueIntent.Refresh)
            runCurrent()
            assertTrue(vm.state.value.content is PickingQueueContentState.Ready)

            session.value = null
            runCurrent()
            assertTrue(vm.state.value.content is PickingQueueContentState.AccessRevoked)
            assertTrue(clearedCount > 0)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private fun summary(id: String, number: String, status: OrderStatus): PickingOrderSummary = PickingOrderSummary(
        orderId = id,
        orderNumber = number,
        storeId = storeA,
        channelSlug = storeA.value,
        status = status,
        fulfillmentType = FulfillmentType.PICKUP,
        createdAtIso = "2027-01-02T09:00:00+00:00",
        isPaid = true,
        total = Money.ofMinor(500L, CurrencyCode.RUB)
    )
}
