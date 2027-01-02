package ru.oneklass.products.feature.picking.impl.presentation.assembly

import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderLine
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderSummary

internal object PickingUiMapper {
    fun mapQueueItem(summary: PickingOrderSummary): PickingQueueItemUi {
        // Saleor не поддерживает атомарный claim, поэтому из очереди открываем заказ без имитации захвата.
        val canOpen = summary.status.isKnown
        return PickingQueueItemUi(
            taskId = summary.orderId,
            orderNumber = summary.orderNumber,
            status = summary.status,
            fulfillmentType = summary.fulfillmentType,
            lineCount = summary.lineCount,
            claimState = PickingClaimState.AVAILABLE,
            primaryAction = PickingQueueActionUi(
                kind = PickingQueueActionKind.OPEN_DETAILS,
                enabled = canOpen
            )
        )
    }

    fun mapTaskUiState(
        details: PickingOrderDetails,
        storeLabel: String?,
        messages: PickingMessageProvider
    ): PickingTaskUiState {
        val caps = details.capabilities
        val canClaim = caps.canClaimTaskAtomically && details.status == OrderStatus.Placed
        val canScan = caps.canScanBarcodePerPack && details.status == OrderStatus.Picking
        val canVerifyPickup = caps.canVerifyPickupCode && details.status.allowsPickupIssue
        val canDispatchPartner = caps.canDispatchPartnerCourier && details.status == OrderStatus.Ready
        val effectiveStoreLabel = details.summary.warehouse?.name
            ?: details.summary.collectionPointName
            ?: storeLabel

        return PickingTaskUiState(
            taskId = details.orderId,
            orderNumber = details.orderNumber,
            status = details.status,
            fulfillmentType = details.fulfillmentType,
            lines = details.lines.map { line -> mapLine(line, canEdit = caps.canRecordShortageReview) },
            storeLabel = effectiveStoreLabel,
            claimState = if (canClaim) PickingClaimState.AVAILABLE else PickingClaimState.UNAVAILABLE,
            canClaim = canClaim,
            claimErrorMessage = null,
            barcodeDraft = "",
            scanFeedback = if (canScan) {
                ScanFeedbackUi.Idle
            } else {
                ScanFeedbackUi.Rejected(messages.scanUnsupportedReason())
            },
            canScan = canScan,
            finishAction = FinishActionUiState(
                kind = FinishActionKind.COMPLETE_PICKING,
                enabled = false,
                disabledReason = messages.finishUnsupportedReason()
            ),
            handover = PickingHandoverUiState(
                canVerifyPickupCode = canVerifyPickup,
                verificationError = null,
                pickupBlockedReason = if (canVerifyPickup) null else messages.pickupCodeUnsupportedReason(),
                partnerClaimId = details.trackingNumbers.firstOrNull(),
                partnerStatusLabel = null,
                canHandoverToPartner = canDispatchPartner,
                partnerBlockedReason = if (canDispatchPartner) null else messages.partnerHandoverUnsupportedReason()
            ),
            shortageSheet = null,
            isSubmitting = false
        )
    }

    private fun mapLine(line: PickingOrderLine, canEdit: Boolean): PickingLineUi {
        val displayName = if (!line.variantName.isNullOrBlank() && line.variantName != line.productName) {
            "${line.productName} · ${line.variantName}"
        } else {
            line.productName
        }
        return PickingLineUi(
            lineId = line.lineId,
            productName = displayName,
            requiredQty = line.orderedQuantity,
            pickedQty = line.fulfilledQuantity,
            sku = line.sku,
            batchLabel = line.batchNumber,
            batchExpiryLabel = line.expiryDateIso,
            batchIsExpired = false,
            availableStockQty = null,
            shortageReason = null,
            isEditingAllowed = canEdit
        )
    }
}
