package ru.oneklass.products.feature.cart.impl.presentation.checkout

import androidx.compose.runtime.Immutable
import ru.oneklass.products.core.common.mvi.UiIntent
import ru.oneklass.products.core.common.mvi.UiState
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFailureReason
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentReadiness

@Immutable
data class CheckoutPickupPoint(
    val id: String,
    val name: String,
    val address: String? = null,
    val workingHours: String? = null,
    val availabilityNote: String? = null
)

@Immutable
data class PickupPointSheetState(
    val isVisible: Boolean = false,
    val points: List<CheckoutPickupPoint> = emptyList(),
    val selectedPointId: String? = null,
    val pendingPointId: String? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isEditable: Boolean = true
)

@Immutable
data class CheckoutDeliveryRate(val id: String, val name: String, val price: Money, val description: String? = null)

@Immutable
sealed interface CheckoutDeliveryRatesState {
    data object AwaitingAddress : CheckoutDeliveryRatesState

    data object Checking : CheckoutDeliveryRatesState

    data object Empty : CheckoutDeliveryRatesState

    data class Error(val message: String? = null) : CheckoutDeliveryRatesState

    data class Loaded(val rates: List<CheckoutDeliveryRate>) : CheckoutDeliveryRatesState
}

enum class DeliveryFieldError {
    ADDRESS_REQUIRED
}

enum class RecipientFieldError {
    NAME_REQUIRED
}

@Immutable
data class DeliveryAddressFormState(
    val address: String = "",
    val addressError: DeliveryFieldError? = null,
    val comment: String = "",
    val leaveAtDoor: Boolean = false,
    val assemblyStoreName: String? = null,
    val ratesState: CheckoutDeliveryRatesState = CheckoutDeliveryRatesState.AwaitingAddress,
    val selectedRateId: String? = null,
    val localError: String? = null,
    val isEditable: Boolean = true
)

@Immutable
data class CheckoutLineItem(
    val lineId: String,
    val title: String,
    val quantity: Int,
    val variantName: String? = null,
    val totalPrice: Money? = null,
    val isUnavailable: Boolean = false,
    val priceChanged: Boolean = false,
    val availabilityChanged: Boolean = false,
    val availableQuantity: Int? = null,
    val adjustedFromQuantity: Int? = null
)

@Immutable
data class CheckoutSummary(
    val subtotal: Money? = null,
    val discount: Money? = null,
    val deliveryPrice: Money? = null,
    val total: Money? = null
)

@Immutable
sealed interface CheckoutPaymentStatus {
    data class Unavailable(val reason: String? = null) : CheckoutPaymentStatus

    data object PendingConfirmation : CheckoutPaymentStatus

    data class Available(val methodLabel: String = "", val isUnpaidAllowed: Boolean = false) : CheckoutPaymentStatus
}

@Immutable
sealed interface CheckoutPriceReviewState {
    data object None : CheckoutPriceReviewState

    data class Required(val message: String? = null) : CheckoutPriceReviewState
}

@Immutable
sealed interface CheckoutSubmissionState {
    data object Idle : CheckoutSubmissionState

    data object Submitting : CheckoutSubmissionState

    data class ConfirmationRequired(val message: String? = null, val orderNumber: String? = null) :
        CheckoutSubmissionState

    data class VerifyingResult(val isChecking: Boolean = false, val message: String? = null) : CheckoutSubmissionState

    data class PaymentUnavailable(val reason: String? = null) : CheckoutSubmissionState

    data class Deferred(val reason: String? = null) : CheckoutSubmissionState

    data class Failed(val message: String? = null, val reason: CheckoutFailureReason = CheckoutFailureReason.GENERIC) :
        CheckoutSubmissionState

    data class Confirmed(
        val orderNumber: String? = null,
        val orderId: String? = null,
        val fulfillment: FulfillmentType? = null,
        val total: Money? = null,
        val placeLabel: String? = null,
        val itemCount: Int? = null
    ) : CheckoutSubmissionState
}

@Immutable
data class CheckoutUiState(
    val fulfillment: FulfillmentType = FulfillmentType.PICKUP,
    val recipientName: String = "",
    val recipientNameError: RecipientFieldError? = null,
    val contactDetails: String? = null,
    val pickupComment: String = "",
    val pickupPoints: List<CheckoutPickupPoint> = emptyList(),
    val selectedPickupPointId: String? = null,
    val pickupSheet: PickupPointSheetState = PickupPointSheetState(),
    val delivery: DeliveryAddressFormState = DeliveryAddressFormState(),
    val lines: List<CheckoutLineItem> = emptyList(),
    val summary: CheckoutSummary = CheckoutSummary(),
    val paymentStatus: CheckoutPaymentStatus = CheckoutPaymentStatus.PendingConfirmation,
    val priceReview: CheckoutPriceReviewState = CheckoutPriceReviewState.None,
    val submissionState: CheckoutSubmissionState = CheckoutSubmissionState.Idle,
    val canSubmit: Boolean = false
) : UiState

sealed interface CheckoutIntent : UiIntent {
    data class SelectFulfillment(val fulfillment: FulfillmentType) : CheckoutIntent

    data class UpdateRecipientName(val value: String) : CheckoutIntent

    data class UpdateComment(val value: String) : CheckoutIntent

    data object OpenPickupSheet : CheckoutIntent

    data object DismissPickupSheet : CheckoutIntent

    data class SelectPendingPickupPoint(val pointId: String) : CheckoutIntent

    data class ConfirmPickupPoint(val pointId: String) : CheckoutIntent

    data object RetryPickupPoints : CheckoutIntent

    data class UpdateDeliveryAddress(val value: String) : CheckoutIntent

    data class ToggleLeaveAtDoor(val leaveAtDoor: Boolean) : CheckoutIntent

    data class SelectDeliveryRate(val rateId: String) : CheckoutIntent

    data object RetryDeliveryRates : CheckoutIntent

    data object ReturnToCart : CheckoutIntent

    data object SubmitOrder : CheckoutIntent

    data object VerifyOrderResult : CheckoutIntent

    data object OpenConfirmedOrder : CheckoutIntent
}

internal enum class CheckoutBannerTone {
    INFO,
    WARNING,
    ERROR,
    SUCCESS
}

internal enum class CheckoutDockAction {
    SUBMIT,
    SUBMITTING,
    VERIFY_RESULT,
    RETURN_TO_CART,
    OPEN_ORDER
}

@Immutable
internal data class CheckoutDockState(
    val action: CheckoutDockAction,
    val enabled: Boolean,
    val showProgress: Boolean,
    val totalText: String?
)

internal fun mapPaymentStatus(readiness: CheckoutPaymentReadiness): CheckoutPaymentStatus = when (readiness) {
    CheckoutPaymentReadiness.Unavailable -> CheckoutPaymentStatus.Unavailable()
    is CheckoutPaymentReadiness.Available -> CheckoutPaymentStatus.Available(
        methodLabel = readiness.gateways.first().name,
        isUnpaidAllowed = false
    )
    is CheckoutPaymentReadiness.UnpaidAllowed -> CheckoutPaymentStatus.Available(
        methodLabel = readiness.label.orEmpty(),
        isUnpaidAllowed = true
    )
}

internal fun buildConfirmedSubmissionState(
    state: CheckoutUiState,
    flow: CheckoutFlowState?,
    orderId: String,
    orderNumber: String?
): CheckoutSubmissionState.Confirmed {
    val placeLabel = when (state.fulfillment) {
        FulfillmentType.PICKUP -> {
            val selected = selectedPickupPoint(state)
            if (selected != null) {
                listOfNotNull(
                    selected.name.trim().takeIf { it.isNotEmpty() },
                    selected.address?.trim()?.takeIf { it.isNotEmpty() }
                ).joinToString(" · ").takeIf { it.isNotEmpty() }
            } else {
                flow?.collectionPoints
                    ?.firstOrNull { it.id == flow.selectedDeliveryMethodId }
                    ?.let { point ->
                        listOfNotNull(
                            point.name.trim().takeIf { it.isNotEmpty() },
                            point.addressSummary?.trim()?.takeIf { it.isNotEmpty() }
                        ).joinToString(" · ").takeIf { it.isNotEmpty() }
                    }
            }
        }
        FulfillmentType.DELIVERY -> state.delivery.address.trim().takeIf { it.isNotEmpty() }
            ?: flow?.shippingAddressSummary?.trim()?.takeIf { it.isNotEmpty() }
    }
    val itemCount = totalItemCount(state.lines).takeIf { it > 0 }
        ?: flow?.snapshot?.totalQuantity?.takeIf { it > 0 }
    return CheckoutSubmissionState.Confirmed(
        orderNumber = orderNumber?.trim()?.takeIf { it.isNotEmpty() },
        orderId = orderId.trim().takeIf { it.isNotEmpty() },
        fulfillment = state.fulfillment,
        total = state.summary.total ?: flow?.snapshot?.totalPrice,
        placeLabel = placeLabel,
        itemCount = itemCount
    )
}
