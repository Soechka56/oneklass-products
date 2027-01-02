package ru.oneklass.products.feature.stock.impl.presentation.inventory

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
import ru.oneklass.products.feature.stock.api.domain.model.StockAccessDeniedException
import ru.oneklass.products.feature.stock.api.domain.model.StockInventoryPage
import ru.oneklass.products.feature.stock.api.domain.model.StockNetworkException
import ru.oneklass.products.feature.stock.api.domain.model.StockPosition
import ru.oneklass.products.feature.stock.api.domain.repository.StockRepository
import ru.oneklass.products.feature.stock.api.domain.usecase.GetStockPositionUseCase
import ru.oneklass.products.feature.stock.api.domain.usecase.GetStoreStockUseCase

sealed interface StockEffect : UiEffect {
    data class OpenPosition(val storeId: StoreId, val variantId: String) : StockEffect

    data class StoreSelected(val storeId: StoreId) : StockEffect

    data object NavigateBack : StockEffect
}

internal class StockInventoryViewModel(
    requestedStoreId: StoreId?,
    private val initialVariantId: String?,
    private val session: SessionReader,
    private val getStoreStock: GetStoreStockUseCase,
    private val getStockPosition: GetStockPositionUseCase,
    private val repository: StockRepository,
    analytics: AnalyticsTracker,
    private val messageProvider: StockMessageProvider = DefaultStockMessageProvider,
    private val storeNameResolver: (StoreId) -> String = { it.value }
) : MviViewModel<StockUiState, StockIntent, StockEffect>(
    initialState = StockUiState(
        activeStoreId = requestedStoreId,
        availableFilters = StockUiMapper.defaultFilters(messageProvider),
        selectedVariantId = initialVariantId
    ),
    screen = AnalyticsScreen("stock_inventory"),
    analyticsTracker = analytics
) {
    private var preferredStoreId: StoreId? = requestedStoreId
    private var activeScope: AccessScope? = null
    private var listJob: Job? = null
    private var detailsJob: Job? = null
    private var nextCursor: String? = null
    private var hasNextPage: Boolean = false
    private var loadedPositions: List<StockPositionItem> = emptyList()

    val isServerWarehouseIsolationEnforced: Boolean = false

    val canLoadMore: Boolean
        get() = activeScope != null &&
            state.value.activeStoreId != null &&
            hasNextPage &&
            nextCursor != null &&
            listJob?.isActive != true

    init {
        viewModelScope.launch {
            session.access.collect { scope ->
                handleSessionChanged(scope)
            }
        }
    }

    override fun onIntent(intent: StockIntent) {
        when (intent) {
            is StockIntent.SelectStore -> selectStore(intent.storeId)
            is StockIntent.SearchQueryChanged -> {
                reduce { it.copy(query = intent.query) }
                reloadInventory(afterCursor = null)
            }
            is StockIntent.ToggleFilter -> {
                reduce { current ->
                    val updated = current.availableFilters.map { filter ->
                        if (filter.id == intent.filterId) filter.copy(selected = !filter.selected) else filter
                    }
                    current.copy(
                        availableFilters = updated,
                        items = StockUiMapper.filterPositions(loadedPositions, updated)
                    )
                }
            }
            StockIntent.ResetFilters -> {
                val hadQuery = state.value.query.isNotBlank()
                reduce { current ->
                    val reset = current.availableFilters.map { it.copy(selected = false) }
                    current.copy(
                        query = "",
                        availableFilters = reset,
                        items = StockUiMapper.filterPositions(loadedPositions, reset)
                    )
                }
                if (hadQuery) reloadInventory(afterCursor = null)
            }
            is StockIntent.OpenPosition -> openPosition(intent.variantId)
            is StockIntent.SelectBatch -> Unit
            StockIntent.Refresh -> if (initialVariantId != null) {
                loadSelectedPosition(initialVariantId)
            } else {
                reloadInventory(afterCursor = null)
            }
            StockIntent.RetryDetails -> state.value.selectedVariantId?.let(::loadSelectedPosition)
            StockIntent.CloseDetails -> {
                detailsJob?.cancel()
                reduce { it.copy(selectedVariantId = null, selectedDetails = null) }
                viewModelScope.launch { emitEffect(StockEffect.NavigateBack) }
            }
        }
    }

    fun loadNextPage() {
        val cursor = nextCursor
        if (canLoadMore && cursor != null) {
            reloadInventory(afterCursor = cursor)
        }
    }

    private suspend fun handleSessionChanged(scope: AccessScope?) {
        val previous = activeScope
        listJob?.cancel()
        detailsJob?.cancel()
        listJob = null
        detailsJob = null
        nextCursor = null
        hasNextPage = false
        loadedPositions = emptyList()

        if (previous != null && previous != scope) {
            repository.clearLocalSession()
        }
        if (scope == null || scope.role != UserRole.EMPLOYEE) {
            activeScope = null
            if (scope == null) repository.clearLocalSession()
            reduce {
                StockUiMapper.revokedUiState(
                    StockStoreStatus.Unavailable(messageProvider.accessDeniedReason()),
                    messageProvider
                )
            }
            return
        }
        if (scope.allowedStoreIds.isEmpty()) {
            activeScope = scope
            reduce { StockUiMapper.revokedUiState(StockStoreStatus.NoAllowedStores, messageProvider) }
            return
        }

        activeScope = scope
        val storeOptions = scope.allowedStoreIds.map { id ->
            StockStoreOption(id = id, name = storeNameResolver(id))
        }
        val targetStore = preferredStoreId ?: scope.activeStoreId ?: scope.allowedStoreIds.firstOrNull()
        when {
            targetStore == null -> reduce {
                StockUiState(
                    allowedStores = storeOptions,
                    activeStoreId = null,
                    storeStatus = StockStoreStatus.SelectionRequired,
                    availableFilters = it.availableFilters
                )
            }
            !scope.canManageStore(targetStore) -> {
                repository.clearLocalSession()
                reduce {
                    StockUiState(
                        allowedStores = storeOptions,
                        activeStoreId = targetStore,
                        storeStatus = StockStoreStatus.Unavailable(messageProvider.accessDeniedReason()),
                        availableFilters = it.availableFilters
                    )
                }
            }
            else -> activateStore(scope = scope, storeOptions = storeOptions, storeId = targetStore)
        }
    }

    private fun activateStore(scope: AccessScope, storeOptions: List<StockStoreOption>, storeId: StoreId) {
        val scopeKey = StockUiMapper.scopeIdFor(scope, storeId)
        val variantToLoad = initialVariantId
        reduce { current ->
            StockUiState(
                allowedStores = storeOptions,
                activeStoreId = storeId,
                contentStoreId = null,
                scopeId = scopeKey,
                contentScopeId = null,
                storeStatus = StockStoreStatus.Available,
                query = current.query,
                availableFilters = current.availableFilters,
                loadState = StockLoadState.Loading,
                freshness = StockFreshness.Unknown,
                items = emptyList(),
                selectedVariantId = variantToLoad,
                selectedDetails = variantToLoad?.let {
                    StockUiMapper.loadingDetailsState(storeId, scopeKey, showBack = true)
                }
            )
        }
        if (variantToLoad != null) {
            loadSelectedPosition(variantToLoad)
        } else {
            reloadInventory(afterCursor = null)
        }
    }

    private fun selectStore(storeId: StoreId) {
        val scope = activeScope
        val alreadyActive = state.value.activeStoreId == storeId &&
            state.value.storeStatus == StockStoreStatus.Available
        if (scope == null || !isAuthorized(scope, storeId) || alreadyActive) return

        preferredStoreId = storeId
        listJob?.cancel()
        detailsJob?.cancel()
        nextCursor = null
        hasNextPage = false
        loadedPositions = emptyList()

        val storeOptions = scope.allowedStoreIds.map { id ->
            StockStoreOption(id = id, name = storeNameResolver(id))
        }
        activateStore(scope = scope, storeOptions = storeOptions, storeId = storeId)
        viewModelScope.launch { emitEffect(StockEffect.StoreSelected(storeId)) }
    }

    private fun reloadInventory(afterCursor: String?) {
        val scope = activeScope
        val storeId = state.value.activeStoreId
        val authorized = scope != null && storeId != null && isAuthorized(scope, storeId)
        if (!authorized) {
            reduce {
                StockUiMapper.revokedUiState(
                    StockStoreStatus.Unavailable(messageProvider.accessDeniedReason()),
                    messageProvider
                )
            }
            return
        }
        if (afterCursor != null && listJob?.isActive == true) return
        listJob?.cancel()
        val query = state.value.query
        val scopeKey = StockUiMapper.scopeIdFor(scope, storeId)
        reduce { it.copy(loadState = StockLoadState.Loading) }

        listJob = viewModelScope.launch {
            val result = getStoreStock(
                origin = scope,
                storeId = storeId,
                query = query.takeIf { it.isNotBlank() },
                afterCursor = afterCursor
            )
            if (!session.isCurrent(scope) || activeScope != scope || state.value.activeStoreId != storeId) {
                return@launch
            }
            result.fold(
                onSuccess = { page ->
                    applyInventorySuccess(
                        page = page,
                        storeId = storeId,
                        scopeKey = scopeKey,
                        append = afterCursor != null
                    )
                },
                onFailure = { error -> applyInventoryFailure(error) }
            )
        }
    }

    private fun applyInventorySuccess(page: StockInventoryPage, storeId: StoreId, scopeKey: String, append: Boolean) {
        nextCursor = page.nextCursor.takeIf { page.hasNextPage }
        hasNextPage = page.hasNextPage
        val incoming = page.items.map { StockUiMapper.mapPositionItem(it, StockFreshness.Fresh()) }
        val merged = LinkedHashMap<String, StockPositionItem>()
        if (append) {
            loadedPositions.forEach { merged[it.variantId] = it }
        }
        incoming.forEach { merged[it.variantId] = it }
        loadedPositions = merged.values.toList()

        reduce { current ->
            current.copy(
                contentStoreId = storeId,
                scopeId = scopeKey,
                contentScopeId = scopeKey,
                storeStatus = StockStoreStatus.Available,
                loadState = StockLoadState.Ready,
                freshness = StockFreshness.Fresh(),
                items = StockUiMapper.filterPositions(loadedPositions, current.availableFilters)
            )
        }
    }

    private suspend fun applyInventoryFailure(error: Throwable) {
        if (error is StockAccessDeniedException) {
            nextCursor = null
            hasNextPage = false
            loadedPositions = emptyList()
            repository.clearLocalSession()
            reduce {
                StockUiMapper.revokedUiState(
                    StockStoreStatus.Unavailable(messageProvider.accessDeniedReason()),
                    messageProvider
                )
            }
            return
        }
        reduce { current ->
            val preservePrevious = error is StockNetworkException && visibleStockItems(current).isNotEmpty()
            if (preservePrevious) {
                current.copy(
                    loadState = StockLoadState.Error(
                        message = messageProvider.networkStaleReason(),
                        canRetry = true
                    ),
                    freshness = StockFreshness.Stale(reason = messageProvider.networkStaleReason())
                )
            } else {
                current.copy(
                    loadState = StockLoadState.Error(
                        message = error.message,
                        canRetry = true
                    ),
                    freshness = StockFreshness.Unknown
                )
            }
        }
    }

    private fun openPosition(variantId: String) {
        val scope = activeScope
        val storeId = state.value.activeStoreId
        if (scope != null && storeId != null && isAuthorized(scope, storeId)) {
            loadSelectedPosition(variantId)
            viewModelScope.launch { emitEffect(StockEffect.OpenPosition(storeId = storeId, variantId = variantId)) }
        }
    }

    private fun loadSelectedPosition(variantId: String) {
        val scope = activeScope
        val storeId = state.value.activeStoreId
        if (scope == null || storeId == null || !isAuthorized(scope, storeId)) return

        detailsJob?.cancel()
        val scopeKey = StockUiMapper.scopeIdFor(scope, storeId)
        val showBack = initialVariantId != null
        reduce { current ->
            current.copy(
                selectedVariantId = variantId,
                selectedDetails = StockUiMapper.loadingDetailsState(storeId, scopeKey, showBack = showBack)
            )
        }

        detailsJob = viewModelScope.launch {
            val result = getStockPosition(origin = scope, storeId = storeId, variantId = variantId)
            if (!session.isCurrent(scope) || activeScope != scope || state.value.activeStoreId != storeId) {
                return@launch
            }
            result.fold(
                onSuccess = { position -> applyDetailsSuccess(position, storeId, scopeKey, showBack) },
                onFailure = { error -> applyDetailsFailure(error, storeId, scopeKey, showBack) }
            )
        }
    }

    private fun applyDetailsSuccess(position: StockPosition, storeId: StoreId, scopeKey: String, showBack: Boolean) {
        val uiPosition = StockUiMapper.mapPositionItem(position, StockFreshness.Fresh())
        val batchTracking = StockUiMapper.mapBatchTracking(position.batchSource, messageProvider)
        reduce { current ->
            current.copy(
                selectedDetails = StockDetailsUiState(
                    storeId = storeId,
                    contentStoreId = storeId,
                    scopeId = scopeKey,
                    contentScopeId = scopeKey,
                    storeStatus = StockStoreStatus.Available,
                    loadState = StockLoadState.Ready,
                    position = uiPosition,
                    batchTracking = batchTracking,
                    selectedBatchId = null,
                    isWriting = false,
                    freshness = StockFreshness.Fresh(),
                    showBackButton = showBack
                )
            )
        }
    }

    private suspend fun applyDetailsFailure(error: Throwable, storeId: StoreId, scopeKey: String, showBack: Boolean) {
        if (error is StockAccessDeniedException) {
            repository.clearLocalSession()
            reduce {
                StockUiMapper.revokedUiState(
                    StockStoreStatus.Unavailable(messageProvider.accessDeniedReason()),
                    messageProvider
                )
            }
            return
        }
        reduce { current ->
            current.copy(
                selectedDetails = StockDetailsUiState(
                    storeId = storeId,
                    contentStoreId = null,
                    scopeId = scopeKey,
                    contentScopeId = null,
                    storeStatus = StockStoreStatus.Available,
                    loadState = StockLoadState.Error(message = error.message, canRetry = true),
                    position = null,
                    batchTracking = BatchTrackingState.Unsupported(messageProvider.batchesUnsupportedReason()),
                    selectedBatchId = null,
                    showBackButton = showBack
                )
            )
        }
    }

    private fun isAuthorized(scope: AccessScope, storeId: StoreId): Boolean =
        session.isCurrent(scope) && scope.canManageStore(storeId)
}
