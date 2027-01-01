package ru.oneklass.products.feature.orders.impl.presentation

import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.mvi.MviViewModel
import ru.oneklass.products.core.common.mvi.UiIntent
import ru.oneklass.products.core.common.mvi.UiState
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.UserRole

internal enum class OrderLoadError {
    NETWORK,
    ACCESS_DENIED,
    UNAVAILABLE
}

internal data class OrderLoadState<T : Any>(
    val data: T? = null,
    val loading: Boolean = false,
    val error: OrderLoadError? = null
) : UiState

internal data object RefreshOrders : UiIntent

internal abstract class OrderLoadViewModel<T : Any>(
    screen: AnalyticsScreen,
    analytics: AnalyticsTracker,
    private val session: SessionReader,
    private val origin: AccessScope,
    private val keepHistory: Boolean,
    private val load: suspend (AccessScope) -> Result<T>
) : MviViewModel<OrderLoadState<T>, RefreshOrders, Nothing>(OrderLoadState(), screen, analytics) {
    private var active: Job? = null
    private var expired = false

    init {
        viewModelScope.launch {
            session.access.first { it != origin }
            expired = true
            active?.cancel()
            reduce { OrderLoadState(error = OrderLoadError.ACCESS_DENIED) }
        }
        onIntent(RefreshOrders)
    }

    final override fun onIntent(intent: RefreshOrders) {
        viewModelScope.launch {
            if (active == null) refresh()
        }
    }

    private fun allowed(): Boolean = !expired && origin.role == UserRole.CUSTOMER && session.isCurrent(origin)

    private suspend fun refresh() {
        if (!allowed()) {
            reduce { OrderLoadState(error = OrderLoadError.ACCESS_DENIED) }
            return
        }
        active = currentCoroutineContext().job
        try {
            reduce { OrderLoadState(data = it.data.takeIf { keepHistory }, loading = true) }
            val result = fetch()
            currentCoroutineContext().ensureActive()
            if (allowed()) {
                reduce { previous -> result.fold({ OrderLoadState(data = it) }, { previous.failure(it) }) }
            }
        } finally {
            active = null
            val valid = allowed()
            reduce { if (valid) it.copy(loading = false) else OrderLoadState(error = OrderLoadError.ACCESS_DENIED) }
        }
    }

    private suspend fun fetch(): Result<T> = try {
        load(origin)
    } catch (error: IOException) {
        Result.failure(error)
    } catch (error: SecurityException) {
        Result.failure(error)
    }

    private fun OrderLoadState<T>.failure(error: Throwable): OrderLoadState<T> = when (error) {
        is SecurityException -> OrderLoadState(error = OrderLoadError.ACCESS_DENIED)
        is IOException -> OrderLoadState(data = data.takeIf { keepHistory }, error = OrderLoadError.NETWORK)
        else -> OrderLoadState(error = OrderLoadError.UNAVAILABLE)
    }
}
