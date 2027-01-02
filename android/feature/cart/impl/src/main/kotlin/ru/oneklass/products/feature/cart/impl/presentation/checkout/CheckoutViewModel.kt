package ru.oneklass.products.feature.cart.impl.presentation.checkout

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.mvi.MviViewModel
import ru.oneklass.products.core.common.mvi.UiEffect
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationBlocker
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationPreparation
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationRequest
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutOrderRecoveryResult
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutConfirmationHandler
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutRepository
import ru.oneklass.products.feature.cart.api.domain.usecase.PrepareCheckoutConfirmationUseCase
import ru.oneklass.products.feature.cart.impl.domain.usecase.CompleteCheckoutUseCaseImpl
import ru.oneklass.products.feature.cart.impl.domain.usecase.PrepareCheckoutConfirmationUseCaseImpl
import ru.oneklass.products.feature.cart.impl.domain.usecase.SaleorCheckoutConfirmationHandler

/** Одноразовые навигационные эффекты экрана оформления заказа. */
sealed interface CheckoutEffect : UiEffect {
    data object ReturnToCart : CheckoutEffect

    data class OpenConfirmedOrder(val orderId: String) : CheckoutEffect
}

/**
 * MVI ViewModel экрана оформления и завершения заказа Saleor.
 *
 * Загружает реальные точки самовывоза, тарифы доставки и статус оплаты (шлюзы либо подтверждённый
 * сервером режим без онлайн-оплаты), сохраняет пользовательский выбор вкладки способа получения,
 * выполняет debounced-обновление адреса и комментария, показывает изменения цены/наличия до
 * подтверждения, делегирует подготовку и финализацию в [PrepareCheckoutConfirmationUseCase] +
 * [CheckoutConfirmationHandler] и поддерживает `UC-02` сверку `VerifyOrderResult`.
 */
class CheckoutViewModel(
    private val session: SessionReader,
    private val checkoutRepository: CheckoutRepository,
    analytics: AnalyticsTracker,
    private val defaultCity: String = DEFAULT_CITY,
    private val defaultPostalCode: String = DEFAULT_POSTAL_CODE,
    private val defaultCountryCode: String = DEFAULT_COUNTRY_CODE,
    private val prepareCheckoutConfirmation: PrepareCheckoutConfirmationUseCase =
        PrepareCheckoutConfirmationUseCaseImpl(session),
    private val confirmationHandler: CheckoutConfirmationHandler =
        SaleorCheckoutConfirmationHandler(CompleteCheckoutUseCaseImpl(session, checkoutRepository)),
    private val addressDebounceMs: Long = DEFAULT_ADDRESS_DEBOUNCE_MS,
    private val commentDebounceMs: Long = DEFAULT_COMMENT_DEBOUNCE_MS
) : MviViewModel<CheckoutUiState, CheckoutIntent, CheckoutEffect>(
    initialState = CheckoutUiState(),
    screen = AnalyticsScreen("cart_checkout"),
    analyticsTracker = analytics
) {
    private var flowJob: Job? = null
    private var addressJob: Job? = null
    private var commentJob: Job? = null
    private var submitJob: Job? = null
    private var isSubmitting: Boolean = false
    private var confirmedOrderId: String? = null
    private var latestFlowState: CheckoutFlowState? = null
    private var appliedScope: AccessScope? = null
    private var userSelectedFulfillment: FulfillmentType? = null
    private var serverDefaultCountryCode: String? = null

    init {
        viewModelScope.launch {
            session.access.collect { scope ->
                val scopeChanged = appliedScope != null && appliedScope != scope
                appliedScope = scope
                flowJob?.cancel()
                addressJob?.cancel()
                commentJob?.cancel()
                submitJob?.cancel()
                isSubmitting = false
                confirmedOrderId = null
                latestFlowState = null
                if (scopeChanged || scope == null) {
                    userSelectedFulfillment = null
                }
                serverDefaultCountryCode = null
                val initialFulfillment = userSelectedFulfillment ?: FulfillmentType.PICKUP
                reduce { CheckoutUiState(fulfillment = initialFulfillment) }
                if (scope != null && scope.role == UserRole.CUSTOMER && scope.activeStoreId != null) {
                    loadFlow(scope)
                }
            }
        }
    }

    override fun onIntent(intent: CheckoutIntent) {
        when (intent) {
            is CheckoutIntent.SelectFulfillment -> selectFulfillment(intent.fulfillment)
            is CheckoutIntent.UpdateRecipientName -> reduce { current ->
                val clearedSubmission = if (current.submissionState is CheckoutSubmissionState.Failed) {
                    CheckoutSubmissionState.Idle
                } else {
                    current.submissionState
                }
                val updated = current.copy(
                    recipientName = intent.value,
                    recipientNameError = if (intent.value.isBlank()) RecipientFieldError.NAME_REQUIRED else null,
                    submissionState = clearedSubmission
                )
                updated.copy(canSubmit = computeCanSubmit(updated))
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
            is CheckoutIntent.ConfirmPickupPoint -> {
                userSelectedFulfillment = FulfillmentType.PICKUP
                addressJob?.cancel()
                selectDeliveryMethod(methodId = intent.pointId, forPickup = true, closeSheet = true)
            }
            CheckoutIntent.RetryPickupPoints -> session.access.value?.let(::loadFlow)
            is CheckoutIntent.UpdateDeliveryAddress -> updateDeliveryAddress(intent.value)
            is CheckoutIntent.ToggleLeaveAtDoor -> reduce {
                it.copy(delivery = it.delivery.copy(leaveAtDoor = intent.leaveAtDoor))
            }
            is CheckoutIntent.SelectDeliveryRate -> {
                userSelectedFulfillment = FulfillmentType.DELIVERY
                selectDeliveryMethod(methodId = intent.rateId, forPickup = false, closeSheet = false)
            }
            CheckoutIntent.RetryDeliveryRates -> scheduleDeliveryAddressUpdate(immediate = true)
            else -> Unit
        }
    }

    private fun selectFulfillment(target: FulfillmentType) {
        userSelectedFulfillment = target
        val hadSelectedShippingRate = state.value.delivery.selectedRateId != null
        reduce { current ->
            val updated = current.copy(fulfillment = target)
            updated.copy(canSubmit = computeCanSubmit(updated))
        }
        if (target == FulfillmentType.PICKUP && hadSelectedShippingRate) {
            // Сбрасываем выбранный тариф доставки на сервере, чтобы пересчитать итог без стоимости доставки.
            addressJob?.cancel()
            selectDeliveryMethod(methodId = null, forPickup = true, closeSheet = false)
        }
    }

    private fun loadFlow(origin: AccessScope, preservedFailure: CheckoutSubmissionState.Failed? = null) {
        flowJob?.cancel()
        reduce { it.copy(pickupSheet = it.pickupSheet.copy(isLoading = true, errorMessage = null)) }
        flowJob = viewModelScope.launch {
            val result = checkoutRepository.loadCheckoutFlow()
            if (session.isCurrent(origin)) {
                result.fold(
                    onSuccess = { flow -> applyFlowState(flow, preservedFailure) },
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
        addressJob?.cancel()
        val trimmed = address.trim()
        val error = if (trimmed.isEmpty()) DeliveryFieldError.ADDRESS_REQUIRED else null
        reduce { current ->
            current.copy(
                delivery = current.delivery.copy(
                    address = address,
                    addressError = error,
                    selectedRateId = null,
                    localError = null,
                    ratesState = if (trimmed.isEmpty()) {
                        CheckoutDeliveryRatesState.AwaitingAddress
                    } else {
                        CheckoutDeliveryRatesState.Checking
                    }
                ),
                summary = current.summary.copy(deliveryPrice = null),
                canSubmit = false
            )
        }
        if (trimmed.isNotEmpty()) {
            scheduleDeliveryAddressUpdate(immediate = false)
        }
    }

    private fun scheduleDeliveryAddressUpdate(immediate: Boolean) {
        val origin = session.access.value ?: return
        val rawAddress = state.value.delivery.address.trim()
        if (rawAddress.isEmpty()) {
            reduce { current ->
                current.copy(
                    delivery = current.delivery.copy(
                        addressError = DeliveryFieldError.ADDRESS_REQUIRED,
                        selectedRateId = null,
                        ratesState = CheckoutDeliveryRatesState.AwaitingAddress
                    ),
                    summary = current.summary.copy(deliveryPrice = null),
                    canSubmit = false
                )
            }
            return
        }

        addressJob?.cancel()
        if (immediate) {
            reduce { current ->
                current.copy(
                    delivery = current.delivery.copy(
                        selectedRateId = null,
                        localError = null,
                        ratesState = CheckoutDeliveryRatesState.Checking
                    ),
                    summary = current.summary.copy(deliveryPrice = null),
                    canSubmit = false
                )
            }
        }
        addressJob = viewModelScope.launch {
            if (!immediate && addressDebounceMs > 0L) {
                delay(addressDebounceMs)
            }
            if (!session.isCurrent(origin)) return@launch
            val current = state.value
            val addressInput = parseCheckoutAddressInput(
                rawAddress = current.delivery.address,
                recipientName = current.recipientName,
                defaultCity = defaultCity,
                defaultPostalCode = defaultPostalCode,
                defaultCountryCode = serverDefaultCountryCode,
                fallbackCountryCode = defaultCountryCode
            )
            val result = checkoutRepository.updateShippingAddress(addressInput)
            if (session.isCurrent(origin)) {
                result.fold(
                    onSuccess = ::applyFlowState,
                    onFailure = { error ->
                        reduce { state ->
                            state.copy(
                                delivery = state.delivery.copy(
                                    selectedRateId = null,
                                    localError = null,
                                    ratesState = CheckoutDeliveryRatesState.Error(error.message)
                                ),
                                summary = state.summary.copy(deliveryPrice = null),
                                canSubmit = false
                            )
                        }
                    }
                )
            }
        }
    }

    private fun selectDeliveryMethod(methodId: String?, forPickup: Boolean, closeSheet: Boolean) {
        val origin = session.access.value ?: return
        flowJob?.cancel()
        flowJob = viewModelScope.launch {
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
                        val methodNotApplicable = isDeliveryMethodNotApplicableError(error)
                        reduce { current ->
                            if (forPickup) {
                                current.copy(
                                    selectedPickupPointId = if (methodNotApplicable) {
                                        null
                                    } else {
                                        current.selectedPickupPointId
                                    },
                                    pickupSheet = current.pickupSheet.copy(
                                        isLoading = false,
                                        errorMessage = error.message
                                    ),
                                    canSubmit = if (methodNotApplicable) false else current.canSubmit
                                )
                            } else {
                                current.copy(
                                    delivery = current.delivery.copy(
                                        selectedRateId = null,
                                        ratesState = if (methodNotApplicable) {
                                            CheckoutDeliveryRatesState.Error(error.message)
                                        } else {
                                            current.delivery.ratesState
                                        },
                                        localError = if (methodNotApplicable) null else error.message
                                    ),
                                    summary = current.summary.copy(deliveryPrice = null),
                                    canSubmit = false
                                )
                            }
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
        commentJob?.cancel()
        commentJob = viewModelScope.launch {
            if (commentDebounceMs > 0L) {
                delay(commentDebounceMs)
            }
            if (!session.isCurrent(origin)) return@launch
            checkoutRepository.updateCustomerNote(note)
        }
    }

    private fun handleSubmitAttempt() {
        val current = state.value
        val alreadyBusy = isSubmitting ||
            current.submissionState is CheckoutSubmissionState.Submitting ||
            current.submissionState is CheckoutSubmissionState.ConfirmationRequired ||
            current.submissionState is CheckoutSubmissionState.VerifyingResult ||
            current.submissionState is CheckoutSubmissionState.Confirmed
        if (alreadyBusy) return
        val origin = session.access.value ?: return

        isSubmitting = true
        submitJob?.cancel()
        submitJob = viewModelScope.launch {
            try {
                val snapshotState = state.value
                val note = if (snapshotState.fulfillment == FulfillmentType.PICKUP) {
                    snapshotState.pickupComment
                } else {
                    snapshotState.delivery.comment
                }
                val request = CheckoutConfirmationRequest(
                    flowState = latestFlowState,
                    fulfillment = snapshotState.fulfillment,
                    recipientName = snapshotState.recipientName,
                    selectedPickupPointId = snapshotState.selectedPickupPointId,
                    deliveryAddress = snapshotState.delivery.address,
                    selectedShippingRateId = snapshotState.delivery.selectedRateId,
                    customerNote = note
                )
                when (val preparation = prepareCheckoutConfirmation(origin, request)) {
                    is CheckoutConfirmationPreparation.Blocked -> {
                        if (session.isCurrent(origin)) applyConfirmationBlockers(preparation.blockers)
                    }
                    is CheckoutConfirmationPreparation.Ready -> {
                        if (!session.isCurrent(origin)) return@launch
                        reduce { it.copy(submissionState = CheckoutSubmissionState.Submitting, canSubmit = false) }
                        val result = confirmationHandler.confirm(origin, preparation.confirmation)
                        if (session.isCurrent(origin)) applyConfirmationResult(origin, result)
                    }
                }
            } finally {
                isSubmitting = false
            }
        }
    }

    private fun applyConfirmationBlockers(blockers: List<CheckoutConfirmationBlocker>) {
        reduce { current ->
            val nameError = if (CheckoutConfirmationBlocker.RecipientNameRequired in blockers) {
                RecipientFieldError.NAME_REQUIRED
            } else {
                current.recipientNameError
            }
            val addressError = if (CheckoutConfirmationBlocker.DeliveryAddressRequired in blockers) {
                DeliveryFieldError.ADDRESS_REQUIRED
            } else {
                current.delivery.addressError
            }
            val reviewNeeded = CheckoutConfirmationBlocker.PriceChanged in blockers ||
                CheckoutConfirmationBlocker.AvailabilityIssue in blockers
            val priceReview = if (reviewNeeded) CheckoutPriceReviewState.Required() else current.priceReview
            val paymentUnavailable = CheckoutConfirmationBlocker.PaymentUnavailable in blockers
            val submissionState = if (paymentUnavailable) {
                val reason = (current.paymentStatus as? CheckoutPaymentStatus.Unavailable)?.reason
                CheckoutSubmissionState.PaymentUnavailable(reason = reason)
            } else {
                current.submissionState
            }
            val ratesState = if (
                CheckoutConfirmationBlocker.DeliveryUnavailable in blockers &&
                current.delivery.ratesState !is CheckoutDeliveryRatesState.Error
            ) {
                CheckoutDeliveryRatesState.Empty
            } else {
                current.delivery.ratesState
            }
            current.copy(
                recipientNameError = nameError,
                delivery = current.delivery.copy(addressError = addressError, ratesState = ratesState),
                priceReview = priceReview,
                submissionState = submissionState,
                canSubmit = false
            )
        }
    }

    private fun applyConfirmationResult(origin: AccessScope, result: CheckoutConfirmationResult) {
        when (result) {
            is CheckoutConfirmationResult.BlockedPaymentUnavailable -> reduce {
                it.copy(
                    submissionState = CheckoutSubmissionState.PaymentUnavailable(reason = result.reason),
                    canSubmit = false
                )
            }
            is CheckoutConfirmationResult.DeferredForWave3 -> reduce {
                it.copy(
                    submissionState = CheckoutSubmissionState.Deferred(reason = result.reason),
                    canSubmit = false
                )
            }
            is CheckoutConfirmationResult.ConfirmationRequired -> {
                confirmedOrderId = null
                reduce {
                    it.copy(
                        submissionState = CheckoutSubmissionState.ConfirmationRequired(
                            orderNumber = result.orderNumber
                        ),
                        canSubmit = false
                    )
                }
            }
            is CheckoutConfirmationResult.Confirmed -> {
                confirmedOrderId = result.orderId
                reduce { current ->
                    current.copy(
                        submissionState = buildConfirmedSubmissionState(
                            state = current,
                            flow = latestFlowState,
                            orderId = result.orderId,
                            orderNumber = result.orderNumber
                        ),
                        pickupSheet = current.pickupSheet.copy(isVisible = false),
                        canSubmit = false
                    )
                }
            }
            is CheckoutConfirmationResult.VerificationRequired -> reduce {
                it.copy(
                    submissionState = CheckoutSubmissionState.VerifyingResult(
                        isChecking = false,
                        message = result.message
                    ),
                    canSubmit = false
                )
            }
            is CheckoutConfirmationResult.Failed -> {
                val failedState = CheckoutSubmissionState.Failed(
                    message = result.message,
                    reason = result.reason
                )
                reduce { current ->
                    val updated = current.copy(submissionState = failedState)
                    updated.copy(canSubmit = computeCanSubmit(updated))
                }
                if (result.requiresRefresh) {
                    loadFlow(origin = origin, preservedFailure = failedState)
                }
            }
        }
    }

    private fun verifySubmittedOrder() {
        val checking = (state.value.submissionState as? CheckoutSubmissionState.VerifyingResult)?.isChecking == true
        if (checking) return
        val origin = session.access.value ?: return
        reduce { it.copy(submissionState = CheckoutSubmissionState.VerifyingResult(isChecking = true)) }
        submitJob?.cancel()
        submitJob = viewModelScope.launch {
            val result = checkoutRepository.verifySubmittedOrder()
            if (session.isCurrent(origin)) {
                result.fold(
                    onSuccess = { recovery ->
                        when (recovery) {
                            is CheckoutOrderRecoveryResult.OrderConfirmed -> {
                                confirmedOrderId = recovery.orderId
                                reduce { current ->
                                    current.copy(
                                        submissionState = buildConfirmedSubmissionState(
                                            state = current,
                                            flow = latestFlowState,
                                            orderId = recovery.orderId,
                                            orderNumber = recovery.orderNumber
                                        ),
                                        pickupSheet = current.pickupSheet.copy(isVisible = false),
                                        canSubmit = false
                                    )
                                }
                            }
                            is CheckoutOrderRecoveryResult.DraftStillActive -> applyFlowState(recovery.flowState)
                            CheckoutOrderRecoveryResult.NotFound -> reduce {
                                it.copy(submissionState = CheckoutSubmissionState.VerifyingResult(isChecking = false))
                            }
                        }
                    },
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

    private fun applyFlowState(flow: CheckoutFlowState, preservedFailure: CheckoutSubmissionState.Failed? = null) {
        latestFlowState = flow
        if (flow.defaultCountryCode != null) {
            serverDefaultCountryCode = flow.defaultCountryCode
        }
        val uiPoints = flow.collectionPoints.map { point ->
            CheckoutPickupPoint(id = point.id, name = point.name, address = point.addressSummary)
        }
        val uiRates = flow.shippingRates.map { rate ->
            CheckoutDeliveryRate(id = rate.id, name = rate.name, price = rate.price)
        }
        val uiLines = flow.snapshot.lines.map(::mapCheckoutLineItem)
        val paymentStatus = mapPaymentStatus(flow.paymentReadiness)
        val submissionState = when {
            paymentStatus is CheckoutPaymentStatus.Unavailable -> CheckoutSubmissionState.PaymentUnavailable()
            preservedFailure != null -> preservedFailure
            else -> CheckoutSubmissionState.Idle
        }
        val selectedPickupId = flow.selectedDeliveryMethodId?.takeIf { id -> uiPoints.any { it.id == id } }
        val selectedRateId = flow.selectedDeliveryMethodId?.takeIf { id -> uiRates.any { it.id == id } }
        val effectiveFulfillment = userSelectedFulfillment ?: flow.activeFulfillment

        reduce { current ->
            val resolvedAddress = current.delivery.address.ifBlank { flow.shippingAddressSummary.orEmpty() }
            val ratesState = when {
                uiRates.isNotEmpty() -> CheckoutDeliveryRatesState.Loaded(uiRates)
                flow.shippingAddressSummary != null || resolvedAddress.isNotBlank() -> CheckoutDeliveryRatesState.Empty
                else -> CheckoutDeliveryRatesState.AwaitingAddress
            }
            val pendingPointId = current.pickupSheet.pendingPointId
                ?.takeIf { id -> uiPoints.any { it.id == id } }
                ?: selectedPickupId
            val updated = current.copy(
                fulfillment = effectiveFulfillment,
                pickupComment = current.pickupComment.ifBlank { flow.customerNote.orEmpty() },
                pickupPoints = uiPoints,
                selectedPickupPointId = selectedPickupId,
                pickupSheet = current.pickupSheet.copy(
                    points = uiPoints,
                    selectedPointId = selectedPickupId,
                    pendingPointId = pendingPointId,
                    isLoading = false,
                    errorMessage = null
                ),
                delivery = current.delivery.copy(
                    address = resolvedAddress,
                    comment = current.delivery.comment.ifBlank { flow.customerNote.orEmpty() },
                    ratesState = ratesState,
                    selectedRateId = selectedRateId,
                    localError = null
                ),
                lines = uiLines,
                summary = CheckoutSummary(
                    subtotal = flow.snapshot.subtotalPrice,
                    discount = flow.discountAmount,
                    deliveryPrice = if (selectedRateId != null) flow.snapshot.shippingPrice else null,
                    total = flow.snapshot.totalPrice
                ),
                paymentStatus = paymentStatus,
                priceReview = if (flow.requiresCartReview) {
                    CheckoutPriceReviewState.Required()
                } else {
                    CheckoutPriceReviewState.None
                },
                submissionState = submissionState
            )
            updated.copy(canSubmit = computeCanSubmit(updated))
        }
    }

    private fun computeCanSubmit(state: CheckoutUiState): Boolean =
        state.paymentStatus is CheckoutPaymentStatus.Available &&
            (
                state.submissionState is CheckoutSubmissionState.Idle ||
                    state.submissionState is CheckoutSubmissionState.Failed
                ) &&
            !hasCartReviewIssues(state) &&
            state.lines.isNotEmpty() &&
            isFulfillmentReady(state)

    companion object {
        private const val DEFAULT_CITY: String = "Kazan"
        private const val DEFAULT_POSTAL_CODE: String = "420000"
        private const val DEFAULT_COUNTRY_CODE: String = "RU"
        internal const val DEFAULT_ADDRESS_DEBOUNCE_MS: Long = 400L
        internal const val DEFAULT_COMMENT_DEBOUNCE_MS: Long = 400L
    }
}
