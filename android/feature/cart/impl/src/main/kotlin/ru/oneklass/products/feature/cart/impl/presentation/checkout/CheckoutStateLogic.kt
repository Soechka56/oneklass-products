package ru.oneklass.products.feature.cart.impl.presentation.checkout

import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.model.FulfillmentType

internal fun isCheckoutEditable(state: CheckoutUiState): Boolean = when (state.submissionState) {
    CheckoutSubmissionState.Submitting,
    is CheckoutSubmissionState.VerifyingResult,
    is CheckoutSubmissionState.Confirmed
    -> false
    CheckoutSubmissionState.Idle,
    is CheckoutSubmissionState.PaymentUnavailable
    -> true
}

internal fun hasAvailablePayment(state: CheckoutUiState): Boolean =
    state.paymentStatus !is CheckoutPaymentStatus.Unavailable &&
        state.submissionState !is CheckoutSubmissionState.PaymentUnavailable

internal fun selectedPickupPoint(state: CheckoutUiState): CheckoutPickupPoint? {
    val selectedId = state.selectedPickupPointId ?: return null
    return state.pickupPoints.firstOrNull { it.id == selectedId }
}

internal fun canConfirmPickupSelection(sheet: PickupPointSheetState): Boolean {
    val candidateId = sheet.pendingPointId
    return sheet.isEditable &&
        !sheet.isLoading &&
        candidateId != null &&
        sheet.points.any { it.id == candidateId }
}

internal fun totalItemCount(lines: List<CheckoutLineItem>): Int = lines.fold(0) { acc, line ->
    val safeQty = line.quantity.coerceAtLeast(0)
    (acc.toLong() + safeQty).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

internal fun isFulfillmentReady(state: CheckoutUiState): Boolean = when (state.fulfillment) {
    FulfillmentType.PICKUP -> selectedPickupPoint(state) != null
    FulfillmentType.DELIVERY -> {
        val delivery = state.delivery
        val ratesState = delivery.ratesState
        val hasConfirmedRate = ratesState is CheckoutDeliveryRatesState.Loaded &&
            delivery.selectedRateId != null &&
            ratesState.rates.any { it.id == delivery.selectedRateId }
        delivery.address.isNotBlank() &&
            delivery.addressError == null &&
            hasConfirmedRate
    }
}

internal fun canSubmitOrder(state: CheckoutUiState): Boolean = state.canSubmit &&
    state.submissionState is CheckoutSubmissionState.Idle &&
    state.priceReview !is CheckoutPriceReviewState.Required &&
    hasAvailablePayment(state) &&
    state.lines.isNotEmpty() &&
    state.lines.none { it.isUnavailable } &&
    state.recipientNameError == null &&
    isFulfillmentReady(state)

internal fun resolveCheckoutDockState(state: CheckoutUiState): CheckoutDockState {
    val totalText = state.summary.total?.let(MoneyFormatter::formatPlain)
    return when (val submission = state.submissionState) {
        CheckoutSubmissionState.Submitting -> CheckoutDockState(
            action = CheckoutDockAction.SUBMITTING,
            enabled = false,
            showProgress = true,
            totalText = totalText
        )
        is CheckoutSubmissionState.VerifyingResult -> CheckoutDockState(
            action = CheckoutDockAction.VERIFY_RESULT,
            enabled = !submission.isChecking,
            showProgress = submission.isChecking,
            totalText = totalText
        )
        is CheckoutSubmissionState.Confirmed -> CheckoutDockState(
            action = CheckoutDockAction.OPEN_ORDER,
            enabled = true,
            showProgress = false,
            totalText = totalText
        )
        is CheckoutSubmissionState.PaymentUnavailable -> CheckoutDockState(
            action = CheckoutDockAction.SUBMIT,
            enabled = false,
            showProgress = false,
            totalText = totalText
        )
        CheckoutSubmissionState.Idle -> {
            if (state.priceReview is CheckoutPriceReviewState.Required) {
                CheckoutDockState(
                    action = CheckoutDockAction.RETURN_TO_CART,
                    enabled = true,
                    showProgress = false,
                    totalText = totalText
                )
            } else {
                CheckoutDockState(
                    action = CheckoutDockAction.SUBMIT,
                    enabled = canSubmitOrder(state),
                    showProgress = false,
                    totalText = totalText
                )
            }
        }
    }
}
