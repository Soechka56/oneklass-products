package ru.oneklass.products.feature.cart.impl.presentation.basket

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.mvi.MviViewModel
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartLineIssue
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot
import ru.oneklass.products.feature.cart.api.domain.repository.CartQuantity
import ru.oneklass.products.feature.cart.api.domain.repository.CartReader
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository
import ru.oneklass.products.feature.cart.api.domain.usecase.ClearCartUseCase
import ru.oneklass.products.feature.cart.api.domain.usecase.SetCartQuantityUseCase
import ru.oneklass.products.feature.cart.impl.domain.usecase.CartUpdateInProgress

class CartViewModel(
    private val session: SessionReader,
    private val cartReader: CartReader,
    private val cartRepository: CartRepository,
    private val setCartQuantity: SetCartQuantityUseCase,
    private val clearCart: ClearCartUseCase,
    analytics: AnalyticsTracker,
    private val messageProvider: CartMessageProvider = DefaultCartMessageProvider,
    private val storeLabelResolver: (StoreId?) -> String? = { it?.value }
) : MviViewModel<CartUiState, CartIntent, CartEffect>(
    initialState = CartUiState(),
    screen = AnalyticsScreen("cart_basket"),
    analyticsTracker = analytics
) {
    private val inFlightLineJobs = LinkedHashMap<String, Job>()
    private val updatingVariantIds = LinkedHashSet<String>()
    private val lineErrors = LinkedHashMap<String, LineErrorState>()
    private val unacknowledgedPriorPrices = LinkedHashMap<String, Money>()
    private val acknowledgedPrices = LinkedHashMap<String, Money>()

    private var clearCartJob: Job? = null
    private var checkoutReviewJob: Job? = null
    private var latestConfirmedSnapshot: CartSnapshot? = null
    private var changesReviewSnapshot: CartSnapshot? = null
    private var changesSheet: CartChangesUiState? = null
    private var changesRevisionCounter: Long = 0L
    private var selectedFulfillment: FulfillmentType = FulfillmentType.PICKUP
    private var isClearConfirmationVisible: Boolean = false
    private var isClearingCart: Boolean = false
    private var screenErrorMessage: String? = null
    private var hadCustomerSession: Boolean = false

    init {
        viewModelScope.launch {
            cartReader.cart.collect { snapshot ->
                handleSnapshotReceived(snapshot)
            }
        }
        viewModelScope.launch {
            session.access.collectLatest { scope ->
                handleSessionChanged(scope)
            }
        }
    }

    override fun onIntent(intent: CartIntent) {
        when (intent) {
            CartIntent.NavigateToCatalog -> viewModelScope.launch { emitEffect(CartEffect.NavigateToCatalog) }
            is CartIntent.SelectFulfillment -> {
                if (state.value.capabilities.canSelectFulfillment && !isClearingCart) {
                    selectedFulfillment = intent.fulfillment
                    rebuildState(session.access.value)
                }
            }
            CartIntent.ChangeStore -> {
                if (state.value.capabilities.canChangeStore && !isClearingCart) {
                    viewModelScope.launch { emitEffect(CartEffect.OpenStorePicker) }
                }
            }
            is CartIntent.SetLineQuantity -> mutateLine(intent.lineId, intent.variantId, intent.quantity)
            is CartIntent.RemoveLine -> mutateLine(intent.lineId, intent.variantId, 0)
            is CartIntent.RetryLineSave -> mutateLine(intent.lineId, intent.variantId, intent.quantity)
            else -> handleClearAndReviewIntent(intent)
        }
    }

    private fun handleClearAndReviewIntent(intent: CartIntent) {
        when (intent) {
            CartIntent.RequestClearCart -> {
                if (canClearCart(state.value)) {
                    isClearConfirmationVisible = true
                    rebuildState(session.access.value)
                }
            }
            CartIntent.DismissClearCart -> {
                isClearConfirmationVisible = false
                rebuildState(session.access.value)
            }
            CartIntent.ConfirmClearCart -> confirmClearCart()
            CartIntent.ProceedToCheckout -> proceedToCheckout()
            is CartIntent.SetChangesConsent -> updateChangesConsent(intent.revision, intent.consented)
            is CartIntent.ConfirmChanges -> confirmChanges(intent.revision)
            CartIntent.DismissChanges -> {
                if (changesSheet?.isSubmitting != true) {
                    changesSheet = null
                    changesReviewSnapshot = null
                    rebuildState(session.access.value)
                }
            }
            else -> Unit
        }
    }

    private fun updateChangesConsent(revision: String, consented: Boolean) {
        val sheet = changesSheet
        if (sheet != null && sheet.revision == revision && canInvokeChangesConsent(sheet)) {
            changesSheet = sheet.copy(
                consentedRevision = if (consented) revision else null,
                errorMessage = null
            )
            rebuildState(session.access.value)
        }
    }

    private suspend fun handleSessionChanged(scope: AccessScope?) {
        cancelActiveOperations()
        val storeId = scope?.activeStoreId
        if (scope == null || scope.role != UserRole.CUSTOMER || storeId == null) {
            val shouldClearStorage = scope == null && hadCustomerSession
            hadCustomerSession = false
            reduce { CartUiState() }
            if (shouldClearStorage) {
                cartRepository.clearLocalSession()
            }
            return
        }

        hadCustomerSession = true
        val existing = cartReader.cart.value
        if (CartUiMapper.snapshotMatchesScope(existing, scope.userId, storeId)) {
            latestConfirmedSnapshot = existing
            recordUnacknowledgedPrices(existing)
        }
        rebuildState(scope)

        val syncResult = cartRepository.sync()
        if (!session.isCurrent(scope)) return
        syncResult.fold(
            onSuccess = { snapshot ->
                if (CartUiMapper.snapshotMatchesScope(snapshot, scope.userId, storeId)) {
                    latestConfirmedSnapshot = snapshot
                    recordUnacknowledgedPrices(snapshot)
                    screenErrorMessage = null
                    rebuildState(scope)
                }
            },
            onFailure = { error ->
                if (error is CancellationException) throw error
                screenErrorMessage = messageProvider.syncErrorMessage(error)
                rebuildState(scope)
            }
        )
    }

    private fun handleSnapshotReceived(snapshot: CartSnapshot) {
        val current = activeCustomerScope
        val storeId = current?.activeStoreId
        if (current != null && storeId != null) {
            if (snapshot.scope == null && snapshot.lines.isEmpty()) {
                latestConfirmedSnapshot = null
                unacknowledgedPriorPrices.clear()
                acknowledgedPrices.clear()
                lineErrors.clear()
                rebuildState(current)
            } else if (CartUiMapper.snapshotMatchesScope(snapshot, current.userId, storeId)) {
                latestConfirmedSnapshot = snapshot
                recordUnacknowledgedPrices(snapshot)
                val presentVariants = snapshot.lines.mapTo(HashSet()) { it.variantId }
                unacknowledgedPriorPrices.keys.retainAll(presentVariants)
                acknowledgedPrices.keys.retainAll(presentVariants)
                lineErrors.keys.retainAll(presentVariants)
                rebuildState(current)
            }
        }
    }

    private fun mutateLine(lineId: String, variantId: String, targetQuantity: Int) {
        val origin = activeCustomerScope
        if (origin == null || !canStartLineMutation(lineId, variantId, targetQuantity)) return

        updatingVariantIds.add(variantId)
        lineErrors.remove(variantId)
        screenErrorMessage = null
        rebuildState(origin)

        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext.job
            try {
                val result = setCartQuantity(origin, CartQuantity(variantId, targetQuantity))
                if (session.isCurrent(origin)) {
                    result.fold(
                        onSuccess = { confirmed ->
                            lineErrors.remove(variantId)
                            if (confirmed.quantity == 0) {
                                unacknowledgedPriorPrices.remove(variantId)
                                acknowledgedPrices.remove(variantId)
                            }
                        },
                        onFailure = { error ->
                            if (error is CancellationException) throw error
                            handleLineMutationFailure(origin, variantId, targetQuantity, error)
                        }
                    )
                }
            } finally {
                if (inFlightLineJobs[variantId] === currentJob) {
                    inFlightLineJobs.remove(variantId)
                    updatingVariantIds.remove(variantId)
                    if (session.isCurrent(origin)) {
                        rebuildState(origin)
                    }
                }
            }
        }
        inFlightLineJobs[variantId] = job
        job.start()
    }

    private fun canStartLineMutation(lineId: String, variantId: String, targetQuantity: Int): Boolean {
        // Отбрасываем устаревшие интенты, если lineId больше не совпадает с подтверждённой строкой.
        val confirmedLine = state.value.lines.firstOrNull { it.lineId == lineId && it.variantId == variantId }
        return targetQuantity >= 0 &&
            !isClearingCart &&
            state.value.capabilities.canEditLines &&
            confirmedLine != null &&
            confirmedLine.canEdit &&
            !confirmedLine.isUpdating &&
            variantId !in updatingVariantIds &&
            inFlightLineJobs[variantId]?.isActive != true
    }

    private fun handleLineMutationFailure(
        origin: AccessScope,
        variantId: String,
        targetQuantity: Int,
        error: Throwable
    ) {
        if (error is CartUpdateInProgress) return
        val cartError = error as? CartOperationException
        val confirmedLine = latestConfirmedSnapshot?.lineForVariant(variantId)
        when (cartError?.reason) {
            CartErrorReason.CHECKOUT_NOT_FOUND,
            CartErrorReason.UNAUTHORIZED,
            CartErrorReason.FORBIDDEN -> {
                screenErrorMessage = messageProvider.lineErrorMessage(error)
            }
            CartErrorReason.INSUFFICIENT_STOCK -> {
                val available = cartError.availableQuantity ?: confirmedLine?.quantityAvailable
                lineErrors[variantId] = LineErrorState(
                    message = messageProvider.lineErrorMessage(error),
                    retryQuantity = null,
                    availabilityOverride = CartLineAvailability.LowStock(availableQuantity = available)
                )
            }
            CartErrorReason.QUANTITY_LIMIT_EXCEEDED -> {
                val limit = cartError.availableQuantity ?: confirmedLine?.quantity
                lineErrors[variantId] = LineErrorState(
                    message = messageProvider.lineErrorMessage(error),
                    retryQuantity = null,
                    availabilityOverride = CartLineAvailability.LowStock(availableQuantity = limit)
                )
            }
            CartErrorReason.VARIANT_UNAVAILABLE -> {
                lineErrors[variantId] = LineErrorState(
                    message = messageProvider.lineErrorMessage(error),
                    retryQuantity = null,
                    availabilityOverride = CartLineAvailability.Unavailable
                )
            }
            else -> {
                if (confirmedLine != null) {
                    lineErrors[variantId] = LineErrorState(
                        message = messageProvider.lineErrorMessage(error),
                        retryQuantity = targetQuantity
                    )
                } else {
                    screenErrorMessage = messageProvider.lineErrorMessage(error)
                }
            }
        }
        rebuildState(origin)
    }

    private fun confirmClearCart() {
        val origin = activeCustomerScope ?: return
        if (!canClearCart(state.value) || clearCartJob?.isActive == true) return

        isClearConfirmationVisible = false
        isClearingCart = true
        screenErrorMessage = null
        rebuildState(origin)

        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext.job
            try {
                val result = clearCart(origin)
                if (!session.isCurrent(origin)) return@launch
                result.fold(
                    onSuccess = { cleared ->
                        latestConfirmedSnapshot = cleared
                        lineErrors.clear()
                        unacknowledgedPriorPrices.clear()
                        acknowledgedPrices.clear()
                        changesSheet = null
                        changesReviewSnapshot = null
                    },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        if (error !is CartUpdateInProgress) {
                            screenErrorMessage = messageProvider.clearCartErrorMessage(error)
                        }
                    }
                )
            } finally {
                if (clearCartJob === currentJob) {
                    clearCartJob = null
                    isClearingCart = false
                    if (session.isCurrent(origin)) {
                        rebuildState(origin)
                    }
                }
            }
        }
        clearCartJob = job
        job.start()
    }

    private fun proceedToCheckout() {
        val origin = activeCustomerScope
        if (origin == null || resolveCheckoutBlockReason(state.value) != null || checkoutReviewJob?.isActive == true) {
            return
        }

        val baselineSnapshot = latestConfirmedSnapshot
        screenErrorMessage = null
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext.job
            try {
                val synced = cartRepository.sync()
                if (session.isCurrent(origin)) {
                    synced.fold(
                        onSuccess = { fresh ->
                            latestConfirmedSnapshot = fresh
                            recordUnacknowledgedPrices(fresh)
                            val pendingChanges = CartUiMapper.buildChangesState(
                                CartChangesDiffInput(
                                    baselineSnapshot = baselineSnapshot,
                                    freshSnapshot = fresh,
                                    unacknowledgedPriorPrices = unacknowledgedPriorPrices,
                                    acknowledgedPrices = acknowledgedPrices,
                                    includeSnapshotPriorPrices = true,
                                    revision = "rev-${++changesRevisionCounter}",
                                    previousConsentRevision = null,
                                    messageProvider = messageProvider
                                )
                            )
                            if (pendingChanges != null) {
                                changesSheet = pendingChanges
                                changesReviewSnapshot = fresh
                                rebuildState(origin)
                            } else if (fresh.lines.isNotEmpty()) {
                                rebuildState(origin)
                                emitEffect(CartEffect.OpenCheckout(selectedFulfillment))
                            } else {
                                rebuildState(origin)
                            }
                        },
                        onFailure = { error ->
                            if (error is CancellationException) throw error
                            screenErrorMessage = messageProvider.syncErrorMessage(error)
                            rebuildState(origin)
                        }
                    )
                }
            } finally {
                if (checkoutReviewJob === currentJob) {
                    checkoutReviewJob = null
                }
            }
        }
        checkoutReviewJob = job
        job.start()
    }

    private fun confirmChanges(revision: String) {
        val origin = activeCustomerScope
        val sheet = changesSheet
        val canConfirm = origin != null &&
            sheet != null &&
            sheet.revision == revision &&
            sheet.canConfirm &&
            checkoutReviewJob?.isActive != true
        if (!canConfirm) return

        val reviewBaseline = changesReviewSnapshot ?: latestConfirmedSnapshot
        changesSheet = sheet.copy(isSubmitting = true, errorMessage = null)
        rebuildState(origin)

        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext.job
            try {
                val synced = cartRepository.sync()
                if (session.isCurrent(origin)) {
                    synced.fold(
                        onSuccess = { confirmed ->
                            latestConfirmedSnapshot = confirmed
                            val furtherChanges = CartUiMapper.buildChangesState(
                                CartChangesDiffInput(
                                    baselineSnapshot = reviewBaseline,
                                    freshSnapshot = confirmed,
                                    unacknowledgedPriorPrices = emptyMap(),
                                    acknowledgedPrices = emptyMap(),
                                    includeSnapshotPriorPrices = false,
                                    revision = "rev-${++changesRevisionCounter}",
                                    previousConsentRevision = sheet.consentedRevision,
                                    messageProvider = messageProvider
                                )
                            )
                            if (furtherChanges != null) {
                                recordUnacknowledgedPrices(confirmed)
                                changesSheet = furtherChanges
                                changesReviewSnapshot = confirmed
                                rebuildState(origin)
                            } else {
                                unacknowledgedPriorPrices.clear()
                                acknowledgedPrices.clear()
                                confirmed.lines.forEach { acknowledgedPrices[it.variantId] = it.unitPrice }
                                changesSheet = null
                                changesReviewSnapshot = null
                                rebuildState(origin)
                                if (confirmed.lines.isNotEmpty()) {
                                    emitEffect(CartEffect.OpenCheckout(selectedFulfillment))
                                }
                            }
                        },
                        onFailure = { error ->
                            if (error is CancellationException) throw error
                            changesSheet = sheet.copy(
                                isSubmitting = false,
                                errorMessage = messageProvider.syncErrorMessage(error)
                            )
                            rebuildState(origin)
                        }
                    )
                }
            } finally {
                if (checkoutReviewJob === currentJob) {
                    checkoutReviewJob = null
                }
            }
        }
        checkoutReviewJob = job
        job.start()
    }

    private fun cancelActiveOperations() {
        inFlightLineJobs.values.forEach { it.cancel() }
        inFlightLineJobs.clear()
        clearCartJob?.cancel()
        clearCartJob = null
        checkoutReviewJob?.cancel()
        checkoutReviewJob = null
        updatingVariantIds.clear()
        lineErrors.clear()
        unacknowledgedPriorPrices.clear()
        acknowledgedPrices.clear()
        latestConfirmedSnapshot = null
        changesReviewSnapshot = null
        changesSheet = null
        isClearConfirmationVisible = false
        isClearingCart = false
        screenErrorMessage = null
    }

    private fun rebuildState(scope: AccessScope?) {
        val isCustomerWithStore = scope != null && scope.role == UserRole.CUSTOMER && scope.activeStoreId != null
        val storeName = if (isCustomerWithStore) storeLabelResolver(scope.activeStoreId) else null
        val projected = CartUiMapper.mapState(
            CartUiProjectionInput(
                snapshot = if (isCustomerWithStore) latestConfirmedSnapshot else null,
                storeName = storeName,
                fulfillment = selectedFulfillment,
                updatingVariantIds = updatingVariantIds.toSet(),
                lineErrors = lineErrors.toMap(),
                unacknowledgedPriorPrices = unacknowledgedPriorPrices.toMap(),
                acknowledgedPrices = acknowledgedPrices.toMap(),
                isClearConfirmationVisible = isClearConfirmationVisible,
                isClearingCart = isClearingCart,
                screenErrorMessage = screenErrorMessage,
                changesSheet = changesSheet,
                isCustomerWithStore = isCustomerWithStore
            )
        )
        reduce { projected }
    }

    private fun recordUnacknowledgedPrices(snapshot: CartSnapshot) {
        for (line in snapshot.lines) {
            val acknowledged = acknowledgedPrices[line.variantId]
            if (acknowledged != null && acknowledged != line.unitPrice) {
                acknowledgedPrices.remove(line.variantId)
                unacknowledgedPriorPrices.putIfAbsent(line.variantId, acknowledged)
            } else if (acknowledged == null) {
                val prior = line.priorUnitPrice
                    ?: line.issues.filterIsInstance<CartLineIssue.PriceChanged>().firstOrNull()?.previousUnitPrice
                if (prior != null && prior != line.unitPrice) {
                    unacknowledgedPriorPrices.putIfAbsent(line.variantId, prior)
                }
            }
        }
    }

    private val activeCustomerScope: AccessScope?
        get() = session.access.value?.takeIf { scope ->
            scope.role == UserRole.CUSTOMER && scope.activeStoreId != null
        }
}
