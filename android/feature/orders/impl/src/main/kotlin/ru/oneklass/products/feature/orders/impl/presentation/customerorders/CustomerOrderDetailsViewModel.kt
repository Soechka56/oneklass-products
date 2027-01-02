package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.mvi.MviViewModel
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.usecase.GetCustomerOrderDetailsUseCase
import ru.oneklass.products.feature.orders.impl.domain.usecase.GetCustomerOrderDetailsUseCaseImpl
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadState

/**
 * MVI ViewModel карточки заказа покупателя для [OrderDetailsScreen].
 * Загружает реальные детали заказа через [GetCustomerOrderDetailsUseCase], разделяя оплату, сборку и готовность
 * к выдаче, и скрывает данные при выходе, смене аккаунта или отказе доступа.
 */
internal class CustomerOrderDetailsViewModel(
    private val origin: AccessScope,
    private val orderId: String,
    private val session: SessionReader,
    private val getCustomerOrderDetails: GetCustomerOrderDetailsUseCase,
    private val paymentLabelProvider: OrderPaymentLabelProvider,
    analytics: AnalyticsTracker,
    private val showBackButton: Boolean = true,
    private val assemblyLabelProvider: OrderAssemblyLabelProvider = DefaultOrderAssemblyLabelProvider
) : MviViewModel<OrderDetailsUiState, OrderDetailsIntent, CustomerOrdersEffect>(
    initialState = OrderDetailsUiState(
        expectedOrderId = orderId,
        showBackButton = showBackButton
    ),
    screen = AnalyticsScreen("customer_order_details"),
    analyticsTracker = analytics
) {
    constructor(
        origin: AccessScope,
        orderId: String,
        session: SessionReader,
        repository: OrderRepository,
        paymentLabelProvider: OrderPaymentLabelProvider,
        analytics: AnalyticsTracker,
        showBackButton: Boolean = true,
        assemblyLabelProvider: OrderAssemblyLabelProvider = DefaultOrderAssemblyLabelProvider
    ) : this(
        origin = origin,
        orderId = orderId,
        session = session,
        getCustomerOrderDetails = GetCustomerOrderDetailsUseCaseImpl(session = session, orders = repository),
        paymentLabelProvider = paymentLabelProvider,
        analytics = analytics,
        showBackButton = showBackButton,
        assemblyLabelProvider = assemblyLabelProvider
    )

    private var loadJob: Job? = null
    private var expired: Boolean = false

    init {
        viewModelScope.launch {
            session.access.first { it != origin }
            expired = true
            loadJob?.cancel()
            reduce { accessDeniedState() }
        }
        onIntent(OrderDetailsIntent.Refresh)
    }

    override fun onIntent(intent: OrderDetailsIntent) {
        when (intent) {
            OrderDetailsIntent.Back -> viewModelScope.launch { emitEffect(CustomerOrdersEffect.NavigateBack) }
            OrderDetailsIntent.Refresh -> refreshDetails()
            is OrderDetailsIntent.AcceptShortageReview,
            is OrderDetailsIntent.CancelOrder,
            is OrderDetailsIntent.RequestPickupCode,
            is OrderDetailsIntent.OpenStatusHistory -> {
                // Серверные мутации недобора, отмены и выдачи одноразового кода не поддерживаются стендом Saleor.
                Unit
            }
        }
    }

    private fun isAllowed(): Boolean = !expired && origin.role == UserRole.CUSTOMER && session.isCurrent(origin)

    private fun refreshDetails() {
        when {
            !isAllowed() -> reduce { accessDeniedState() }
            orderId.isBlank() -> reduce { unavailableState() }
            loadJob?.isActive == true -> Unit
            else -> launchDetailsLoad()
        }
    }

    private fun launchDetailsLoad() {
        reduce {
            OrderDetailsUiState(
                loadState = OrderLoadState(loading = true),
                expectedOrderId = orderId,
                showBackButton = showBackButton
            )
        }
        loadJob = viewModelScope.launch {
            try {
                val result = fetchDetails()
                if (isAllowed()) {
                    result.fold(
                        onSuccess = ::applyDetailsSuccess,
                        onFailure = { error ->
                            reduce { errorState(CustomerOrderUiMapper.mapError(error)) }
                        }
                    )
                } else {
                    reduce { accessDeniedState() }
                }
            } finally {
                if (!isAllowed()) {
                    reduce { accessDeniedState() }
                } else {
                    reduce { current ->
                        if (current.loadState.loading) {
                            current.copy(loadState = current.loadState.copy(loading = false))
                        } else {
                            current
                        }
                    }
                }
            }
        }
    }

    private suspend fun fetchDetails(): Result<CustomerOrderDetails> = try {
        getCustomerOrderDetails(origin = origin, orderId = orderId)
    } catch (error: IOException) {
        Result.failure(error)
    } catch (error: SecurityException) {
        Result.failure(error)
    }

    private fun applyDetailsSuccess(details: CustomerOrderDetails) {
        val validOwnerAndId = details.summary.orderId == orderId && details.summary.isVisibleTo(origin)
        reduce {
            if (!validOwnerAndId) {
                accessDeniedState()
            } else {
                CustomerOrderUiMapper.mapDetailsToUiState(
                    details = details,
                    origin = origin,
                    showBackButton = showBackButton,
                    paymentLabelProvider = paymentLabelProvider,
                    assemblyLabelProvider = assemblyLabelProvider
                )
            }
        }
    }

    private fun errorState(error: OrderLoadError): OrderDetailsUiState = OrderDetailsUiState(
        loadState = OrderLoadState(error = error),
        expectedOrderId = orderId,
        showBackButton = showBackButton
    )

    private fun accessDeniedState(): OrderDetailsUiState = errorState(OrderLoadError.ACCESS_DENIED)

    private fun unavailableState(): OrderDetailsUiState = errorState(OrderLoadError.UNAVAILABLE)
}
