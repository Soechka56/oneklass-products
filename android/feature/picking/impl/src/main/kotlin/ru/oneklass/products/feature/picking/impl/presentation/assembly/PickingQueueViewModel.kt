package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.mvi.MviViewModel
import ru.oneklass.products.core.common.mvi.UiEffect
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.picking.api.domain.model.PickingAccessDeniedException
import ru.oneklass.products.feature.picking.api.domain.model.PickingIsolationScope
import ru.oneklass.products.feature.picking.api.domain.model.PickingNetworkException
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage
import ru.oneklass.products.feature.picking.api.domain.model.PickingServerCapabilities
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingQueueUseCase

sealed interface PickingQueueEffect : UiEffect {
    data class OpenTask(val storeId: StoreId, val orderId: String) : PickingQueueEffect

    data object OpenStorePicker : PickingQueueEffect

    data class ActionBlocked(val message: String) : PickingQueueEffect
}

class PickingQueueViewModel(
    private val requestedStoreId: StoreId?,
    private val session: SessionReader,
    private val getPickingQueue: GetPickingQueueUseCase,
    private val repository: PickingRepository,
    analytics: AnalyticsTracker,
    private val messageProvider: PickingMessageProvider = DefaultPickingMessageProvider,
    private val storeLabelResolver: (StoreId?) -> String? = { it?.value }
) : MviViewModel<PickingQueueUiState, PickingQueueIntent, PickingQueueEffect>(
    initialState = PickingQueueUiState(storeLabel = storeLabelResolver(requestedStoreId)),
    screen = AnalyticsScreen("picking_queue"),
    analyticsTracker = analytics
) {
    private var loadJob: Job? = null
    private var activeScope: AccessScope? = null
    private var activeStoreId: StoreId? = null
    private var nextCursor: String? = null
    private var hasNextPage: Boolean = false

    val serverIsolationScope: PickingIsolationScope = PickingIsolationScope.CHANNEL_ONLY
    val isServerWarehouseIsolationEnforced: Boolean = false
    val capabilities: PickingServerCapabilities = PickingServerCapabilities.SALEOR_DEFAULT

    val canLoadMore: Boolean
        get() = activeScope != null &&
            activeStoreId != null &&
            hasNextPage &&
            nextCursor != null &&
            loadJob?.isActive != true

    init {
        viewModelScope.launch {
            session.access.collect { scope ->
                handleSessionChanged(scope)
            }
        }
    }

    override fun onIntent(intent: PickingQueueIntent) {
        when (intent) {
            is PickingQueueIntent.SelectFilter -> reduce { it.copy(selectedFilter = intent.filter) }
            PickingQueueIntent.Refresh -> reloadCurrent(showSkeleton = false)
            PickingQueueIntent.Retry -> reloadCurrent(showSkeleton = true)
            is PickingQueueIntent.OpenTask -> openTaskIfVisible(intent.taskId)
            is PickingQueueIntent.OpenHandover -> openTaskIfVisible(intent.taskId)
            is PickingQueueIntent.ClaimTask -> {
                // Атомарный захват задания не поддерживается сервером Saleor — не имитируем успех локально.
                viewModelScope.launch {
                    emitEffect(PickingQueueEffect.ActionBlocked(messageProvider.claimUnsupportedReason()))
                }
            }
            PickingQueueIntent.SelectStore -> {
                if (state.value.canSelectStore) {
                    viewModelScope.launch { emitEffect(PickingQueueEffect.OpenStorePicker) }
                }
            }
        }
    }

    fun loadNextPage() {
        val scope = activeScope
        val storeId = activeStoreId
        val cursor = nextCursor
        val canFetchNext = scope != null && storeId != null && cursor != null && canLoadMore
        if (canFetchNext) {
            loadPage(origin = scope, storeId = storeId, afterCursor = cursor, showSkeleton = false)
        }
    }

    private suspend fun handleSessionChanged(scope: AccessScope?) {
        val previousScope = activeScope
        loadJob?.cancel()
        loadJob = null
        nextCursor = null
        hasNextPage = false

        val shouldClearLocalCache = previousScope != null && previousScope != scope
        if (shouldClearLocalCache) {
            repository.clearLocalSession()
        }

        if (scope == null || scope.role != UserRole.EMPLOYEE) {
            activeScope = null
            activeStoreId = null
            if (scope == null) repository.clearLocalSession()
            reduce { revokedState(storeLabel = null) }
            return
        }

        val resolvedStore = requestedStoreId ?: scope.activeStoreId
        val canSelectStore = scope.allowedStoreIds.size > 1
        when {
            resolvedStore == null && scope.allowedStoreIds.isEmpty() -> {
                activeScope = null
                activeStoreId = null
                reduce { revokedState(storeLabel = null) }
            }
            resolvedStore == null -> {
                activeScope = scope
                activeStoreId = null
                reduce {
                    PickingQueueUiState(
                        storeLabel = null,
                        selectedFilter = PickingQueueFilter.ALL,
                        content = PickingQueueContentState.UnknownStore,
                        canSelectStore = canSelectStore,
                        isRefreshing = false
                    )
                }
            }
            !scope.canManageStore(resolvedStore) -> {
                activeScope = null
                activeStoreId = null
                repository.clearLocalSession()
                reduce { revokedState(storeLabel = storeLabelResolver(resolvedStore)) }
            }
            else -> {
                activeScope = scope
                activeStoreId = resolvedStore
                reduce {
                    PickingQueueUiState(
                        storeLabel = storeLabelResolver(resolvedStore),
                        selectedFilter = PickingQueueFilter.ALL,
                        content = PickingQueueContentState.Loading,
                        canSelectStore = canSelectStore,
                        isRefreshing = false
                    )
                }
                loadPage(origin = scope, storeId = resolvedStore, afterCursor = null, showSkeleton = true)
            }
        }
    }

    private fun reloadCurrent(showSkeleton: Boolean) {
        val scope = activeScope
        val storeId = activeStoreId
        val authorized = scope != null && storeId != null && isAuthorized(scope, storeId)
        if (!authorized) {
            reduce { revokedState(storeLabel = storeLabelResolver(storeId)) }
            return
        }
        loadPage(origin = scope, storeId = storeId, afterCursor = null, showSkeleton = showSkeleton)
    }

    private fun loadPage(origin: AccessScope, storeId: StoreId, afterCursor: String?, showSkeleton: Boolean) {
        if (loadJob?.isActive == true) return
        val hasItems = (state.value.content as? PickingQueueContentState.Ready)?.items?.isNotEmpty() == true
        reduce { current ->
            if (showSkeleton || !hasItems) {
                current.copy(content = PickingQueueContentState.Loading, isRefreshing = false)
            } else {
                current.copy(isRefreshing = true)
            }
        }
        loadJob = viewModelScope.launch {
            val result = getPickingQueue(origin = origin, storeId = storeId, afterCursor = afterCursor)
            if (!session.isCurrent(origin) || activeScope != origin || activeStoreId != storeId) {
                return@launch
            }
            result.fold(
                onSuccess = { page -> applyQueueSuccess(page, append = afterCursor != null) },
                onFailure = { error -> applyQueueFailure(error, storeId = storeId) }
            )
        }
    }

    private fun applyQueueSuccess(page: PickingQueuePage, append: Boolean) {
        nextCursor = page.nextCursor.takeIf { page.hasNextPage }
        hasNextPage = page.hasNextPage
        val incoming = page.items.map(PickingUiMapper::mapQueueItem)
        reduce { current ->
            val existing = if (append) {
                (current.content as? PickingQueueContentState.Ready)?.items.orEmpty()
            } else {
                emptyList()
            }
            val merged = LinkedHashMap<String, PickingQueueItemUi>(existing.size + incoming.size)
            existing.forEach { merged[it.taskId] = it }
            incoming.forEach { merged.putIfAbsent(it.taskId, it) }
            current.copy(
                content = PickingQueueContentState.Ready(merged.values.toList()),
                isRefreshing = false
            )
        }
    }

    private suspend fun applyQueueFailure(error: Throwable, storeId: StoreId) {
        if (error is PickingAccessDeniedException) {
            nextCursor = null
            hasNextPage = false
            repository.clearLocalSession()
            reduce { revokedState(storeLabel = storeLabelResolver(storeId)) }
            return
        }
        reduce { current ->
            val existing = current.content as? PickingQueueContentState.Ready
            if (error is PickingNetworkException && existing != null && existing.items.isNotEmpty()) {
                current.copy(isRefreshing = false)
            } else {
                current.copy(
                    content = PickingQueueContentState.ServiceUnavailable(canRetry = true),
                    isRefreshing = false
                )
            }
        }
    }

    private fun openTaskIfVisible(taskId: String) {
        val scope = activeScope
        val storeId = activeStoreId
        val items = (state.value.content as? PickingQueueContentState.Ready)?.items.orEmpty()
        val canOpen = scope != null &&
            storeId != null &&
            isAuthorized(scope, storeId) &&
            items.any { it.taskId == taskId }
        if (canOpen) {
            viewModelScope.launch { emitEffect(PickingQueueEffect.OpenTask(storeId = storeId, orderId = taskId)) }
        }
    }

    private fun isAuthorized(scope: AccessScope, storeId: StoreId): Boolean =
        session.isCurrent(scope) && scope.canManageStore(storeId)

    private fun revokedState(storeLabel: String?): PickingQueueUiState = PickingQueueUiState(
        storeLabel = storeLabel,
        selectedFilter = PickingQueueFilter.ALL,
        content = PickingQueueContentState.AccessRevoked(canRefresh = false),
        canSelectStore = false,
        isRefreshing = false
    )
}
