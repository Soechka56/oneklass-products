package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.runtime.Immutable
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.mvi.MviViewModel
import ru.oneklass.products.core.common.mvi.UiEffect
import ru.oneklass.products.core.common.mvi.UiState
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.picking.api.domain.model.PickingAccessDeniedException
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillRequest
import ru.oneklass.products.feature.picking.api.domain.model.PickingIsolationScope
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingServerCapabilities
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.api.domain.usecase.ApprovePickingFulfillmentUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.CancelPickingFulfillmentUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.FulfillPickingOrderUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingTaskDetailsUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.UpdatePickingTrackingUseCase

sealed interface PickingTaskContentState {
    data object Loading : PickingTaskContentState

    @Immutable
    data class Ready(val task: PickingTaskUiState) : PickingTaskContentState

    @Immutable
    data class AccessRevoked(val canRefresh: Boolean = false) : PickingTaskContentState

    @Immutable
    data class ServiceUnavailable(val canRetry: Boolean = true) : PickingTaskContentState
}

@Immutable
data class PickingTaskHostUiState(
    val storeId: StoreId,
    val orderId: String,
    val storeLabel: String? = null,
    val content: PickingTaskContentState = PickingTaskContentState.Loading,
    val serverIsolationScope: PickingIsolationScope = PickingIsolationScope.CHANNEL_ONLY,
    val isServerWarehouseIsolationEnforced: Boolean = false,
    val capabilities: PickingServerCapabilities = PickingServerCapabilities.SALEOR_DEFAULT,
    val blockedActionMessage: String? = null
) : UiState

sealed interface PickingTaskEffect : UiEffect {
    data object NavigateBack : PickingTaskEffect

    data class ActionBlocked(val message: String) : PickingTaskEffect
}

class PickingTaskViewModel(
    private val storeId: StoreId,
    private val orderId: String,
    private val session: SessionReader,
    private val getPickingTaskDetails: GetPickingTaskDetailsUseCase,
    private val repository: PickingRepository,
    analytics: AnalyticsTracker,
    private val messageProvider: PickingMessageProvider = DefaultPickingMessageProvider,
    private val storeLabelResolver: (StoreId) -> String? = { it.value },
    private val fulfillPickingOrder: FulfillPickingOrderUseCase = object : FulfillPickingOrderUseCase {
        override suspend fun invoke(
            origin: AccessScope,
            storeId: StoreId,
            request: PickingFulfillRequest,
            expectedRemainingByLineId: Map<String, Int>?
        ): Result<PickingOrderDetails> =
            Result.failure(UnsupportedOperationException("FulfillPickingOrderUseCase is not configured"))
    },
    private val approvePickingFulfillment: ApprovePickingFulfillmentUseCase =
        object : ApprovePickingFulfillmentUseCase {
            override suspend fun invoke(
                origin: AccessScope,
                storeId: StoreId,
                fulfillmentId: String,
                notifyCustomer: Boolean
            ): Result<PickingOrderDetails> =
                Result.failure(UnsupportedOperationException("ApprovePickingFulfillmentUseCase is not configured"))
        },
    private val cancelPickingFulfillment: CancelPickingFulfillmentUseCase =
        object : CancelPickingFulfillmentUseCase {
            override suspend fun invoke(
                origin: AccessScope,
                storeId: StoreId,
                fulfillmentId: String,
                warehouseId: String
            ): Result<PickingOrderDetails> =
                Result.failure(UnsupportedOperationException("CancelPickingFulfillmentUseCase is not configured"))
        },
    private val updatePickingTracking: UpdatePickingTrackingUseCase =
        object : UpdatePickingTrackingUseCase {
            override suspend fun invoke(
                origin: AccessScope,
                storeId: StoreId,
                fulfillmentId: String,
                trackingNumber: String,
                notifyCustomer: Boolean
            ): Result<PickingOrderDetails> =
                Result.failure(UnsupportedOperationException("UpdatePickingTrackingUseCase is not configured"))
        }
) : MviViewModel<PickingTaskHostUiState, PickingTaskIntent, PickingTaskEffect>(
    initialState = PickingTaskHostUiState(
        storeId = storeId,
        orderId = orderId,
        storeLabel = storeLabelResolver(storeId)
    ),
    screen = AnalyticsScreen("picking_task"),
    analyticsTracker = analytics
) {
    private var loadJob: Job? = null
    private var mutationJob: Job? = null
    private var activeScope: AccessScope? = null
    private var latestDetails: PickingOrderDetails? = null

    init {
        viewModelScope.launch {
            session.access.collect { scope ->
                handleSessionChanged(scope)
            }
        }
    }

    override fun onIntent(intent: PickingTaskIntent) {
        when (intent) {
            PickingTaskIntent.Back -> viewModelScope.launch { emitEffect(PickingTaskEffect.NavigateBack) }
            PickingTaskIntent.Refresh -> refreshDetails()
            is PickingTaskIntent.BarcodeDraftChanged -> Unit
            is PickingTaskIntent.FulfillOrder -> handleFulfillOrder(intent.orderId)
            is PickingTaskIntent.ApproveFulfillment -> runServerMutation(
                successMessage = messageProvider.approveSuccessMessage()
            ) { origin ->
                approvePickingFulfillment(origin = origin, storeId = storeId, fulfillmentId = intent.fulfillmentId)
            }
            is PickingTaskIntent.CancelFulfillment -> runServerMutation(
                successMessage = messageProvider.cancelSuccessMessage()
            ) { origin ->
                cancelPickingFulfillment(
                    origin = origin,
                    storeId = storeId,
                    fulfillmentId = intent.fulfillmentId,
                    warehouseId = intent.warehouseId
                )
            }
            is PickingTaskIntent.TrackingNumberDraftChanged -> handleTrackingDraftChanged(intent.value)
            is PickingTaskIntent.SubmitTrackingNumber ->
                handleSubmitTracking(intent.fulfillmentId, intent.trackingNumber)
            else -> handleBlockedIntent(intent)
        }
    }

    private fun handleBlockedIntent(intent: PickingTaskIntent) {
        when (intent) {
            is PickingTaskIntent.ClaimTask -> rejectUnsupported(messageProvider.claimUnsupportedReason())
            is PickingTaskIntent.SubmitBarcode ->
                rejectUnsupported(messageProvider.scanUnsupportedReason(), markScanRejected = true)
            is PickingTaskIntent.OpenShortageSheet,
            is PickingTaskIntent.Shortage -> rejectUnsupported(messageProvider.shortageUnsupportedReason())
            is PickingTaskIntent.FinishTask -> rejectUnsupported(messageProvider.finishUnsupportedReason())
            is PickingTaskIntent.SubmitPickupCode -> rejectUnsupported(messageProvider.pickupCodeUnsupportedReason())
            is PickingTaskIntent.RequestPartnerHandover ->
                rejectUnsupported(messageProvider.partnerHandoverUnsupportedReason())
            else -> Unit
        }
    }

    private suspend fun handleSessionChanged(scope: AccessScope?) {
        val previous = activeScope
        loadJob?.cancel()
        mutationJob?.cancel()
        loadJob = null
        mutationJob = null
        latestDetails = null

        if (previous != null && previous != scope) {
            repository.clearLocalSession()
        }
        if (scope == null || scope.role != UserRole.EMPLOYEE || !scope.canManageStore(storeId)) {
            activeScope = null
            if (scope == null) repository.clearLocalSession()
            reduce { revokedHostState() }
            return
        }

        activeScope = scope
        if (orderId.isBlank()) {
            reduce {
                it.copy(
                    content = PickingTaskContentState.ServiceUnavailable(canRetry = false),
                    blockedActionMessage = null
                )
            }
            return
        }
        loadDetails(origin = scope, showSkeleton = true)
    }

    private fun refreshDetails() {
        val scope = activeScope
        if (scope == null || !session.isCurrent(scope) || !scope.canManageStore(storeId)) {
            reduce { revokedHostState() }
            return
        }
        if (mutationJob?.isActive == true) return
        val showSkeleton = state.value.content !is PickingTaskContentState.Ready
        loadDetails(origin = scope, showSkeleton = showSkeleton)
    }

    private fun loadDetails(origin: AccessScope, showSkeleton: Boolean) {
        if (loadJob?.isActive == true) return
        if (showSkeleton) {
            reduce { it.copy(content = PickingTaskContentState.Loading, blockedActionMessage = null) }
        }
        loadJob = viewModelScope.launch {
            val result = getPickingTaskDetails(origin = origin, storeId = storeId, orderId = orderId)
            if (!session.isCurrent(origin) || activeScope != origin) return@launch
            result.fold(
                onSuccess = { details -> applyDetailsSuccess(details, successMessage = null) },
                onFailure = { error -> applyDetailsFailure(error, preserveReadyContent = !showSkeleton) }
            )
        }
    }

    private fun applyDetailsSuccess(details: PickingOrderDetails, successMessage: String?) {
        latestDetails = details
        val taskUi = PickingUiMapper.mapTaskUiState(
            details = details,
            storeLabel = storeLabelResolver(storeId),
            messages = messageProvider,
            actionErrorMessage = null,
            actionSuccessMessage = successMessage,
            blockedActionMessage = null
        )
        reduce { current ->
            current.copy(
                storeLabel = taskUi.storeLabel ?: current.storeLabel,
                content = PickingTaskContentState.Ready(taskUi),
                serverIsolationScope = details.capabilities.serverIsolationScope,
                isServerWarehouseIsolationEnforced = details.capabilities.isServerWarehouseIsolationEnforced,
                capabilities = details.capabilities,
                blockedActionMessage = null
            )
        }
    }

    private suspend fun applyDetailsFailure(error: Throwable, preserveReadyContent: Boolean) {
        if (error is PickingAccessDeniedException) {
            latestDetails = null
            repository.clearLocalSession()
            reduce { revokedHostState() }
            return
        }
        if (preserveReadyContent && state.value.content is PickingTaskContentState.Ready) {
            return
        }
        reduce { current ->
            current.copy(
                content = PickingTaskContentState.ServiceUnavailable(canRetry = true),
                blockedActionMessage = null
            )
        }
    }

    private fun handleFulfillOrder(requestedOrderId: String) {
        val details = latestDetails?.takeIf { it.orderId == requestedOrderId } ?: return
        val request = buildFulfillRequest(details)
        if (request == null) {
            val reason = if (details.lines.none { it.quantityToFulfill > 0 }) {
                messageProvider.fulfillNothingLeftReason()
            } else {
                messageProvider.fulfillNoAllocationReason()
            }
            setReadyMutationError(reason)
        } else {
            val expectedRemaining = details.lines.associate { it.lineId to it.quantityToFulfill }
            runServerMutation(successMessage = messageProvider.fulfillSuccessMessage()) { origin ->
                fulfillPickingOrder(
                    origin = origin,
                    storeId = storeId,
                    request = request,
                    expectedRemainingByLineId = expectedRemaining
                )
            }
        }
    }

    private fun handleTrackingDraftChanged(value: String) {
        reduce { current ->
            val ready = current.content as? PickingTaskContentState.Ready ?: return@reduce current
            val updatedFulfillment = ready.task.serverFulfillment.copy(
                trackingNumberDraft = value,
                actionErrorMessage = null
            )
            current.copy(
                content = PickingTaskContentState.Ready(
                    ready.task.copy(serverFulfillment = updatedFulfillment)
                )
            )
        }
    }

    private fun handleSubmitTracking(fulfillmentId: String, trackingNumber: String) {
        val trimmed = trackingNumber.trim()
        if (trimmed.isEmpty()) {
            setReadyMutationError(messageProvider.trackingBlankErrorReason())
            return
        }
        runServerMutation(successMessage = messageProvider.trackingUpdatedSuccessMessage()) { origin ->
            updatePickingTracking(
                origin = origin,
                storeId = storeId,
                fulfillmentId = fulfillmentId,
                trackingNumber = trimmed
            )
        }
    }

    private fun runServerMutation(
        successMessage: String,
        action: suspend (AccessScope) -> Result<PickingOrderDetails>
    ) {
        val scope = activeScope
        val ready = state.value.content as? PickingTaskContentState.Ready
        val canStart = scope != null &&
            session.isCurrent(scope) &&
            scope.canManageStore(storeId) &&
            ready != null &&
            !ready.task.isSubmitting &&
            mutationJob?.isActive != true
        if (!canStart) return

        reduce { current ->
            val currentReady = current.content as? PickingTaskContentState.Ready ?: return@reduce current
            current.copy(
                content = PickingTaskContentState.Ready(
                    currentReady.task.copy(
                        isSubmitting = true,
                        blockedActionMessage = null,
                        serverFulfillment = currentReady.task.serverFulfillment.copy(
                            actionErrorMessage = null,
                            actionSuccessMessage = null
                        )
                    )
                ),
                blockedActionMessage = null
            )
        }
        mutationJob = viewModelScope.launch {
            val result = action(scope)
            if (!session.isCurrent(scope) || activeScope != scope) return@launch
            result.fold(
                onSuccess = { updated -> applyDetailsSuccess(updated, successMessage = successMessage) },
                onFailure = { error ->
                    if (error is PickingAccessDeniedException) {
                        latestDetails = null
                        repository.clearLocalSession()
                        reduce { revokedHostState() }
                    } else {
                        val message = error.message?.takeIf { it.isNotBlank() }
                            ?: messageProvider.mutationFailedReason()
                        setReadyMutationError(message)
                    }
                }
            )
        }
    }

    private fun setReadyMutationError(message: String) {
        reduce { current ->
            val ready = current.content as? PickingTaskContentState.Ready ?: return@reduce current
            current.copy(
                content = PickingTaskContentState.Ready(
                    ready.task.copy(
                        isSubmitting = false,
                        serverFulfillment = ready.task.serverFulfillment.copy(
                            actionErrorMessage = message,
                            actionSuccessMessage = null
                        )
                    )
                )
            )
        }
    }

    private fun rejectUnsupported(reason: String, markScanRejected: Boolean = false) {
        // Неподдерживаемые сервером Saleor операции не изменяют локальный статус заказа или количество.
        reduce { current ->
            val updatedContent = when (val content = current.content) {
                is PickingTaskContentState.Ready -> {
                    val updatedTask = if (markScanRejected) {
                        content.task.copy(
                            canScan = false,
                            scanFeedback = ScanFeedbackUi.Rejected(reason),
                            blockedActionMessage = reason
                        )
                    } else {
                        content.task.copy(blockedActionMessage = reason)
                    }
                    PickingTaskContentState.Ready(updatedTask)
                }
                else -> content
            }
            current.copy(content = updatedContent, blockedActionMessage = reason)
        }
        viewModelScope.launch { emitEffect(PickingTaskEffect.ActionBlocked(reason)) }
    }

    private fun revokedHostState(): PickingTaskHostUiState = PickingTaskHostUiState(
        storeId = storeId,
        orderId = orderId,
        storeLabel = storeLabelResolver(storeId),
        content = PickingTaskContentState.AccessRevoked(canRefresh = false),
        blockedActionMessage = null
    )
}
