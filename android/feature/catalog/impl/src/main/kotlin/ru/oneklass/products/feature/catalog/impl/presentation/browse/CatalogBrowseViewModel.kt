package ru.oneklass.products.feature.catalog.impl.presentation.browse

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
import ru.oneklass.products.feature.cart.api.domain.repository.CartQuantity
import ru.oneklass.products.feature.cart.api.domain.repository.CartReader
import ru.oneklass.products.feature.cart.api.domain.usecase.SetCartQuantityUseCase
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogNetworkErrorKind
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogNetworkException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageResult
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetCatalogProductsUseCase

/** Одноразовые эффекты экрана каталога. */
sealed interface CatalogBrowseEffect : UiEffect {
    data class OpenProduct(val productId: String) : CatalogBrowseEffect

    data object OpenLocationPicker : CatalogBrowseEffect

    data object RequireCustomerSignIn : CatalogBrowseEffect
}

/** Определяет канал Saleor по активной точке для запросов каталога. */
fun interface CatalogChannelResolver {
    fun resolveChannelSlug(storeId: StoreId?): String
}

/**
 * MVI ViewModel каталога (B3), связывающий реальный [GetCatalogProductsUseCase],
 * наблюдаемую корзину [CartReader] и запись количества [SetCartQuantityUseCase].
 */
class CatalogBrowseViewModel(
    private val session: SessionReader,
    private val getCatalogProducts: GetCatalogProductsUseCase,
    private val cartReader: CartReader,
    private val setCartQuantity: SetCartQuantityUseCase,
    analytics: AnalyticsTracker,
    private val channelResolver: CatalogChannelResolver = CatalogChannelResolver { DEFAULT_CHANNEL_SLUG },
    private val storeLabelResolver: (StoreId?) -> String? = { it?.value }
) : MviViewModel<CatalogBrowseUiState, CatalogBrowseIntent, CatalogBrowseEffect>(
    initialState = CatalogBrowseUiState(
        canChangeFulfillment = true,
        canSelectStore = true
    ),
    screen = AnalyticsScreen("catalog_browse"),
    analyticsTracker = analytics
) {
    private var pageLoadJob: Job? = null
    private var nextCursor: String? = null
    private var nextPageIndex: Int = 0
    private var loadedScope: AccessScope? = null

    init {
        viewModelScope.launch {
            cartReader.cart.collect { snapshot ->
                reduce { it.copy(cartQuantitiesByVariantId = snapshot.quantitiesByVariantId) }
            }
        }
        viewModelScope.launch {
            session.access.collect { scope ->
                loadedScope = scope
                nextCursor = null
                nextPageIndex = 0
                reduce { current ->
                    current.copy(
                        storeName = storeLabelResolver(scope?.activeStoreId),
                        pendingVariantIds = emptySet()
                    )
                }
                loadFirstPage(isRefresh = false)
            }
        }
    }

    override fun onIntent(intent: CatalogBrowseIntent) {
        when (intent) {
            is CatalogBrowseIntent.SelectFulfillment ->
                reduce { it.copy(fulfillmentType = intent.fulfillmentType) }
            CatalogBrowseIntent.OpenLocationPicker -> sendEffect(CatalogBrowseEffect.OpenLocationPicker)
            is CatalogBrowseIntent.ChangeQuery -> updateQuery(intent.query)
            CatalogBrowseIntent.ClearQuery -> updateQuery("")
            is CatalogBrowseIntent.SelectCategory -> reduce { it.copy(selectedCategoryId = intent.categoryId) }
            CatalogBrowseIntent.ResetFilters -> resetFilters()
            is CatalogBrowseIntent.OpenProduct -> sendEffect(CatalogBrowseEffect.OpenProduct(intent.productId))
            is CatalogBrowseIntent.SelectProductVariants -> sendEffect(
                CatalogBrowseEffect.OpenProduct(intent.productId)
            )
            is CatalogBrowseIntent.ChangeVariantQuantity ->
                submitQuantityChange(intent.variantId, intent.quantity)
            CatalogBrowseIntent.Retry -> loadFirstPage(isRefresh = false)
            CatalogBrowseIntent.Refresh -> loadFirstPage(isRefresh = state.value.items.isNotEmpty())
            CatalogBrowseIntent.LoadNextPage,
            CatalogBrowseIntent.RetryNextPage -> loadNextPage()
        }
    }

    private fun updateQuery(rawQuery: String) {
        if (state.value.query == rawQuery) return
        reduce { it.copy(query = rawQuery, nextPageError = null, refreshError = null) }
        loadFirstPage(isRefresh = false)
    }

    private fun resetFilters() {
        val changedQuery = state.value.query.isNotEmpty()
        reduce { it.copy(query = "", selectedCategoryId = null) }
        if (changedQuery) {
            loadFirstPage(isRefresh = false)
        }
    }

    private fun loadFirstPage(isRefresh: Boolean) {
        val origin = session.access.value
        if (origin?.role == UserRole.EMPLOYEE) {
            pageLoadJob?.cancel()
            reduce {
                it.copy(
                    items = emptyList(),
                    isLoadingInitial = false,
                    isRefreshing = false,
                    isLoadingNextPage = false,
                    hasNextPage = false,
                    initialError = CatalogBrowseErrorKind.GENERIC
                )
            }
            return
        }

        pageLoadJob?.cancel()
        nextCursor = null
        nextPageIndex = 0
        val query = state.value.query
        val channel = channelResolver.resolveChannelSlug(origin?.activeStoreId)
        reduce { current ->
            current.copy(
                isLoadingInitial = !isRefresh && current.items.isEmpty(),
                isRefreshing = isRefresh || current.items.isNotEmpty(),
                isLoadingNextPage = false,
                initialError = null,
                refreshError = null,
                nextPageError = null
            )
        }

        pageLoadJob = viewModelScope.launch {
            val request = CatalogPageRequest(channelSlug = channel, query = query, pageIndex = 0)
            val result = getCatalogProducts(origin = origin, request = request)
            if (isOriginCurrent(origin) && state.value.query == query) {
                result.fold(
                    onSuccess = ::applyFirstPageSuccess,
                    onFailure = { error -> applyFirstPageFailure(error, isRefresh) }
                )
            }
        }
    }

    private fun loadNextPage() {
        val current = state.value
        val cursor = nextCursor
        val canLoad = current.hasNextPage &&
            cursor != null &&
            !current.isStale &&
            !current.isLoadingInitial &&
            !current.isRefreshing &&
            !current.isLoadingNextPage
        if (!canLoad) return

        val origin = session.access.value
        val query = current.query
        val pageIndex = nextPageIndex
        val channel = channelResolver.resolveChannelSlug(origin?.activeStoreId)
        reduce { it.copy(isLoadingNextPage = true, nextPageError = null) }

        pageLoadJob = viewModelScope.launch {
            val request = CatalogPageRequest(
                channelSlug = channel,
                query = query,
                pageIndex = pageIndex,
                afterCursor = cursor
            )
            val result = getCatalogProducts(origin = origin, request = request)
            if (isOriginCurrent(origin) && state.value.query == query) {
                result.fold(
                    onSuccess = ::applyNextPageSuccess,
                    onFailure = { error ->
                        reduce { it.copy(isLoadingNextPage = false, nextPageError = mapErrorKind(error)) }
                    }
                )
            }
        }
    }

    private fun submitQuantityChange(variantId: String, targetQuantity: Int) {
        val origin = session.access.value
        when {
            origin == null || origin.role != UserRole.CUSTOMER -> sendEffect(CatalogBrowseEffect.RequireCustomerSignIn)
            origin.activeStoreId == null -> sendEffect(CatalogBrowseEffect.OpenLocationPicker)
            variantId in state.value.pendingVariantIds -> Unit
            else -> launchCartQuantityUpdate(origin, variantId, targetQuantity)
        }
    }

    private fun sendEffect(effect: CatalogBrowseEffect) {
        viewModelScope.launch { emitEffect(effect) }
    }

    private fun launchCartQuantityUpdate(origin: AccessScope, variantId: String, targetQuantity: Int) {
        reduce { it.copy(pendingVariantIds = it.pendingVariantIds + variantId) }
        viewModelScope.launch {
            try {
                val result = setCartQuantity(origin, CartQuantity(variantId, targetQuantity))
                val confirmed = result.getOrNull()
                if (confirmed != null && isOriginCurrent(origin)) {
                    reduce { current ->
                        val updated = LinkedHashMap(current.cartQuantitiesByVariantId)
                        if (confirmed.quantity == 0) {
                            updated.remove(confirmed.variantId)
                        } else {
                            updated[confirmed.variantId] = confirmed.quantity
                        }
                        current.copy(cartQuantitiesByVariantId = updated)
                    }
                }
            } finally {
                reduce { it.copy(pendingVariantIds = it.pendingVariantIds - variantId) }
            }
        }
    }

    private fun applyFirstPageSuccess(page: CatalogPageResult) {
        nextCursor = page.nextCursor.takeIf { page.hasNextPage }
        nextPageIndex = 1
        reduce { current ->
            current
                .withFreshness(isStale = page.isStale, allowsOrdering = page.allowsOrdering)
                .copy(
                    items = page.products.map { CatalogTileUiModel(product = it) },
                    isLoadingInitial = false,
                    isRefreshing = false,
                    isLoadingNextPage = false,
                    hasNextPage = page.hasNextPage && !page.isStale,
                    initialError = null,
                    refreshError = null,
                    nextPageError = null
                )
        }
    }

    private fun applyFirstPageFailure(error: Throwable, isRefresh: Boolean) {
        val kind = mapErrorKind(error)
        reduce { current ->
            val hasItems = isRefresh || current.items.isNotEmpty()
            current.copy(
                isLoadingInitial = false,
                isRefreshing = false,
                isLoadingNextPage = false,
                initialError = if (hasItems) null else kind,
                refreshError = if (hasItems) kind else null
            )
        }
    }

    private fun applyNextPageSuccess(page: CatalogPageResult) {
        nextCursor = page.nextCursor.takeIf { page.hasNextPage }
        nextPageIndex += 1
        reduce { current ->
            val existingIds = current.items.mapTo(HashSet()) { it.product.productId }
            val appended = page.products
                .filter { existingIds.add(it.productId) }
                .map { CatalogTileUiModel(product = it) }
            current.copy(
                items = current.items + appended,
                isLoadingNextPage = false,
                hasNextPage = page.hasNextPage && !page.isStale,
                nextPageError = null
            )
        }
    }

    private fun isOriginCurrent(origin: AccessScope?): Boolean {
        val current = session.access.value
        return when (origin) {
            null -> current == null && loadedScope == null
            else -> !origin.isStaleFor(current)
        }
    }

    private fun mapErrorKind(error: Throwable): CatalogBrowseErrorKind = when (error) {
        is CatalogNetworkException -> when (error.kind) {
            CatalogNetworkErrorKind.TIMEOUT,
            CatalogNetworkErrorKind.NETWORK_UNAVAILABLE,
            CatalogNetworkErrorKind.SERVER_ERROR,
            CatalogNetworkErrorKind.RATE_LIMITED -> CatalogBrowseErrorKind.NETWORK
            else -> CatalogBrowseErrorKind.GENERIC
        }
        else -> CatalogBrowseErrorKind.GENERIC
    }

    companion object {
        const val DEFAULT_CHANNEL_SLUG: String = "default-channel"
    }
}
