package ru.oneklass.products.feature.cart.impl.domain.usecase

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationBlocker
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationPreparation
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationRequest
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentReadiness
import ru.oneklass.products.feature.cart.api.domain.model.PreparedCheckoutConfirmation
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutConfirmationHandler
import ru.oneklass.products.feature.cart.api.domain.usecase.PrepareCheckoutConfirmationUseCase

internal class PrepareCheckoutConfirmationUseCaseImpl(private val session: SessionReader) :
    PrepareCheckoutConfirmationUseCase {

    override suspend operator fun invoke(
        origin: AccessScope?,
        request: CheckoutConfirmationRequest
    ): CheckoutConfirmationPreparation {
        currentCoroutineContext().ensureActive()
        val sessionValid = origin != null &&
            origin.role == UserRole.CUSTOMER &&
            origin.activeStoreId != null &&
            session.isCurrent(origin)
        val flow = request.flowState
        val draftMatchesScope = sessionValid &&
            flow != null &&
            flow.snapshot.hasActiveCheckout &&
            flow.scope.userId == origin.userId &&
            flow.scope.storeId == origin.activeStoreId

        return when {
            !sessionValid -> CheckoutConfirmationPreparation.Blocked(
                listOf(CheckoutConfirmationBlocker.SessionUnavailable)
            )
            flow == null || !draftMatchesScope -> CheckoutConfirmationPreparation.Blocked(
                listOf(CheckoutConfirmationBlocker.DraftUnavailable)
            )
            else -> validateLoadedFlow(flow, request)
        }
    }

    private fun validateLoadedFlow(
        flow: CheckoutFlowState,
        request: CheckoutConfirmationRequest
    ): CheckoutConfirmationPreparation {
        val blockers = ArrayList<CheckoutConfirmationBlocker>()

        if (flow.snapshot.lines.isEmpty()) {
            blockers += CheckoutConfirmationBlocker.EmptyCart
        }
        if (flow.requiresPriceReview) {
            blockers += CheckoutConfirmationBlocker.PriceChanged
        }
        if (flow.hasBlockingLineIssues) {
            blockers += CheckoutConfirmationBlocker.AvailabilityIssue
        }
        val recipientName = request.recipientName.trim()
        if (recipientName.isEmpty()) {
            blockers += CheckoutConfirmationBlocker.RecipientNameRequired
        }

        val confirmedMethodId = validateFulfillment(flow, request, blockers)

        val paymentCheck = when (val readiness = flow.paymentReadiness) {
            CheckoutPaymentReadiness.Unavailable -> {
                blockers += CheckoutConfirmationBlocker.PaymentUnavailable
                null
            }
            is CheckoutPaymentReadiness.Available -> readiness.gateways.first().id to false
            is CheckoutPaymentReadiness.UnpaidAllowed -> null to true
        }

        return if (blockers.isNotEmpty() || confirmedMethodId == null || paymentCheck == null) {
            CheckoutConfirmationPreparation.Blocked(blockers)
        } else {
            val (paymentGatewayId, allowUnpaid) = paymentCheck
            CheckoutConfirmationPreparation.Ready(
                PreparedCheckoutConfirmation(
                    scope = flow.scope,
                    fulfillment = request.fulfillment,
                    deliveryMethodId = confirmedMethodId,
                    recipientName = recipientName,
                    deliveryAddress = request.deliveryAddress.trim().takeIf {
                        request.fulfillment == FulfillmentType.DELIVERY && it.isNotEmpty()
                    },
                    customerNote = request.customerNote.trim().takeIf { it.isNotEmpty() },
                    totalPrice = flow.snapshot.totalPrice,
                    paymentGatewayId = paymentGatewayId,
                    allowUnpaid = allowUnpaid
                )
            )
        }
    }

    private fun validateFulfillment(
        flow: CheckoutFlowState,
        request: CheckoutConfirmationRequest,
        blockers: MutableList<CheckoutConfirmationBlocker>
    ): String? = when (request.fulfillment) {
        FulfillmentType.PICKUP -> validatePickup(flow, request.selectedPickupPointId, blockers)
        FulfillmentType.DELIVERY -> validateDelivery(
            flow = flow,
            deliveryAddress = request.deliveryAddress,
            selectedShippingRateId = request.selectedShippingRateId,
            blockers = blockers
        )
    }

    private fun validatePickup(
        flow: CheckoutFlowState,
        selectedPickupPointId: String?,
        blockers: MutableList<CheckoutConfirmationBlocker>
    ): String? {
        val normalizedId = selectedPickupPointId?.trim()?.takeIf { it.isNotEmpty() }
        val confirmedOnServer = normalizedId != null &&
            flow.collectionPoints.any { it.id == normalizedId } &&
            flow.selectedDeliveryMethodId == normalizedId
        return when {
            flow.collectionPoints.isEmpty() -> {
                blockers += CheckoutConfirmationBlocker.PickupPointsUnavailable
                null
            }
            !confirmedOnServer -> {
                blockers += CheckoutConfirmationBlocker.PickupPointRequired
                null
            }
            else -> normalizedId
        }
    }

    private fun validateDelivery(
        flow: CheckoutFlowState,
        deliveryAddress: String,
        selectedShippingRateId: String?,
        blockers: MutableList<CheckoutConfirmationBlocker>
    ): String? {
        val addressValid = deliveryAddress.trim().isNotEmpty()
        if (!addressValid) {
            blockers += CheckoutConfirmationBlocker.DeliveryAddressRequired
        }
        val normalizedId = selectedShippingRateId?.trim()?.takeIf { it.isNotEmpty() }
        val confirmedOnServer = normalizedId != null &&
            flow.shippingRates.any { it.id == normalizedId } &&
            flow.selectedDeliveryMethodId == normalizedId
        return when {
            flow.shippingRates.isEmpty() -> {
                blockers += CheckoutConfirmationBlocker.DeliveryUnavailable
                null
            }
            !confirmedOnServer -> {
                blockers += CheckoutConfirmationBlocker.ShippingRateRequired
                null
            }
            else -> normalizedId.takeIf { addressValid }
        }
    }
}

/**
 * Безопасная заглушка: никогда не вызывает `checkoutComplete` и не создаёт заказ автоматически.
 */
class DeferredCheckoutConfirmationHandler : CheckoutConfirmationHandler {
    override suspend fun confirm(
        origin: AccessScope,
        confirmation: PreparedCheckoutConfirmation
    ): CheckoutConfirmationResult = if (!confirmation.allowUnpaid && confirmation.paymentGatewayId.isNullOrBlank()) {
        CheckoutConfirmationResult.BlockedPaymentUnavailable()
    } else {
        CheckoutConfirmationResult.DeferredForWave3()
    }
}
