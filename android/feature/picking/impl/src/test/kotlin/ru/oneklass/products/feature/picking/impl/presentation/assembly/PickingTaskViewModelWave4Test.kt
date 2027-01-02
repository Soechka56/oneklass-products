package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import kotlinx.coroutines.CompletableDeferred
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
import ru.oneklass.products.feature.picking.api.domain.model.PickingAccessDeniedException
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillRequest
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillmentRecord
import ru.oneklass.products.feature.picking.api.domain.model.PickingLineAllocation
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderLine
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderSummary
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage
import ru.oneklass.products.feature.picking.api.domain.model.PickingUnavailableException
import ru.oneklass.products.feature.picking.api.domain.model.PickingWarehouseRef
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.api.domain.usecase.ApprovePickingFulfillmentUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.CancelPickingFulfillmentUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.FulfillPickingOrderUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingTaskDetailsUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.UpdatePickingTrackingUseCase

@OptIn(ExperimentalCoroutinesApi::class)
class PickingTaskViewModelWave4Test {
    private val storeA = StoreId("default-channel")
    private val warehouse = PickingWarehouseRef(warehouseId = "wh-1", name = "Склад Центр", slug = "wh-center")
    private val employee = AccessScope(
        userId = UserId("picker-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when executing fulfill and approve then Saleor actions update fulfillment state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val initial = sampleDetails(status = OrderStatus.Placed, fulfilledQty = 0)
        val afterFulfill = sampleDetails(
            status = OrderStatus.NeedsReview,
            fulfilledQty = 2,
            fulfillments = listOf(
                PickingFulfillmentRecord("ful-1", "WAITING_FOR_APPROVAL", warehouse = warehouse)
            )
        )
        val afterApprove = sampleDetails(
            status = OrderStatus.Ready,
            fulfilledQty = 2,
            fulfillments = listOf(
                PickingFulfillmentRecord("ful-1", "FULFILLED", warehouse = warehouse)
            )
        )
        var capturedFulfillReq: PickingFulfillRequest? = null
        val vm = createViewModel(
            loadDetails = { Result.success(initial) },
            onFulfill = { _, _, req, _ ->
                capturedFulfillReq = req
                Result.success(afterFulfill)
            },
            onApprove = { _, _, id, _ ->
                assertEquals("ful-1", id)
                Result.success(afterApprove)
            }
        )
        try {
            runCurrent()
            val readyInitial = (vm.state.value.content as PickingTaskContentState.Ready).task
            assertTrue(readyInitial.serverFulfillment.canFulfillOrder)

            vm.onIntent(PickingTaskIntent.FulfillOrder("T3JkZXI6MTA="))
            runCurrent()
            assertEquals(2, capturedFulfillReq!!.lines.first().stocks.first().quantity)
            val readyAfterFulfill = (vm.state.value.content as PickingTaskContentState.Ready).task
            assertTrue(readyAfterFulfill.serverFulfillment.fulfillments.first().canApprove)
            assertFalse(readyAfterFulfill.serverFulfillment.canFulfillOrder)
            assertNotNull(readyAfterFulfill.serverFulfillment.actionSuccessMessage)

            vm.onIntent(PickingTaskIntent.ApproveFulfillment("ful-1"))
            runCurrent()
            val readyAfterApprove = (vm.state.value.content as PickingTaskContentState.Ready).task
            assertEquals(OrderStatus.Ready, readyAfterApprove.status)
            assertFalse(readyAfterApprove.serverFulfillment.fulfillments.first().canApprove)
            assertTrue(readyAfterApprove.serverFulfillment.fulfillments.first().canUpdateTracking)
            assertTrue(readyAfterApprove.serverFulfillment.fulfillments.first().canCancel)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when updating tracking and cancelling fulfillment then Saleor actions validate and update state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val initial = sampleDetails(
            status = OrderStatus.Ready,
            fulfilledQty = 2,
            fulfillments = listOf(PickingFulfillmentRecord("ful-1", "FULFILLED", warehouse = warehouse))
        )
        val afterTracking = sampleDetails(
            status = OrderStatus.Ready,
            fulfilledQty = 2,
            fulfillments = listOf(
                PickingFulfillmentRecord("ful-1", "FULFILLED", trackingNumber = "TRK-555", warehouse = warehouse)
            )
        )
        val afterCancel = sampleDetails(
            status = OrderStatus.Placed,
            fulfilledQty = 0,
            fulfillments = listOf(PickingFulfillmentRecord("ful-1", "CANCELED", warehouse = warehouse))
        )
        var capturedTracking: String? = null
        val vm = createViewModel(
            loadDetails = { Result.success(initial) },
            onTracking = { _, _, id, trk, _ ->
                assertEquals("ful-1", id)
                capturedTracking = trk
                Result.success(afterTracking)
            },
            onCancel = { _, _, id, wh ->
                assertEquals("ful-1", id)
                assertEquals("wh-1", wh)
                Result.success(afterCancel)
            }
        )
        try {
            runCurrent()
            vm.onIntent(PickingTaskIntent.TrackingNumberDraftChanged("  "))
            vm.onIntent(PickingTaskIntent.SubmitTrackingNumber("ful-1", "  "))
            runCurrent()
            assertNull(capturedTracking)
            val blankTrack = (vm.state.value.content as PickingTaskContentState.Ready).task
            assertNotNull(blankTrack.serverFulfillment.actionErrorMessage)

            vm.onIntent(PickingTaskIntent.TrackingNumberDraftChanged("TRK-555"))
            vm.onIntent(PickingTaskIntent.SubmitTrackingNumber("ful-1", "TRK-555"))
            runCurrent()
            assertEquals("TRK-555", capturedTracking)
            val tracked = (vm.state.value.content as PickingTaskContentState.Ready).task
            assertEquals("TRK-555", tracked.serverFulfillment.fulfillments.first().trackingNumber)

            vm.onIntent(PickingTaskIntent.CancelFulfillment("ful-1", "wh-1"))
            runCurrent()
            val cancelled = (vm.state.value.content as PickingTaskContentState.Ready).task
            assertEquals("CANCELED", cancelled.serverFulfillment.fulfillments.first().status)
            assertFalse(cancelled.serverFulfillment.fulfillments.first().canCancel)
            assertTrue(cancelled.serverFulfillment.canFulfillOrder)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when fulfill is already submitting then double tap is ignored`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val gate = CompletableDeferred<Unit>()
        var fulfillCalls = 0
        val initial = sampleDetails(status = OrderStatus.Placed, fulfilledQty = 0)
        val updated = sampleDetails(status = OrderStatus.Ready, fulfilledQty = 2)
        val vm = createViewModel(
            loadDetails = { Result.success(initial) },
            onFulfill = { _, _, _, _ ->
                fulfillCalls++
                gate.await()
                Result.success(updated)
            }
        )
        try {
            runCurrent()
            vm.onIntent(PickingTaskIntent.FulfillOrder("T3JkZXI6MTA="))
            runCurrent()
            assertTrue((vm.state.value.content as PickingTaskContentState.Ready).task.isSubmitting)

            // Second tap while in flight must be ignored.
            vm.onIntent(PickingTaskIntent.FulfillOrder("T3JkZXI6MTA="))
            vm.onIntent(PickingTaskIntent.ApproveFulfillment("ful-1"))
            runCurrent()
            assertEquals(1, fulfillCalls)

            gate.complete(Unit)
            runCurrent()
            val finalTask = (vm.state.value.content as PickingTaskContentState.Ready).task
            assertFalse(finalTask.isSubmitting)
            assertEquals(OrderStatus.Ready, finalTask.status)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when order has no warehouse allocation or mutation fails then error stays inline and denied revokes`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val noAllocationOrder = sampleDetails(
                status = OrderStatus.Placed,
                fulfilledQty = 0,
                includeAllocation = false,
                includeSummaryWarehouse = false
            )
            var cleared = 0
            var failWithDenied = false
            val vm = createViewModel(
                loadDetails = { Result.success(noAllocationOrder) },
                onApprove = { _, _, _, _ ->
                    if (failWithDenied) {
                        Result.failure(PickingAccessDeniedException("Forbidden"))
                    } else {
                        Result.failure(PickingUnavailableException("Order cannot be approved"))
                    }
                },
                onClear = { cleared++ }
            )
            try {
                runCurrent()
                val task = (vm.state.value.content as PickingTaskContentState.Ready).task
                assertFalse(task.serverFulfillment.canFulfillOrder)
                assertNotNull(task.serverFulfillment.fulfillDisabledReason)

                vm.onIntent(PickingTaskIntent.FulfillOrder("T3JkZXI6MTA="))
                runCurrent()
                assertNotNull(
                    (vm.state.value.content as PickingTaskContentState.Ready).task.serverFulfillment.actionErrorMessage
                )

                vm.onIntent(PickingTaskIntent.ApproveFulfillment("ful-1"))
                runCurrent()
                val afterError = (vm.state.value.content as PickingTaskContentState.Ready).task
                assertFalse(afterError.isSubmitting)
                assertEquals("Order cannot be approved", afterError.serverFulfillment.actionErrorMessage)
                assertEquals(OrderStatus.Placed, afterError.status)

                failWithDenied = true
                vm.onIntent(PickingTaskIntent.ApproveFulfillment("ful-1"))
                runCurrent()
                assertTrue(vm.state.value.content is PickingTaskContentState.AccessRevoked)
                assertTrue(cleared > 0)
            } finally {
                vm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `when refresh runs and blocked ops fire then updates cleanly without fake mutations`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        var loadCount = 0
        val vm = createViewModel(
            loadDetails = {
                loadCount++
                Result.success(
                    sampleDetails(
                        status = if (loadCount == 1) OrderStatus.Placed else OrderStatus.Picking,
                        fulfilledQty = if (loadCount == 1) 0 else 1
                    )
                )
            }
        )
        try {
            runCurrent()
            assertEquals(OrderStatus.Placed, (vm.state.value.content as PickingTaskContentState.Ready).task.status)

            vm.effects.test {
                vm.onIntent(PickingTaskIntent.ClaimTask("T3JkZXI6MTA="))
                vm.onIntent(PickingTaskIntent.SubmitBarcode("T3JkZXI6MTA=", "SKU-MILK"))
                vm.onIntent(PickingTaskIntent.OpenShortageSheet("line-1"))
                vm.onIntent(PickingTaskIntent.Shortage(ShortageSheetIntent.Confirm("line-1")))
                vm.onIntent(PickingTaskIntent.FinishTask("T3JkZXI6MTA="))
                vm.onIntent(PickingTaskIntent.SubmitPickupCode("T3JkZXI6MTA=", "123456"))
                vm.onIntent(PickingTaskIntent.RequestPartnerHandover("T3JkZXI6MTA="))
                runCurrent()
                repeat(7) { assertTrue(awaitItem() is PickingTaskEffect.ActionBlocked) }
            }

            val afterBlocked = (vm.state.value.content as PickingTaskContentState.Ready).task
            assertEquals(OrderStatus.Placed, afterBlocked.status)
            assertEquals(0, afterBlocked.lines.first().pickedQty)
            assertNotNull(afterBlocked.blockedActionMessage)
            assertNotNull(vm.state.value.blockedActionMessage)

            vm.onIntent(PickingTaskIntent.Refresh)
            runCurrent()
            val refreshed = (vm.state.value.content as PickingTaskContentState.Ready).task
            assertEquals(2, loadCount)
            assertEquals(OrderStatus.Picking, refreshed.status)
            assertEquals(1, refreshed.lines.first().pickedQty)
            assertNull(refreshed.blockedActionMessage)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private fun sampleDetails(
        status: OrderStatus,
        fulfilledQty: Int,
        fulfillments: List<PickingFulfillmentRecord> = emptyList(),
        includeAllocation: Boolean = true,
        includeSummaryWarehouse: Boolean = true
    ): PickingOrderDetails = PickingOrderDetails(
        summary = PickingOrderSummary(
            orderId = "T3JkZXI6MTA=",
            orderNumber = "1010",
            storeId = storeA,
            channelSlug = storeA.value,
            status = status,
            fulfillmentType = FulfillmentType.PICKUP,
            createdAtIso = "2027-01-02T09:00:00+00:00",
            isPaid = true,
            total = Money.ofMinor(1200L, CurrencyCode.RUB),
            warehouse = if (includeSummaryWarehouse) warehouse else null,
            fulfillments = fulfillments
        ),
        lines = listOf(
            PickingOrderLine(
                lineId = "line-1",
                productName = "Молоко 3,2%",
                sku = "SKU-MILK",
                orderedQuantity = 2,
                fulfilledQuantity = fulfilledQty,
                quantityToFulfill = (2 - fulfilledQty).coerceAtLeast(0),
                allocations = if (includeAllocation) {
                    listOf(PickingLineAllocation(warehouse = warehouse, quantity = 2))
                } else {
                    emptyList()
                }
            )
        ),
        fulfillments = fulfillments
    )

    private fun createViewModel(
        loadDetails: suspend () -> Result<PickingOrderDetails>,
        onFulfill: suspend (
            AccessScope,
            StoreId,
            PickingFulfillRequest,
            Map<String, Int>?
        ) -> Result<PickingOrderDetails> = { _, _, _, _ -> Result.failure(UnsupportedOperationException()) },
        onApprove: suspend (AccessScope, StoreId, String, Boolean) -> Result<PickingOrderDetails> = { _, _, _, _ ->
            Result.failure(UnsupportedOperationException())
        },
        onCancel: suspend (AccessScope, StoreId, String, String) -> Result<PickingOrderDetails> = { _, _, _, _ ->
            Result.failure(UnsupportedOperationException())
        },
        onTracking: suspend (AccessScope, StoreId, String, String, Boolean) -> Result<PickingOrderDetails> =
            { _, _, _, _, _ -> Result.failure(UnsupportedOperationException()) },
        onClear: () -> Unit = {}
    ): PickingTaskViewModel {
        val session = MutableStateFlow<AccessScope?>(employee)
        val repository = object : PickingRepository {
            override suspend fun loadQueue(storeId: StoreId, afterCursor: String?): Result<PickingQueuePage> =
                error("Unused")

            override suspend fun loadOrderDetails(storeId: StoreId, orderId: String): Result<PickingOrderDetails> =
                error("Stubbed")

            override suspend fun clearLocalSession() = onClear()
        }
        return PickingTaskViewModel(
            storeId = storeA,
            orderId = "T3JkZXI6MTA=",
            session = object : SessionReader {
                override val access = session
            },
            getPickingTaskDetails = object : GetPickingTaskDetailsUseCase {
                override suspend fun invoke(
                    origin: AccessScope,
                    storeId: StoreId,
                    orderId: String
                ): Result<PickingOrderDetails> = loadDetails()
            },
            repository = repository,
            analytics = AnalyticsTracker { },
            fulfillPickingOrder = object : FulfillPickingOrderUseCase {
                override suspend fun invoke(
                    origin: AccessScope,
                    storeId: StoreId,
                    request: PickingFulfillRequest,
                    expectedRemainingByLineId: Map<String, Int>?
                ): Result<PickingOrderDetails> = onFulfill(origin, storeId, request, expectedRemainingByLineId)
            },
            approvePickingFulfillment = object : ApprovePickingFulfillmentUseCase {
                override suspend fun invoke(
                    origin: AccessScope,
                    storeId: StoreId,
                    fulfillmentId: String,
                    notifyCustomer: Boolean
                ): Result<PickingOrderDetails> = onApprove(origin, storeId, fulfillmentId, notifyCustomer)
            },
            cancelPickingFulfillment = object : CancelPickingFulfillmentUseCase {
                override suspend fun invoke(
                    origin: AccessScope,
                    storeId: StoreId,
                    fulfillmentId: String,
                    warehouseId: String
                ): Result<PickingOrderDetails> = onCancel(origin, storeId, fulfillmentId, warehouseId)
            },
            updatePickingTracking = object : UpdatePickingTrackingUseCase {
                override suspend fun invoke(
                    origin: AccessScope,
                    storeId: StoreId,
                    fulfillmentId: String,
                    trackingNumber: String,
                    notifyCustomer: Boolean
                ): Result<PickingOrderDetails> =
                    onTracking(origin, storeId, fulfillmentId, trackingNumber, notifyCustomer)
            }
        )
    }
}
