package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.mvi.MviViewModel
import ru.oneklass.products.core.common.mvi.UiEffect
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderHistoryPageUseCase
import ru.oneklass.products.feature.orders.impl.domain.usecase.GetOrderHistoryPageUseCaseImpl
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadState

/** Одноразовые навигационные эффекты экранов истории и деталей заказов (D3). */
internal sealed interface CustomerOrdersEffect : UiEffect {
    data class OpenOrder(val orderId: String) : CustomerOrdersEffect

    data object NavigateToCatalog : CustomerOrdersEffect

    data object NavigateBack : CustomerOrdersEffect
}

/**
 * MVI ViewModel истории заказов покупателя для [OrderHistoryScreen].
 * Читает страницы заказов через [GetOrderHistoryPageUseCase] с курсорной пагинацией,
 * полными метаданными списка, сохранением при сетевом сбое и очисткой при смене аккаунта.
 */
internal class CustomerOrderHistoryViewModel(
    private val origin: AccessScope,
    private val session: SessionReader,
    private val getOrderHistoryPage: GetOrderHistoryPageUseCase,
    analytics: AnalyticsTracker,
    private val pageSize: Int = OrderRepository.DEFAULT_PAGE_SIZE
) : MviViewModel<OrderHistoryUiState, OrderHistoryIntent, CustomerOrdersEffect>(
    initialState = OrderHistoryUiState(),
    screen = AnalyticsScreen("customer_order_history"),
    analyticsTracker = analytics
) {
    constructor(
        origin: AccessScope,
        session: SessionReader,
        repository: OrderRepository,
        analytics: AnalyticsTracker,
        pageSize: Int = OrderRepository.DEFAULT_PAGE_SIZE
    ) : this(
        origin = origin,
        session = session,
        getOrderHistoryPage = GetOrderHistoryPageUseCaseImpl(session = session, orders = repository),
        analytics = analytics,
        pageSize = pageSize
    )

    private var loadJob: Job? = null
    private var expired: Boolean = false
    private var nextCursor: String? = null
    private var hasNextPage: Boolean = false
    internal val resumeRefreshGate: ResumeRefreshGate = ResumeRefreshGate()

    val canLoadMore: Boolean
        get() = !expired &&
            hasNextPage &&
            nextCursor != null &&
            loadJob?.isActive != true &&
            !state.value.loadState.loading &&
            !state.value.isLoadingMore

    init {
        viewModelScope.launch {
            session.access.first { it != origin }
            expired = true
            loadJob?.cancel()
            nextCursor = null
            hasNextPage = false
            reduce { accessDeniedState() }
        }
        onIntent(OrderHistoryIntent.Refresh)
    }

    override fun onIntent(intent: OrderHistoryIntent) {
        when (intent) {
            OrderHistoryIntent.Refresh -> loadPage(afterCursor = null)
            OrderHistoryIntent.LoadNextPage -> loadNextPage()
            is OrderHistoryIntent.OpenOrder -> {
                reduce { it.copy(selectedOrderId = intent.orderId) }
                viewModelScope.launch { emitEffect(CustomerOrdersEffect.OpenOrder(intent.orderId)) }
            }
            OrderHistoryIntent.GoToCatalog -> {
                viewModelScope.launch { emitEffect(CustomerOrdersEffect.NavigateToCatalog) }
            }
        }
    }

    /** Догружает следующую страницу истории по курсору, если она доступна на сервере. */
    fun loadNextPage() {
        val cursor = nextCursor
        if (canLoadMore && cursor != null) {
            loadPage(afterCursor = cursor)
        }
    }

    private fun isAllowed(): Boolean = !expired && origin.role == UserRole.CUSTOMER && session.isCurrent(origin)

    private fun loadPage(afterCursor: String?) {
        if (!isAllowed()) {
            nextCursor = null
            hasNextPage = false
            reduce { accessDeniedState() }
            return
        }
        if (loadJob?.isActive == true) return

        val append = afterCursor != null
        reduce { current ->
            if (append) {
                current.copy(
                    loadState = current.loadState.copy(error = null),
                    isLoadingMore = true
                )
            } else {
                current.copy(
                    loadState = OrderLoadState(
                        data = current.loadState.data,
                        loading = true,
                        error = null
                    ),
                    isLoadingMore = false
                )
            }
        }
        loadJob = viewModelScope.launch {
            try {
                val result = fetchPage(afterCursor)
                if (isAllowed()) {
                    result.fold(
                        onSuccess = { page -> applyPageSuccess(page, append = append) },
                        onFailure = ::applyPageFailure
                    )
                } else {
                    reduce { accessDeniedState() }
                }
            } finally {
                if (!isAllowed()) {
                    nextCursor = null
                    hasNextPage = false
                    reduce { accessDeniedState() }
                } else {
                    reduce { current ->
                        if (current.loadState.loading || current.isLoadingMore) {
                            current.copy(
                                loadState = current.loadState.copy(loading = false),
                                isLoadingMore = false
                            )
                        } else {
                            current
                        }
                    }
                }
            }
        }
    }

    private suspend fun fetchPage(afterCursor: String?): Result<OrderHistoryPage> = try {
        getOrderHistoryPage(origin = origin, first = pageSize, afterCursor = afterCursor)
    } catch (error: IOException) {
        Result.failure(error)
    } catch (error: SecurityException) {
        Result.failure(error)
    }

    private fun applyPageSuccess(page: OrderHistoryPage, append: Boolean) {
        if (page.items.any { !it.isVisibleTo(origin) }) {
            nextCursor = null
            hasNextPage = false
            reduce { accessDeniedState() }
            return
        }
        nextCursor = page.nextCursor.takeIf { page.hasNextPage }
        hasNextPage = page.hasNextPage
        val incomingMetadata = CustomerOrderUiMapper.mapHistoryMetadata(page.metadataByOrderId)
        reduce { current ->
            val combined = mergeUniqueOrders(
                existing = if (append) current.loadState.data.orEmpty() else emptyList(),
                incoming = page.items
            )
            val validIds = combined.mapTo(HashSet(combined.size)) { it.orderId }
            val combinedMetadata = mergeMetadata(
                existing = if (append) current.metadataByOrderId else emptyMap(),
                incoming = incomingMetadata,
                validOrderIds = validIds
            )
            current.copy(
                loadState = OrderLoadState(data = combined, loading = false, error = null),
                metadataByOrderId = combinedMetadata,
                hasNextPage = page.hasNextPage,
                isLoadingMore = false
            )
        }
    }

    private fun applyPageFailure(error: Throwable) {
        val mapped = CustomerOrderUiMapper.mapError(error)
        if (mapped == OrderLoadError.NETWORK) {
            reduce { current ->
                current.copy(
                    loadState = OrderLoadState(
                        data = current.loadState.data,
                        loading = false,
                        error = mapped
                    ),
                    isLoadingMore = false
                )
            }
        } else {
            nextCursor = null
            hasNextPage = false
            reduce {
                OrderHistoryUiState(loadState = OrderLoadState(error = mapped))
            }
        }
    }

    private fun mergeUniqueOrders(existing: List<OrderSummary>, incoming: List<OrderSummary>): List<OrderSummary> {
        val merged = LinkedHashMap<String, OrderSummary>(existing.size + incoming.size)
        existing.forEach { merged[it.orderId] = it }
        incoming.forEach { merged.putIfAbsent(it.orderId, it) }
        return merged.values.toList()
    }

    private fun mergeMetadata(
        existing: Map<String, OrderListMetadata>,
        incoming: Map<String, OrderListMetadata>,
        validOrderIds: Set<String>
    ): Map<String, OrderListMetadata> {
        val merged = LinkedHashMap<String, OrderListMetadata>(existing.size + incoming.size)
        existing.forEach { (id, meta) -> if (id in validOrderIds) merged[id] = meta }
        incoming.forEach { (id, meta) -> if (id in validOrderIds) merged.putIfAbsent(id, meta) }
        return merged
    }

    private fun accessDeniedState(): OrderHistoryUiState =
        OrderHistoryUiState(loadState = OrderLoadState(error = OrderLoadError.ACCESS_DENIED))
}
