package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.lifecycle.viewModelScope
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
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadState

/** Одноразовые навигационные эффекты экранов истории и деталей заказов (D3). */
internal sealed interface CustomerOrdersEffect : UiEffect {
    data class OpenOrder(val orderId: String) : CustomerOrdersEffect

    data object NavigateToCatalog : CustomerOrdersEffect

    data object NavigateBack : CustomerOrdersEffect
}

/**
 * MVI ViewModel истории заказов покупателя (D3) для [OrderHistoryScreen].
 * Читает реальные страницы заказов из [OrderRepository] с курсорной пагинацией,
 * сохранением списка при временном сетевом сбое и мгновенной очисткой при смене аккаунта.
 */
internal class CustomerOrderHistoryViewModel(
    private val origin: AccessScope,
    private val session: SessionReader,
    private val repository: OrderRepository,
    analytics: AnalyticsTracker,
    private val pageSize: Int = OrderRepository.DEFAULT_PAGE_SIZE
) : MviViewModel<OrderHistoryUiState, OrderHistoryIntent, CustomerOrdersEffect>(
    initialState = OrderHistoryUiState(),
    screen = AnalyticsScreen("customer_order_history"),
    analyticsTracker = analytics
) {
    private var loadJob: Job? = null
    private var expired: Boolean = false
    private var nextCursor: String? = null
    private var hasNextPage: Boolean = false

    val canLoadMore: Boolean
        get() = !expired && hasNextPage && nextCursor != null && !state.value.loadState.loading

    init {
        viewModelScope.launch {
            session.access.first { it != origin }
            expired = true
            loadJob?.cancel()
            nextCursor = null
            hasNextPage = false
            reduce { OrderHistoryUiState(loadState = OrderLoadState(error = OrderLoadError.ACCESS_DENIED)) }
        }
        onIntent(OrderHistoryIntent.Refresh)
    }

    override fun onIntent(intent: OrderHistoryIntent) {
        when (intent) {
            OrderHistoryIntent.Refresh -> loadPage(afterCursor = null)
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
            reduce { OrderHistoryUiState(loadState = OrderLoadState(error = OrderLoadError.ACCESS_DENIED)) }
            return
        }
        if (loadJob?.isActive == true) return

        reduce { current ->
            current.copy(
                loadState = OrderLoadState(
                    data = current.loadState.data,
                    loading = true,
                    error = null
                )
            )
        }
        loadJob = viewModelScope.launch {
            val result = repository.historyPage(first = pageSize, afterCursor = afterCursor)
            if (isAllowed()) {
                result.fold(
                    onSuccess = { page -> applyPageSuccess(page, append = afterCursor != null) },
                    onFailure = ::applyPageFailure
                )
            } else {
                reduce { OrderHistoryUiState(loadState = OrderLoadState(error = OrderLoadError.ACCESS_DENIED)) }
            }
        }
    }

    private fun applyPageSuccess(page: OrderHistoryPage, append: Boolean) {
        if (page.items.any { !it.isVisibleTo(origin) }) {
            nextCursor = null
            hasNextPage = false
            reduce { OrderHistoryUiState(loadState = OrderLoadState(error = OrderLoadError.ACCESS_DENIED)) }
            return
        }
        nextCursor = page.nextCursor.takeIf { page.hasNextPage }
        hasNextPage = page.hasNextPage
        reduce { current ->
            val combined = mergeUniqueOrders(
                existing = if (append) current.loadState.data.orEmpty() else emptyList(),
                incoming = page.items
            )
            current.copy(loadState = OrderLoadState(data = combined, loading = false, error = null))
        }
    }

    private fun applyPageFailure(error: Throwable) {
        val mapped = CustomerOrderUiMapper.mapError(error)
        reduce { current ->
            val preserved = if (mapped == OrderLoadError.NETWORK) current.loadState.data else null
            current.copy(loadState = OrderLoadState(data = preserved, loading = false, error = mapped))
        }
    }

    private fun mergeUniqueOrders(existing: List<OrderSummary>, incoming: List<OrderSummary>): List<OrderSummary> {
        val merged = LinkedHashMap<String, OrderSummary>(existing.size + incoming.size)
        existing.forEach { merged[it.orderId] = it }
        incoming.forEach { merged.putIfAbsent(it.orderId, it) }
        return merged.values.toList()
    }
}
