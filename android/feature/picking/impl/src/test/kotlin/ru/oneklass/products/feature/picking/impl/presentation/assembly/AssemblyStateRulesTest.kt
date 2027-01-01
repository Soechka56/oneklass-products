package ru.oneklass.products.feature.picking.impl.presentation.assembly

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.OrderStatus

class AssemblyStateRulesTest {
    @Test
    fun `when filtering queue by status then items match expected buckets and unknown stays only in all`() {
        val items = listOf(
            queueItem("1", OrderStatus.Placed),
            queueItem("2", OrderStatus.Picking),
            queueItem("3", OrderStatus.NeedsReview),
            queueItem("4", OrderStatus.Ready),
            queueItem("5", OrderStatus.InDelivery),
            queueItem("6", OrderStatus.Issued),
            queueItem("7", OrderStatus.Delivered),
            queueItem("8", OrderStatus.Cancelled),
            queueItem("9", OrderStatus.Unknown("mystery"))
        )

        val cases = listOf(
            PickingQueueFilter.ALL to listOf("1", "2", "3", "4", "5", "6", "7", "8", "9"),
            PickingQueueFilter.NEW to listOf("1"),
            PickingQueueFilter.IN_PROGRESS to listOf("2"),
            PickingQueueFilter.WAITING_REVIEW to listOf("3"),
            PickingQueueFilter.READY to listOf("4", "5"),
            PickingQueueFilter.COMPLETED to listOf("6", "7", "8")
        )

        cases.forEach { (filter, expectedIds) ->
            assertEquals(expectedIds, filterQueueItems(items, filter).map { it.taskId })
        }
    }

    @Test
    fun `when claim is pending or owned by another employee then repeat queue action is blocked`() {
        val cases = listOf(
            queueItem("1", OrderStatus.Placed, PickingClaimState.AVAILABLE, true) to true,
            queueItem("2", OrderStatus.Placed, PickingClaimState.PENDING, true) to false,
            queueItem("3", OrderStatus.Picking, PickingClaimState.CLAIMED_BY_OTHER, true) to false,
            queueItem("4", OrderStatus.Picking, PickingClaimState.UNAVAILABLE, true) to false,
            queueItem("5", OrderStatus.Unknown("bad"), PickingClaimState.AVAILABLE, true) to false,
            queueItem("6", OrderStatus.Picking, PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE, true) to true,
            queueItem("7", OrderStatus.Picking, PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE, false) to false
        )

        cases.forEach { (item, expected) ->
            assertEquals(item.taskId, expected, canLaunchQueueAction(item))
        }
    }

    @Test
    fun `when two scans succeed and one is rejected then progress reflects only confirmed fact two`() {
        val line = PickingLineUi(
            lineId = "milk",
            productName = "Milk",
            requiredQty = 3,
            pickedQty = 2
        )
        val state = PickingTaskUiState(
            taskId = "t-1",
            orderNumber = "1042",
            status = OrderStatus.Picking,
            fulfillmentType = FulfillmentType.PICKUP,
            claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
            lines = listOf(line),
            canScan = true,
            scanFeedback = ScanFeedbackUi.WrongBarcode(
                reason = WrongBarcodeReason.NOT_FOUND,
                barcode = "0000"
            )
        )

        val progress = computePickingProgress(state.lines)

        assertEquals(2, progress.pickedUnits)
        assertEquals(3, progress.requiredUnits)
        assertEquals(1, progress.uncheckedLines)
        assertTrue(progress.hasShortage)
    }

    @Test
    fun `when sorting fifteen picking lines then unchecked come first and shortage precedes done`() {
        val lines = List(15) { index ->
            val id = "line-${index + 1}"
            when (index) {
                0 -> PickingLineUi(id, "Done", requiredQty = 1, pickedQty = 1)
                4 -> PickingLineUi(
                    id,
                    "Shortage",
                    requiredQty = 2,
                    pickedQty = 1,
                    shortageReason = ShortageReason.DAMAGED
                )
                9 -> PickingLineUi(id, "Unchecked", requiredQty = 3, pickedQty = 1)
                else -> PickingLineUi(id, "Done $index", requiredQty = 1, pickedQty = 1)
            }
        }

        val sorted = sortPickingLines(lines)
        val progress = computePickingProgress(lines)

        assertEquals("line-10", sorted.first().lineId)
        assertEquals("line-5", sorted[1].lineId)
        assertEquals(15, progress.totalLines)
        assertEquals(14, progress.resolvedLines)
        assertEquals(1, progress.uncheckedLines)
    }

    @Test
    fun `when calculating progress fraction then zero required returns zero and overflow clamps to one`() {
        val zero = PickingProgressUi(
            pickedUnits = 0,
            requiredUnits = 0,
            resolvedLines = 0,
            totalLines = 0,
            uncheckedLines = 0,
            hasShortage = false
        )
        val over = zero.copy(pickedUnits = 5, requiredUnits = 3)

        assertEquals(0f, progressFraction(zero), 0.0001f)
        assertEquals(1f, progressFraction(over), 0.0001f)
    }

    @Test
    fun `when resolving quantity edit mode then out of stock allows decrement only and lock blocks both directions`() {
        data class Case(
            val factQty: Int,
            val requiredQty: Int,
            val stockAvailable: Boolean,
            val isEditingLocked: Boolean,
            val expected: QuantityEditMode
        )

        val cases = listOf(
            Case(0, 2, true, false, QuantityEditMode.EDITABLE),
            Case(1, 2, true, false, QuantityEditMode.EDITABLE),
            Case(2, 2, true, false, QuantityEditMode.DECREMENT_ONLY),
            Case(0, 2, false, false, QuantityEditMode.ADD_DISABLED_EMPTY),
            Case(1, 2, false, false, QuantityEditMode.DECREMENT_ONLY),
            Case(1, 2, true, true, QuantityEditMode.LOCKED),
            Case(0, 2, false, true, QuantityEditMode.LOCKED)
        )

        cases.forEach { case ->
            assertEquals(
                case.expected,
                resolveQuantityEditMode(
                    factQty = case.factQty,
                    requiredQty = case.requiredQty,
                    stockAvailable = case.stockAvailable,
                    isEditingLocked = case.isEditingLocked
                )
            )
        }
    }

    @Test
    fun `when saving shortage then missing reason or lock disables save`() {
        val base = ShortageSheetUiState(
            taskId = "t-1",
            lineId = "l-1",
            productName = "Milk",
            requiredQty = 2,
            factQty = 1,
            selectedReason = null,
            canEdit = true,
            canSave = true
        )

        assertFalse(canSaveShortage(base))
        assertTrue(canSaveShortage(base.copy(selectedReason = ShortageReason.OUT_OF_STOCK)))
        assertTrue(canSaveShortage(base.copy(factQty = 2, selectedReason = null)))
        assertFalse(canSaveShortage(base.copy(selectedReason = ShortageReason.OUT_OF_STOCK, isSubmitting = true)))
        assertFalse(
            canSaveShortage(
                base.copy(
                    selectedReason = ShortageReason.OUT_OF_STOCK,
                    isAwaitingCustomerReview = true
                )
            )
        )
        assertFalse(canSaveShortage(base.copy(selectedReason = ShortageReason.OUT_OF_STOCK, canSave = false)))
    }

    @Test
    fun `when task awaits review or is claimed by another then scanning editing and finish are blocked`() {
        val line = PickingLineUi("l-1", "Bread", requiredQty = 1, pickedQty = 1)
        val active = PickingTaskUiState(
            taskId = "t-1",
            orderNumber = "1042",
            status = OrderStatus.Picking,
            fulfillmentType = FulfillmentType.PICKUP,
            claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
            lines = listOf(line),
            canScan = true,
            barcodeDraft = "123456",
            finishAction = FinishActionUiState(enabled = true)
        )

        assertTrue(canShowScanner(active))
        assertTrue(canSubmitScan(active))
        assertTrue(canEditTaskLine(active, line))
        assertTrue(canFinishTask(active))

        val review = active.copy(status = OrderStatus.NeedsReview)
        assertFalse(canShowScanner(review))
        assertFalse(canSubmitScan(review))
        assertFalse(canEditTaskLine(review, line))
        assertFalse(canFinishTask(review))

        val other = active.copy(claimState = PickingClaimState.CLAIMED_BY_OTHER)
        assertFalse(canShowScanner(other))
        assertFalse(canEditTaskLine(other, line))
        assertFalse(canFinishTask(other))

        val callerDisabled = active.copy(finishAction = FinishActionUiState(enabled = false))
        assertFalse(canFinishTask(callerDisabled))

        val submittingScan = active.copy(scanFeedback = ScanFeedbackUi.Submitting("123456"))
        assertFalse(canSubmitScan(submittingScan))
    }

    @Test
    fun `when validating pickup code and partner delivery then delivery hides pickup verification`() {
        assertEquals("123456", sanitizePickupCodeInput("12a3-45678"))
        assertEquals("", sanitizePickupCodeInput("abcdef"))

        val pickupReady = PickingTaskUiState(
            taskId = "t-1",
            orderNumber = "1046",
            status = OrderStatus.Ready,
            fulfillmentType = FulfillmentType.PICKUP,
            claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
            lines = emptyList(),
            handover = PickingHandoverUiState(canVerifyPickupCode = true)
        )
        assertTrue(canSubmitPickupCode("123456", pickupReady))
        assertFalse(canSubmitPickupCode("12345", pickupReady))
        assertFalse(canSubmitPickupCode("123456", pickupReady.copy(isSubmitting = true)))
        assertFalse(canSubmitPickupCode("123456", pickupReady.copy(status = OrderStatus.Issued)))
        assertFalse(
            canSubmitPickupCode(
                "123456",
                pickupReady.copy(handover = PickingHandoverUiState(canVerifyPickupCode = false))
            )
        )

        val deliveryReady = pickupReady.copy(
            fulfillmentType = FulfillmentType.DELIVERY,
            handover = PickingHandoverUiState(canVerifyPickupCode = true, canHandoverToPartner = true)
        )
        assertFalse(canSubmitPickupCode("123456", deliveryReady))
        assertTrue(canRequestPartnerHandover(deliveryReady))
        assertFalse(canRequestPartnerHandover(deliveryReady.copy(status = OrderStatus.InDelivery)))
    }

    private fun queueItem(
        taskId: String,
        status: OrderStatus,
        claimState: PickingClaimState = PickingClaimState.AVAILABLE,
        actionEnabled: Boolean = true
    ): PickingQueueItemUi = PickingQueueItemUi(
        taskId = taskId,
        orderNumber = taskId,
        status = status,
        fulfillmentType = FulfillmentType.PICKUP,
        claimState = claimState,
        primaryAction = PickingQueueActionUi(
            kind = PickingQueueActionKind.CLAIM,
            enabled = actionEnabled
        )
    )
}
