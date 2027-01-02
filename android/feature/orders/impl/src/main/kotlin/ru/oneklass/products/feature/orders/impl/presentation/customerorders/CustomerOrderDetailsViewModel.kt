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
import ru.oneklass.products.feature.orders.api.domain.model.OrderEmptyCompositionException
import ru.oneklass.products.feature.orders.api.domain.model.OrderPickupReadiness
import ru.oneklass.products.feature.orders.api.domain.model.OrderUnsupportedActionException
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.usecase.GetCustomerOrderDetailsUseCase
import ru.oneklass.products.feature.orders.api.domain.usecase.OrderShortageDecision
import ru.oneklass.products.feature.orders.api.domain.usecase.RespondToOrderShortageUseCase
import ru.oneklass.products.feature.orders.impl.domain.usecase.GetCustomerOrderDetailsUseCaseImpl
import ru.oneklass.products.feature.orders.impl.domain.usecase.RespondToOrderShortageUseCaseImpl
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadState

/**
 * MVI ViewModel карточки заказа покупателя для [OrderDetailsScreen].
 * Загружает реальные детали заказа через [GetCustomerOrderDetailsUseCase], разделяя оплату, сборку и готовность
 * к выдаче, сохраняет загруженные данные при повторном обновлении и временной сетевой ошибке и мгновенно скрывает
 * приватные данные при выходе, смене аккаунта, отказе доступа или недоступности заказа.
 */
internal class CustomerOrderDetailsViewModel(
    private val origin: AccessScope,
    private val orderId: String,
    private val session: SessionReader,
    private val getCustomerOrderDetails: GetCustomerOrderDetailsUseCase,
    private val paymentLabelProvider: OrderPaymentLabelProvider,
    analytics: AnalyticsTracker,
    private val showBackButton: Boolean = true,
    private val assemblyLabelProvider: OrderAssemblyLabelProvider = DefaultOrderAssemblyLabelProvider,
    private val respondToOrderShortage: RespondToOrderShortageUseCase = UnsupportedShortageUseCase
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
        assemblyLabelProvider = assemblyLabelProvider,
        respondToOrderShortage = RespondToOrderShortageUseCaseImpl(session = session, orders = repository)
    )

    private var loadJob: Job? = null
    private var actionJob: Job? = null
    private var latestDetails: CustomerOrderDetails? = null
    private var expired: Boolean = false
    internal val resumeRefreshGate: ResumeRefreshGate = ResumeRefreshGate()

    init {
        viewModelScope.launch {
            session.access.first { it != origin }
            expired = true
            loadJob?.cancel()
            actionJob?.cancel()
            latestDetails = null
            reduce { accessDeniedState() }
        }
        onIntent(OrderDetailsIntent.Refresh)
    }

    override fun onIntent(intent: OrderDetailsIntent) {
        when (intent) {
            OrderDetailsIntent.Back -> viewModelScope.launch { emitEffect(CustomerOrdersEffect.NavigateBack) }
            OrderDetailsIntent.Refresh -> refreshDetails()
            is OrderDetailsIntent.AcceptShortageReview ->
                handleShortageDecision(intent.orderId, OrderShortageDecision.ACCEPT)
            is OrderDetailsIntent.CancelOrder ->
                handleShortageDecision(intent.orderId, OrderShortageDecision.CANCEL)
            is OrderDetailsIntent.RequestPickupCode -> handleRequestPickupCode(intent.orderId)
            is OrderDetailsIntent.OpenStatusHistory -> Unit
        }
    }

    private fun isAllowed(): Boolean = !expired && origin.role == UserRole.CUSTOMER && session.isCurrent(origin)

    private fun refreshDetails() {
        when {
            !isAllowed() -> {
                latestDetails = null
                reduce { accessDeniedState() }
            }
            orderId.isBlank() -> {
                latestDetails = null
                reduce { unavailableState() }
            }
            loadJob?.isActive == true || actionJob?.isActive == true -> Unit
            else -> launchDetailsLoad()
        }
    }

    private fun launchDetailsLoad() {
        val current = state.value
        val preserveLoaded = current.loadState.data != null &&
            current.loadState.data.orderId == orderId &&
            current.loadState.error == null
        reduce {
            if (preserveLoaded) {
                it.copy(isRefreshing = true, refreshError = null)
            } else {
                OrderDetailsUiState(
                    loadState = OrderLoadState(loading = true),
                    expectedOrderId = orderId,
                    showBackButton = showBackButton
                )
            }
        }
        loadJob = viewModelScope.launch {
            try {
                val result = fetchDetails()
                if (isAllowed()) {
                    result.fold(
                        onSuccess = ::applyDetailsSuccess,
                        onFailure = { error -> applyDetailsFailure(error, preserveLoaded) }
                    )
                } else {
                    latestDetails = null
                    reduce { accessDeniedState() }
                }
            } finally {
                if (!isAllowed()) {
                    latestDetails = null
                    reduce { accessDeniedState() }
                } else {
                    reduce { state ->
                        if (state.loadState.loading || state.isRefreshing) {
                            state.copy(
                                loadState = state.loadState.copy(loading = false),
                                isRefreshing = false
                            )
                        } else {
                            state
                        }
                    }
                }
            }
        }
    }

    private fun handleShortageDecision(targetOrderId: String, decision: OrderShortageDecision) {
        if (!isAllowed()) {
            latestDetails = null
            reduce { accessDeniedState() }
            return
        }
        if (targetOrderId != orderId || state.value.actionInProgress || actionJob?.isActive == true) {
            return
        }
        reduce { it.copy(actionInProgress = true, actionMessage = null) }
        actionJob = viewModelScope.launch {
            try {
                val result = try {
                    respondToOrderShortage(
                        origin = origin,
                        orderId = orderId,
                        decision = decision,
                        currentDetails = latestDetails
                    )
                } catch (error: IOException) {
                    Result.failure(error)
                } catch (error: SecurityException) {
                    Result.failure(error)
                }
                if (!isAllowed()) {
                    latestDetails = null
                    reduce { accessDeniedState() }
                } else {
                    result.fold(
                        onSuccess = ::applyDetailsSuccess,
                        onFailure = { error -> applyShortageFailure(error, decision) }
                    )
                }
            } finally {
                if (!isAllowed()) {
                    latestDetails = null
                    reduce { accessDeniedState() }
                } else {
                    reduce { state ->
                        if (state.actionInProgress) state.copy(actionInProgress = false) else state
                    }
                }
            }
        }
    }

    private fun handleRequestPickupCode(targetOrderId: String) {
        val details = latestDetails
        val eligibleForCode = details != null &&
            targetOrderId == orderId &&
            details.summary.orderId == orderId &&
            details.summary.canRequestPickupCode(origin) &&
            details.pickupReadiness == OrderPickupReadiness.READY_FOR_PICKUP
        when {
            !isAllowed() -> {
                latestDetails = null
                reduce { accessDeniedState() }
            }
            !eligibleForCode -> Unit
            !details.capabilities.canIssuePickupCode -> {
                // Одноразовый код самовывоза никогда не генерируется на клиенте.
                reduce { it.copy(actionMessage = OrderActionMessage.PICKUP_CODE_UNSUPPORTED) }
            }
            details.serverIssuedPickupCode.trimmedOrNull() == null -> refreshDetails()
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
        if (!validOwnerAndId) {
            latestDetails = null
            reduce { accessDeniedState() }
            return
        }
        latestDetails = details
        reduce {
            CustomerOrderUiMapper.mapDetailsToUiState(
                details = details,
                origin = origin,
                showBackButton = showBackButton,
                paymentLabelProvider = paymentLabelProvider,
                assemblyLabelProvider = assemblyLabelProvider
            )
        }
    }

    private fun applyDetailsFailure(error: Throwable, preserveLoaded: Boolean) {
        val mapped = CustomerOrderUiMapper.mapError(error)
        if (mapped == OrderLoadError.NETWORK && preserveLoaded) {
            reduce { current ->
                current.copy(isRefreshing = false, refreshError = OrderLoadError.NETWORK)
            }
        } else {
            latestDetails = null
            reduce { errorState(mapped) }
        }
    }

    private fun applyShortageFailure(error: Throwable, decision: OrderShortageDecision) {
        when (error) {
            is SecurityException -> {
                latestDetails = null
                reduce { accessDeniedState() }
            }
            is OrderUnsupportedActionException -> {
                val message = if (decision == OrderShortageDecision.ACCEPT) {
                    OrderActionMessage.SHORTAGE_ACCEPT_UNSUPPORTED
                } else {
                    OrderActionMessage.ORDER_CANCEL_UNSUPPORTED
                }
                reduce { it.copy(actionInProgress = false, actionMessage = message) }
            }
            is OrderEmptyCompositionException -> {
                reduce {
                    it.copy(
                        actionInProgress = false,
                        actionMessage = OrderActionMessage.SHORTAGE_EMPTY_COMPOSITION
                    )
                }
            }
            is IOException -> {
                reduce { it.copy(actionInProgress = false, actionMessage = OrderActionMessage.NETWORK_ERROR) }
            }
            else -> {
                reduce { it.copy(actionInProgress = false, actionMessage = OrderActionMessage.ACTION_UNAVAILABLE) }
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

    private companion object {
        val UnsupportedShortageUseCase: RespondToOrderShortageUseCase = object : RespondToOrderShortageUseCase {
            override suspend fun invoke(
                origin: AccessScope,
                orderId: String,
                decision: OrderShortageDecision,
                currentDetails: CustomerOrderDetails?
            ): Result<CustomerOrderDetails> = Result.failure(
                OrderUnsupportedActionException("Shortage action is not supported on this server")
            )
        }
    }
}
