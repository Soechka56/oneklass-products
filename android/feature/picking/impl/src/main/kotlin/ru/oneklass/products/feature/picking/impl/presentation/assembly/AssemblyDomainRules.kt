package ru.oneklass.products.feature.picking.impl.presentation.assembly

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillLineRequest
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillLineStock
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillRequest
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderLine

private val RU_DOT_DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT)

private val ACTIVE_FULFILLMENT_STATUSES: Set<String> = setOf(
    "FULFILLED",
    "WAITING_FOR_APPROVAL"
)

internal const val FULFILLMENT_STATUS_WAITING_APPROVAL: String = "WAITING_FOR_APPROVAL"

internal sealed interface ClaimEvaluation {
    data object Allowed : ClaimEvaluation

    data object BlockedByBackend : ClaimEvaluation

    data class ConflictWithOtherPicker(val message: String) : ClaimEvaluation

    data object Unavailable : ClaimEvaluation
}

internal sealed interface PackScanValidationResult {
    data class Accepted(val lineId: String, val productName: String, val nextPickedQty: Int, val requiredQty: Int) :
        PackScanValidationResult

    data class RejectedWrongItem(val barcode: String) : PackScanValidationResult

    data class RejectedExpiredBatch(
        val lineId: String,
        val productName: String,
        val batchLabel: String?,
        val expiryLabel: String?
    ) : PackScanValidationResult

    data class RejectedOverpick(
        val lineId: String,
        val productName: String,
        val currentPickedQty: Int,
        val requiredQty: Int
    ) : PackScanValidationResult

    data object RejectedBlockedByBackend : PackScanValidationResult

    data object RejectedTaskNotEditable : PackScanValidationResult
}

internal sealed interface ShortageDecisionValidation {
    data class Valid(val requiresCustomerReview: Boolean) : ShortageDecisionValidation

    data object ReasonRequired : ShortageDecisionValidation

    data object LockedAwaitingBuyerDecision : ShortageDecisionValidation

    data object InvalidQuantity : ShortageDecisionValidation

    data object BlockedByBackend : ShortageDecisionValidation
}

internal sealed interface PickupHandoverValidation {
    data object BlockedByBackend : PickupHandoverValidation

    data object NotPickupOrder : PickupHandoverValidation

    data object InvalidStatus : PickupHandoverValidation

    data object InvalidCodeFormat : PickupHandoverValidation

    data class ServerCodeMismatch(val currentStatus: OrderStatus) : PickupHandoverValidation

    data class Issued(val nextStatus: OrderStatus, val stockWrittenOff: Boolean) : PickupHandoverValidation

    data class AlreadyIssuedIdempotent(val currentStatus: OrderStatus, val stockWrittenOff: Boolean) :
        PickupHandoverValidation
}

internal fun isFulfillmentWaitingApproval(status: String): Boolean =
    status.trim().equals(FULFILLMENT_STATUS_WAITING_APPROVAL, ignoreCase = true)

internal fun isFulfillmentActiveForMutation(status: String): Boolean =
    status.trim().uppercase(Locale.ROOT) in ACTIVE_FULFILLMENT_STATUSES

internal fun buildFulfillRequest(details: PickingOrderDetails, trackingNumber: String? = null): PickingFulfillRequest? {
    val canFulfill = details.capabilities.canFulfillOrder &&
        details.status != OrderStatus.Cancelled &&
        details.status.isKnown
    val fallbackWarehouseId = details.summary.warehouse?.warehouseId
    val lineRequests = if (canFulfill) {
        details.lines.mapNotNull { line ->
            buildLineFulfillRequest(line = line, fallbackWarehouseId = fallbackWarehouseId)
        }
    } else {
        emptyList()
    }
    return lineRequests.takeIf { it.isNotEmpty() }?.let { validLines ->
        PickingFulfillRequest(
            orderId = details.orderId,
            lines = validLines,
            notifyCustomer = true,
            allowStockToBeExceeded = false,
            trackingNumber = trackingNumber?.trim()?.takeIf { it.isNotEmpty() }
        )
    }
}

private fun buildLineFulfillRequest(line: PickingOrderLine, fallbackWarehouseId: String?): PickingFulfillLineRequest? {
    if (line.quantityToFulfill <= 0) return null
    val stocks = if (line.allocations.isNotEmpty()) {
        var remaining = line.quantityToFulfill
        buildList {
            for (allocation in line.allocations) {
                if (remaining <= 0) break
                val take = minOf(remaining, allocation.quantity)
                if (take > 0) {
                    add(PickingFulfillLineStock(warehouseId = allocation.warehouse.warehouseId, quantity = take))
                    remaining -= take
                }
            }
        }
    } else if (!fallbackWarehouseId.isNullOrBlank()) {
        listOf(PickingFulfillLineStock(warehouseId = fallbackWarehouseId, quantity = line.quantityToFulfill))
    } else {
        emptyList()
    }
    return stocks.takeIf { it.isNotEmpty() }?.let { validStocks ->
        PickingFulfillLineRequest(orderLineId = line.lineId, stocks = validStocks)
    }
}

internal fun evaluateTaskClaim(
    state: PickingTaskUiState,
    canClaimOnBackend: Boolean,
    conflictMessage: String? = null
): ClaimEvaluation = when {
    !canClaimOnBackend -> ClaimEvaluation.BlockedByBackend
    state.claimState == PickingClaimState.CLAIMED_BY_OTHER -> ClaimEvaluation.ConflictWithOtherPicker(
        message = conflictMessage?.takeIf { it.isNotBlank() }
            ?: state.claimErrorMessage.orEmpty()
    )
    canClaimTask(state) -> ClaimEvaluation.Allowed
    else -> ClaimEvaluation.Unavailable
}

internal fun applyClaimConflict(state: PickingTaskUiState, conflictMessage: String): PickingTaskUiState = state.copy(
    claimState = PickingClaimState.CLAIMED_BY_OTHER,
    canClaim = false,
    canScan = false,
    claimErrorMessage = conflictMessage,
    isSubmitting = false,
    lines = state.lines.map { it.copy(isEditingAllowed = false) },
    finishAction = state.finishAction.copy(enabled = false, disabledReason = conflictMessage),
    shortageSheet = null
)

internal fun isLineBatchExpired(line: PickingLineUi, todayIsoDate: String? = null): Boolean {
    val today = todayIsoDate?.let(::parseFlexibleLocalDate)
    val expiry = line.batchExpiryLabel?.let(::parseFlexibleLocalDate)
    return line.batchIsExpired || (today != null && expiry != null && expiry.isBefore(today))
}

internal fun validatePackScan(
    state: PickingTaskUiState,
    rawBarcode: String,
    todayIsoDate: String? = null,
    canScanOnBackend: Boolean = state.canScan
): PackScanValidationResult {
    val editable = state.claimState == PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE &&
        state.status == OrderStatus.Picking &&
        !state.status.requiresCustomerReview &&
        !state.isSubmitting
    val normalized = rawBarcode.trim()
    val matchedLine = normalized.takeIf { it.isNotEmpty() }?.let { code ->
        state.lines.firstOrNull { line -> line.sku?.trim()?.equals(code, ignoreCase = true) == true }
    }
    return when {
        !canScanOnBackend -> PackScanValidationResult.RejectedBlockedByBackend
        !editable -> PackScanValidationResult.RejectedTaskNotEditable
        matchedLine == null -> PackScanValidationResult.RejectedWrongItem(normalized)
        isLineBatchExpired(matchedLine, todayIsoDate) -> PackScanValidationResult.RejectedExpiredBatch(
            lineId = matchedLine.lineId,
            productName = matchedLine.productName,
            batchLabel = matchedLine.batchLabel,
            expiryLabel = matchedLine.batchExpiryLabel
        )
        matchedLine.pickedQty >= matchedLine.requiredQty -> PackScanValidationResult.RejectedOverpick(
            lineId = matchedLine.lineId,
            productName = matchedLine.productName,
            currentPickedQty = matchedLine.pickedQty,
            requiredQty = matchedLine.requiredQty
        )
        else -> PackScanValidationResult.Accepted(
            lineId = matchedLine.lineId,
            productName = matchedLine.productName,
            nextPickedQty = matchedLine.pickedQty + 1,
            requiredQty = matchedLine.requiredQty
        )
    }
}

internal fun applyValidatedPackScan(lines: List<PickingLineUi>, result: PackScanValidationResult): List<PickingLineUi> =
    when (result) {
        is PackScanValidationResult.Accepted -> lines.map { line ->
            if (line.lineId == result.lineId) {
                line.copy(pickedQty = (line.pickedQty + 1).coerceAtMost(line.requiredQty))
            } else {
                line
            }
        }
        else -> lines
    }

internal fun validateShortageDecision(
    pickedQty: Int,
    requiredQty: Int,
    reasonText: String?,
    orderStatus: OrderStatus,
    canRecordOnBackend: Boolean
): ShortageDecisionValidation = when {
    !canRecordOnBackend -> ShortageDecisionValidation.BlockedByBackend
    orderStatus.requiresCustomerReview -> ShortageDecisionValidation.LockedAwaitingBuyerDecision
    pickedQty < 0 || requiredQty < 0 || pickedQty > requiredQty -> ShortageDecisionValidation.InvalidQuantity
    pickedQty < requiredQty && reasonText.isNullOrBlank() -> ShortageDecisionValidation.ReasonRequired
    else -> ShortageDecisionValidation.Valid(requiresCustomerReview = pickedQty < requiredQty)
}

internal fun evaluatePickupHandover(
    state: PickingTaskUiState,
    rawCode: String,
    serverConfirmedMatch: Boolean? = null
): PickupHandoverValidation {
    val trimmed = rawCode.trim()
    val validFormat = trimmed.length == PICKUP_CODE_LENGTH && trimmed.all { it in '0'..'9' }
    return when {
        state.fulfillmentType != FulfillmentType.PICKUP -> PickupHandoverValidation.NotPickupOrder
        !state.handover.canVerifyPickupCode -> PickupHandoverValidation.BlockedByBackend
        state.status == OrderStatus.Issued -> PickupHandoverValidation.AlreadyIssuedIdempotent(
            currentStatus = OrderStatus.Issued,
            stockWrittenOff = false
        )
        !state.status.allowsPickupIssue -> PickupHandoverValidation.InvalidStatus
        !validFormat -> PickupHandoverValidation.InvalidCodeFormat
        serverConfirmedMatch == true -> PickupHandoverValidation.Issued(
            nextStatus = OrderStatus.Issued,
            stockWrittenOff = true
        )
        else -> PickupHandoverValidation.ServerCodeMismatch(currentStatus = state.status)
    }
}

private fun parseFlexibleLocalDate(raw: String): LocalDate? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val isoPrefix = trimmed.take(ISO_DATE_LENGTH)
    return try {
        LocalDate.parse(isoPrefix)
    } catch (_: DateTimeParseException) {
        try {
            LocalDate.parse(trimmed, RU_DOT_DATE_FORMAT)
        } catch (_: DateTimeParseException) {
            null
        }
    }
}

private const val ISO_DATE_LENGTH: Int = 10
