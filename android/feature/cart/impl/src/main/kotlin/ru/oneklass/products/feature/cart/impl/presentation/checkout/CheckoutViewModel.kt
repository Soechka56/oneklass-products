package ru.oneklass.products.feature.cart.impl.presentation.checkout

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.mvi.MviViewModel
import ru.oneklass.products.core.common.mvi.UiEffect
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutAddressInput
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutOrderRecoveryResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentReadiness
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutRepository

/** Одноразовые навигационные эффекты экрана оформления заказа (C3). */
sealed interface CheckoutEffect : UiEffect {
    data object ReturnToCart : CheckoutEffect

    data class OpenConfirmedOrder(val orderId: String) : CheckoutEffect
}

/**
 * MVI ViewModel доступной части экрана оформления заказа (C3).
 *
 * Связывает [CheckoutScreen] с [CheckoutRepository]:
 * - загружает реальные точки самовывоза, тарифы доставки и статус платёжных шлюзов;
 * - обновляет адрес доставки, способ получения и комментарий на сервере Saleor;
 * - честно блокирует отправку заказа при отсутствии платёжного шлюза (`PaymentUnavailable`);
 * - поддерживает `UC-02` сверку результата (`VerifyOrderResult`) без повторного создания заказа.
 */
class CheckoutViewModel(
    private val session: SessionReader,
    private val checkoutRepository: CheckoutRepository,
    analytics: AnalyticsTracker,
    private val defaultCity: String = DEFAULT_CITY,
    private val defaultPostalCode: String = DEFAULT_POSTAL_CODE,
    private val defaultCountryCode: String = DEFAULT_COUNTRY_CODE
) : MviViewModel<CheckoutUiState, CheckoutIntent, CheckoutEffect>(
    initialState = CheckoutUiState(),
    screen = AnalyticsScreen("cart_checkout"),
    analyticsTracker = analytics
) {
    private var activeJob: Job? = null
    private var confirmedOrderId: String? = null

    init {
        viewModelScope.launch {
            session.access.collect { scope ->
                activeJob?.cancel()
                confirmedOrderId = null
                if (scope == null || scope.role != UserRole.CUSTOMER || scope.activeStoreId == null) {
                    reduce { CheckoutUiState() }
                } else {
                    loadFlow(scope)
                }
            }
        }
    }

    override fun onIntent(intent: CheckoutIntent) {
        when (intent) {
            is CheckoutIntent.SelectFulfillment -> reduce { it.copy(fulfillment = intent.fulfillment) }
            is CheckoutIntent.UpdateRecipientName -> reduce {
                it.copy(
                    recipientName = intent.value,
                    recipientNameError = if (intent.value.isBlank()) RecipientFieldError.NAME_REQUIRED else null
                )
            }
            is CheckoutIntent.UpdateComment -> updateComment(intent.value)
            CheckoutIntent.ReturnToCart -> viewModelScope.launch { emitEffect(CheckoutEffect.ReturnToCart) }
            CheckoutIntent.SubmitOrder -> handleSubmitAttempt()
            CheckoutIntent.VerifyOrderResult -> verifySubmittedOrder()
            CheckoutIntent.OpenConfirmedOrder -> confirmedOrderId?.let { id ->
                viewModelScope.launch { emitEffect(CheckoutEffect.OpenConfirmedOrder(id)) }
            }
            else -> handleFulfillmentIntent(intent)
        }
    }

    private fun handleFulfillmentIntent(intent: CheckoutIntent) {
        when (intent) {
            CheckoutIntent.OpenPickupSheet -> reduce {
                it.copy(
                    pickupSheet = PickupPointSheetState(
                        isVisible = true,
                        points = it.pickupPoints,
                        selectedPointId = it.selectedPickupPointId,
                        pendingPointId = it.selectedPickupPointId,
                        isEditable = isCheckoutEditable(it)
                    )
                )
            }
            CheckoutIntent.DismissPickupSheet -> reduce {
                it.copy(pickupSheet = it.pickupSheet.copy(isVisible = false))
            }
            is CheckoutIntent.SelectPendingPickupPoint -> reduce {
                it.copy(pickupSheet = it.pickupSheet.copy(pendingPointId = intent.pointId))
            }
            is CheckoutIntent.ConfirmPickupPoint -> selectDeliveryMethod(intent.pointId, closeSheet = true)
            CheckoutIntent.RetryPickupPoints -> reloadCurrentFlow()
            is CheckoutIntent.UpdateDeliveryAddress -> updateDeliveryAddress(intent.value)
            is CheckoutIntent.ToggleLeaveAtDoor -> reduce {
                it.copy(delivery = it.delivery.copy(leaveAtDoor = intent.leaveAtDoor))
            }
            is CheckoutIntent.SelectDeliveryRate -> selectDeliveryMethod(intent.rateId, closeSheet = false)
            CheckoutIntent.RetryDeliveryRates -> submitDeliveryAddress()
            else -> Unit
        }
    }

    private fun reloadCurrentFlow() {
        val origin = session.access.value ?: return
        loadFlow(origin)
    }

    private fun loadFlow(origin: AccessScope) {
        activeJob?.cancel()
        reduce { it.copy(pickupSheet = it.pickupSheet.copy(isLoading = true, errorMessage = null)) }
        activeJob = viewModelScope.launch {
            val result = checkoutRepository.loadCheckoutFlow()
            if (session.isCurrent(origin)) {
                result.fold(
                    onSuccess = ::applyFlowState,
                    onFailure = { error ->
                        reduce {
                            it.copy(
                                pickupSheet = it.pickupSheet.copy(isLoading = false, errorMessage = error.message),
                                delivery = it.delivery.copy(
                                    ratesState = CheckoutDeliveryRatesState.Error(error.message)
                                )
                            )
                        }
                    }
                )
            }
        }
    }

    private fun updateDeliveryAddress(address: String) {
        val error = if (address.isBlank()) DeliveryFieldError.ADDRESS_REQUIRED else null
        reduce {
            it.copy(
                delivery = it.delivery.copy(
                    address = address,
                    addressError = error,
                    ratesState = if (address.isBlank()) {
                        CheckoutDeliveryRatesState.AwaitingAddress
                    } else {
                        it.delivery.ratesState
                    }
                )
            )
        }
        if (address.isNotBlank()) {
            submitDeliveryAddress()
        }
    }

    private fun submitDeliveryAddress() {
        val origin = session.access.value ?: return
        val street = state.value.delivery.address.trim()
        if (street.isEmpty()) return

        activeJob?.cancel()
        reduce { it.copy(delivery = it.delivery.copy(ratesState = CheckoutDeliveryRatesState.Checking)) }
        activeJob = viewModelScope.launch {
            val addressInput = CheckoutAddressInput(
                streetAddress1 = street,
                city = defaultCity,
                postalCode = defaultPostalCode,
                countryCode = defaultCountryCode
            )
            val result = checkoutRepository.updateShippingAddress(addressInput)
            if (session.isCurrent(origin)) {
                result.fold(
                    onSuccess = ::applyFlowState,
                    onFailure = { error ->
                        reduce {
                            it.copy(
                                delivery = it.delivery.copy(
                                    ratesState = CheckoutDeliveryRatesState.Error(error.message)
                                )
                            )
                        }
                    }
                )
            }
        }
    }

    private fun selectDeliveryMethod(methodId: String, closeSheet: Boolean) {
        val origin = session.access.value ?: return
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            val result = checkoutRepository.selectDeliveryMethod(methodId)
            if (session.isCurrent(origin)) {
                result.fold(
                    onSuccess = { flow ->
                        applyFlowState(flow)
                        if (closeSheet) {
                            reduce { it.copy(pickupSheet = it.pickupSheet.copy(isVisible = false)) }
                        }
                    },
                    onFailure = { error ->
                        reduce {
                            it.copy(
                                pickupSheet = it.pickupSheet.copy(errorMessage = error.message),
                                delivery = it.delivery.copy(localError = error.message)
                            )
                        }
                    }
                )
            }
        }
    }

    private fun updateComment(note: String) {
        reduce { current ->
            if (current.fulfillment == FulfillmentType.PICKUP) {
                current.copy(pickupComment = note)
            } else {
                current.copy(delivery = current.delivery.copy(comment = note))
            }
        }
        val origin = session.access.value ?: return
        viewModelScope.launch {
            checkoutRepository.updateCustomerNote(note)
            if (!session.isCurrent(origin)) {
                reduce { CheckoutUiState() }
            }
        }
    }

    private fun handleSubmitAttempt() {
        val current = state.value
        if (current.paymentStatus is CheckoutPaymentStatus.Unavailable) {
            // При отсутствии платёжного шлюза на стенде честно фиксируем блокер и не вызываем checkoutComplete.
            reduce {
                it.copy(
                    submissionState = CheckoutSubmissionState.PaymentUnavailable(
                        reason = current.paymentStatus.reason
                    ),
                    canSubmit = false
                )
            }
        }
    }

    private fun verifySubmittedOrder() {
        val origin = session.access.value ?: return
        reduce { it.copy(submissionState = CheckoutSubmissionState.VerifyingResult(isChecking = true)) }
        viewModelScope.launch {
            val result = checkoutRepository.verifySubmittedOrder()
            if (session.isCurrent(origin)) {
                result.fold(
                    onSuccess = ::applyRecoveryResult,
                    onFailure = { error ->
                        reduce {
                            it.copy(
                                submissionState = CheckoutSubmissionState.VerifyingResult(
                                    isChecking = false,
                                    message = error.message
                                )
                            )
                        }
                    }
                )
            }
        }
    }

    private fun applyRecoveryResult(recovery: CheckoutOrderRecoveryResult) {
        when (recovery) {
            is CheckoutOrderRecoveryResult.OrderConfirmed -> {
                confirmedOrderId = recovery.orderId
                reduce {
                    it.copy(
                        submissionState = CheckoutSubmissionState.Confirmed(orderNumber = recovery.orderNumber),
                        canSubmit = false
                    )
                }
            }
            is CheckoutOrderRecoveryResult.DraftStillActive -> applyFlowState(recovery.flowState)
            CheckoutOrderRecoveryResult.NotFound -> reduce {
                it.copy(submissionState = CheckoutSubmissionState.VerifyingResult(isChecking = false))
            }
        }
    }

    private fun applyFlowState(flow: CheckoutFlowState) {
        val uiPoints = flow.collectionPoints.map { point ->
            CheckoutPickupPoint(id = point.id, name = point.name, address = point.addressSummary)
        }
        val uiRates = flow.shippingRates.map { rate ->
            CheckoutDeliveryRate(id = rate.id, name = rate.name, price = rate.price)
        }
        val uiLines = flow.snapshot.lines.map { line ->
            CheckoutLineItem(
                lineId = line.lineId,
                title = line.productName,
                quantity = line.quantity,
                variantName = line.variantName.takeIf { it.isNotBlank() },
                totalPrice = line.totalPrice,
                isUnavailable = line.isUnavailable,
                priceChanged = line.hasPriceChange
            )
        }
        val paymentStatus = when (val readiness = flow.paymentReadiness) {
            CheckoutPaymentReadiness.Unavailable -> CheckoutPaymentStatus.Unavailable()
            is CheckoutPaymentReadiness.Available -> CheckoutPaymentStatus.Available(readiness.gateways.first().name)
        }
        val submissionState = if (paymentStatus is CheckoutPaymentStatus.Unavailable) {
            CheckoutSubmissionState.PaymentUnavailable()
        } else {
            CheckoutSubmissionState.Idle
        }
        val selectedPickupId = flow.selectedDeliveryMethodId?.takeIf { id -> uiPoints.any { it.id == id } }
        val selectedRateId = flow.selectedDeliveryMethodId?.takeIf { id -> uiRates.any { it.id == id } }
        val ratesState = when {
            uiRates.isNotEmpty() -> CheckoutDeliveryRatesState.Loaded(uiRates)
            flow.shippingAddressSummary != null -> CheckoutDeliveryRatesState.Empty
            else -> CheckoutDeliveryRatesState.AwaitingAddress
        }

        reduce { current ->
            current.copy(
                fulfillment = flow.activeFulfillment,
                pickupPoints = uiPoints,
                selectedPickupPointId = selectedPickupId,
                pickupSheet = current.pickupSheet.copy(
                    points = uiPoints,
                    selectedPointId = selectedPickupId,
                    isLoading = false,
                    errorMessage = null
                ),
                delivery = current.delivery.copy(
                    address = current.delivery.address.ifBlank { flow.shippingAddressSummary.orEmpty() },
                    ratesState = ratesState,
                    selectedRateId = selectedRateId,
                    localError = null
                ),
                lines = uiLines,
                summary = CheckoutSummary(
                    subtotal = flow.snapshot.subtotalPrice,
                    discount = flow.discountAmount,
                    deliveryPrice = flow.snapshot.shippingPrice,
                    total = flow.snapshot.totalPrice
                ),
                paymentStatus = paymentStatus,
                priceReview = if (flow.requiresPriceReview) {
                    CheckoutPriceReviewState.Required()
                } else {
                    CheckoutPriceReviewState.None
                },
                submissionState = submissionState,
                canSubmit = paymentStatus is CheckoutPaymentStatus.Available &&
                    !flow.hasBlockingLineIssues &&
                    !flow.requiresPriceReview
            )
        }
    }

    companion object {
        private const val DEFAULT_CITY: String = "Kazan"
        private const val DEFAULT_POSTAL_CODE: String = "420000"
        private const val DEFAULT_COUNTRY_CODE: String = "RU"
    }
}
