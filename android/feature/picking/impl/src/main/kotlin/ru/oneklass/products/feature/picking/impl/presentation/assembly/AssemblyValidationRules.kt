package ru.oneklass.products.feature.picking.impl.presentation.assembly

import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.OrderStatus

internal const val PICKUP_CODE_LENGTH = 6

internal enum class QuantityEditMode {
    LOCKED,
    DECREMENT_ONLY,
    EDITABLE,
    ADD_DISABLED_EMPTY
}

internal fun isShortageSheetLocked(state: ShortageSheetUiState): Boolean =
    state.isSubmitting || state.isAwaitingCustomerReview || !state.canEdit

internal fun resolveQuantityEditMode(
    factQty: Int,
    requiredQty: Int,
    stockAvailable: Boolean,
    isEditingLocked: Boolean
): QuantityEditMode {
    if (isEditingLocked) return QuantityEditMode.LOCKED
    val safeFact = factQty.coerceAtLeast(0)
    val safeRequired = requiredQty.coerceAtLeast(0)
    val canIncrease = stockAvailable && safeFact < safeRequired
    return when {
        safeFact == 0 && !canIncrease -> QuantityEditMode.ADD_DISABLED_EMPTY
        !canIncrease -> QuantityEditMode.DECREMENT_ONLY
        else -> QuantityEditMode.EDITABLE
    }
}

internal fun canSaveShortage(state: ShortageSheetUiState): Boolean {
    if (isShortageSheetLocked(state) || !state.canSave) return false
    val needsReason = state.factQty.coerceAtLeast(0) < state.requiredQty.coerceAtLeast(0)
    return !needsReason || state.selectedReason != null
}

internal fun sanitizePickupCodeInput(raw: String): String = raw.filter { it in '0'..'9' }.take(PICKUP_CODE_LENGTH)

internal fun canShowHandoverCard(state: PickingTaskUiState): Boolean = when (state.status) {
    OrderStatus.Ready,
    OrderStatus.Issued,
    OrderStatus.InDelivery,
    OrderStatus.Delivered
    -> true
    else -> false
}

internal fun canSubmitPickupCode(code: String, state: PickingTaskUiState): Boolean =
    state.fulfillmentType == FulfillmentType.PICKUP &&
        state.status.allowsPickupIssue &&
        state.claimState == PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE &&
        state.handover.canVerifyPickupCode &&
        !state.isSubmitting &&
        code.length == PICKUP_CODE_LENGTH &&
        code.all { it in '0'..'9' }

internal fun canRequestPartnerHandover(state: PickingTaskUiState): Boolean =
    state.fulfillmentType == FulfillmentType.DELIVERY &&
        state.status == OrderStatus.Ready &&
        state.claimState == PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE &&
        state.handover.canHandoverToPartner &&
        !state.isSubmitting
