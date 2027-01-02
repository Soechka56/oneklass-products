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
import ru.oneklass.products.feature.picking.api.domain.model.PickingIsolationScope
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingServerCapabilities
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingTaskDetailsUseCase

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
    private val storeLabelResolver: (StoreId) -> String? = { it.value }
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
    private var activeScope: AccessScope? = null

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
            is PickingTaskIntent.ClaimTask -> rejectUnsupported(messageProvider.claimUnsupportedReason())
            is PickingTaskIntent.SubmitBarcode -> rejectUnsupportedScan()
            is PickingTaskIntent.OpenShortageSheet,
            is PickingTaskIntent.Shortage -> rejectUnsupported(messageProvider.shortageUnsupportedReason())
            is PickingTaskIntent.FinishTask -> rejectUnsupported(messageProvider.finishUnsupportedReason())
            is PickingTaskIntent.SubmitPickupCode -> rejectUnsupported(messageProvider.pickupCodeUnsupportedReason())
            is PickingTaskIntent.RequestPartnerHandover ->
                rejectUnsupported(messageProvider.partnerHandoverUnsupportedReason())
        }
    }

    private suspend fun handleSessionChanged(scope: AccessScope?) {
        val previous = activeScope
        loadJob?.cancel()
        loadJob = null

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
        loadDetails(origin = scope)
    }

    private fun refreshDetails() {
        val scope = activeScope
        if (scope == null || !session.isCurrent(scope) || !scope.canManageStore(storeId)) {
            reduce { revokedHostState() }
            return
        }
        loadDetails(origin = scope)
    }

    private fun loadDetails(origin: AccessScope) {
        if (loadJob?.isActive == true) return
        reduce { it.copy(content = PickingTaskContentState.Loading, blockedActionMessage = null) }
        loadJob = viewModelScope.launch {
            val result = getPickingTaskDetails(origin = origin, storeId = storeId, orderId = orderId)
            if (!session.isCurrent(origin) || activeScope != origin) return@launch
            result.fold(
                onSuccess = ::applyDetailsSuccess,
                onFailure = { error -> applyDetailsFailure(error) }
            )
        }
    }

    private fun applyDetailsSuccess(details: PickingOrderDetails) {
        val taskUi = PickingUiMapper.mapTaskUiState(
            details = details,
            storeLabel = storeLabelResolver(storeId),
            messages = messageProvider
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

    private suspend fun applyDetailsFailure(error: Throwable) {
        if (error is PickingAccessDeniedException) {
            repository.clearLocalSession()
            reduce { revokedHostState() }
        } else {
            reduce { current ->
                current.copy(
                    content = PickingTaskContentState.ServiceUnavailable(canRetry = true),
                    blockedActionMessage = null
                )
            }
        }
    }

    private fun rejectUnsupportedScan() {
        val reason = messageProvider.scanUnsupportedReason()
        reduce { current ->
            val updatedContent = when (val content = current.content) {
                is PickingTaskContentState.Ready -> PickingTaskContentState.Ready(
                    content.task.copy(
                        canScan = false,
                        scanFeedback = ScanFeedbackUi.Rejected(reason)
                    )
                )
                else -> content
            }
            current.copy(content = updatedContent, blockedActionMessage = reason)
        }
        viewModelScope.launch { emitEffect(PickingTaskEffect.ActionBlocked(reason)) }
    }

    private fun rejectUnsupported(reason: String) {
        // Неподдерживаемые сервером Saleor операции не изменяют локальный статус заказа или количество.
        reduce { current -> current.copy(blockedActionMessage = reason) }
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
