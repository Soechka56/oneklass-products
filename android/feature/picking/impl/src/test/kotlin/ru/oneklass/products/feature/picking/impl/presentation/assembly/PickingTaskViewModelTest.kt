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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderLine
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderSummary
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingTaskDetailsUseCase

@OptIn(ExperimentalCoroutinesApi::class)
class PickingTaskViewModelTest {
    private val storeA = StoreId("default-channel")
    private val employee = AccessScope(
        userId = UserId("picker-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when task loads then unsupported mutations stay blocked without local success`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val tracked = mutableListOf<AnalyticsScreen>()
        val session = MutableStateFlow<AccessScope?>(employee)
        val vm = createViewModel(session, onClear = {}, tracked = tracked)
        try {
            runCurrent()
            assertEquals(listOf(AnalyticsScreen("picking_task")), tracked)
            val task = (vm.state.value.content as PickingTaskContentState.Ready).task
            assertEquals("T3JkZXI6MTA=", task.taskId)
            assertEquals("1010", task.orderNumber)
            assertFalse(task.canClaim)
            assertFalse(task.canScan)
            assertFalse(task.finishAction.enabled)
            assertNotNull(task.finishAction.disabledReason)
            assertFalse(task.handover.canVerifyPickupCode)
            assertNotNull(task.handover.pickupBlockedReason)
            assertFalse(task.handover.canHandoverToPartner)
            assertNotNull(task.handover.partnerBlockedReason)
            assertFalse(task.lines.first().isEditingAllowed)
            assertNull(task.lines.first().batchLabel)
            assertNull(task.lines.first().batchExpiryLabel)

            vm.effects.test {
                vm.onIntent(PickingTaskIntent.ClaimTask("T3JkZXI6MTA="))
                vm.onIntent(PickingTaskIntent.SubmitBarcode("T3JkZXI6MTA=", "4600000000001"))
                vm.onIntent(PickingTaskIntent.OpenShortageSheet("line-1"))
                vm.onIntent(PickingTaskIntent.FinishTask("T3JkZXI6MTA="))
                vm.onIntent(PickingTaskIntent.SubmitPickupCode("T3JkZXI6MTA=", "123456"))
                vm.onIntent(PickingTaskIntent.RequestPartnerHandover("T3JkZXI6MTA="))
                runCurrent()
                repeat(6) { assertTrue(awaitItem() is PickingTaskEffect.ActionBlocked) }
            }

            val afterBlocked = (vm.state.value.content as PickingTaskContentState.Ready).task
            assertEquals(OrderStatus.Ready, afterBlocked.status)
            assertEquals(1, afterBlocked.lines.first().pickedQty)
            assertNull(afterBlocked.shortageSheet)
            assertTrue(afterBlocked.scanFeedback is ScanFeedbackUi.Rejected)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when account switches or logs out then task clears cache and revokes access`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val session = MutableStateFlow<AccessScope?>(employee)
        var clearedCount = 0
        val vm = createViewModel(session, onClear = { clearedCount++ }, tracked = mutableListOf())
        try {
            runCurrent()
            assertTrue(vm.state.value.content is PickingTaskContentState.Ready)

            session.value = employee.switchAccount(UserId("picker-2"), UserRole.EMPLOYEE, storeA, setOf(storeA))
            runCurrent()
            assertTrue(clearedCount > 0)

            session.value = null
            runCurrent()
            assertTrue(vm.state.value.content is PickingTaskContentState.AccessRevoked)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private fun createViewModel(
        session: MutableStateFlow<AccessScope?>,
        onClear: () -> Unit,
        tracked: MutableList<AnalyticsScreen>
    ): PickingTaskViewModel {
        val details = PickingOrderDetails(
            summary = PickingOrderSummary(
                orderId = "T3JkZXI6MTA=",
                orderNumber = "1010",
                storeId = storeA,
                channelSlug = storeA.value,
                status = OrderStatus.Ready,
                fulfillmentType = FulfillmentType.PICKUP,
                createdAtIso = "2027-01-02T09:00:00+00:00",
                isPaid = true,
                total = Money.ofMinor(800L, CurrencyCode.RUB)
            ),
            lines = listOf(
                PickingOrderLine(
                    lineId = "line-1",
                    productName = "Хлеб",
                    sku = "SKU-BREAD",
                    orderedQuantity = 2,
                    fulfilledQuantity = 1,
                    batchNumber = null,
                    expiryDateIso = null
                )
            )
        )
        val repository = object : PickingRepository {
            override suspend fun loadQueue(storeId: StoreId, afterCursor: String?): Result<PickingQueuePage> =
                error("Unused")

            override suspend fun loadOrderDetails(storeId: StoreId, orderId: String): Result<PickingOrderDetails> =
                error("Stubbed")

            override suspend fun clearLocalSession() = onClear()
        }
        val useCase = object : GetPickingTaskDetailsUseCase {
            override suspend fun invoke(
                origin: AccessScope,
                storeId: StoreId,
                orderId: String
            ): Result<PickingOrderDetails> = Result.success(details)
        }
        return PickingTaskViewModel(
            storeId = storeA,
            orderId = "T3JkZXI6MTA=",
            session = object : SessionReader {
                override val access = session
            },
            getPickingTaskDetails = useCase,
            repository = repository,
            analytics = AnalyticsTracker { tracked += it }
        )
    }
}
