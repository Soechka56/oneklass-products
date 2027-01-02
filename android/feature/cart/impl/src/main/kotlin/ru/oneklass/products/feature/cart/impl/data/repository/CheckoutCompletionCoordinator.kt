package ru.oneklass.products.feature.cart.impl.data.repository

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutCompletionOutcome
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutOrderRecoveryResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentReadiness
import ru.oneklass.products.feature.cart.impl.data.api.SaleorCheckoutFlowQuery
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutCompleteResponseDto
import ru.oneklass.products.feature.cart.impl.data.mapper.SaleorCheckoutMapper

internal class CheckoutCompletionCoordinator(
    private val client: SaleorGraphQlClient,
    private val checkoutIdStore: CheckoutIdStore,
    private val loadFlow: suspend () -> Result<CheckoutFlowState>,
    private val readLastFlow: suspend (CartScopeKey) -> CheckoutFlowState?,
    private val clearCachedFlow: suspend (CartScopeKey) -> Unit,
    private val ensureSessionCurrent: suspend (AccessScope) -> Unit,
    private val onOrderConfirmed: suspend (CartScopeKey) -> Unit
) {
    private val completionMutexes = ConcurrentHashMap<CartScopeKey, Mutex>()
    private val trackingMutex = Mutex()
    private val pendingVerificationScopes = HashSet<CartScopeKey>()
    private val lastConfirmedByScope = LinkedHashMap<CartScopeKey, Pair<String, CheckoutCompletionOutcome.Confirmed>>()

    suspend fun completeCheckout(
        origin: AccessScope,
        scope: CartScopeKey,
        readLocalCheckoutId: suspend () -> String?
    ): Result<CheckoutCompletionOutcome> {
        val initialCheckoutId = readLocalCheckoutId()
        return completionMutexes.computeIfAbsent(scope) { Mutex() }.withLock {
            executeCompleteLocked(origin, scope, initialCheckoutId, readLocalCheckoutId)
        }
    }

    suspend fun verifySubmittedOrder(
        origin: AccessScope,
        scope: CartScopeKey,
        readLocalCheckoutId: suspend () -> String?
    ): Result<CheckoutOrderRecoveryResult> = completionMutexes.computeIfAbsent(scope) { Mutex() }.withLock {
        ensureSessionCurrent(origin)
        val checkoutId = readLocalCheckoutId()
        if (checkoutId == null) {
            Result.success(CheckoutOrderRecoveryResult.NotFound)
        } else {
            verifyByOrdersThenCheckout(origin, scope, checkoutId)
        }
    }

    suspend fun clearAll() {
        trackingMutex.withLock {
            pendingVerificationScopes.clear()
            lastConfirmedByScope.clear()
        }
    }

    suspend fun clearUser(userId: UserId) {
        trackingMutex.withLock {
            pendingVerificationScopes.removeAll { it.userId == userId }
            lastConfirmedByScope.keys.removeAll { it.userId == userId }
        }
    }

    suspend fun clearScope(scope: CartScopeKey) {
        trackingMutex.withLock {
            pendingVerificationScopes.remove(scope)
        }
    }

    suspend fun onCheckoutUpdated(scope: CartScopeKey, checkoutId: String) {
        trackingMutex.withLock {
            val previousConfirmedId = lastConfirmedByScope[scope]?.first
            if (previousConfirmedId != null && previousConfirmedId != checkoutId) {
                lastConfirmedByScope.remove(scope)
            }
        }
    }

    private suspend fun executeCompleteLocked(
        origin: AccessScope,
        scope: CartScopeKey,
        initialCheckoutId: String?,
        readLocalCheckoutId: suspend () -> String?
    ): Result<CheckoutCompletionOutcome> {
        ensureSessionCurrent(origin)
        val alreadyConfirmed = trackingMutex.withLock {
            initialCheckoutId?.let { id ->
                lastConfirmedByScope[scope]?.takeIf { (confirmedId, _) -> confirmedId == id }?.second
            }
        }
        val checkoutId = if (alreadyConfirmed == null) readLocalCheckoutId() else null
        val isPendingVerification = checkoutId != null && trackingMutex.withLock { scope in pendingVerificationScopes }
        return when {
            alreadyConfirmed != null -> Result.success(alreadyConfirmed)
            checkoutId == null -> Result.failure(
                CartOperationException(CartErrorReason.CHECKOUT_NOT_FOUND, "No active checkout found for scope")
            )
            isPendingVerification -> handlePendingVerification(origin, scope, checkoutId)
            else -> runVerifiedCheckoutComplete(origin, scope, checkoutId, readLocalCheckoutId)
        }
    }

    private suspend fun runVerifiedCheckoutComplete(
        origin: AccessScope,
        scope: CartScopeKey,
        checkoutId: String,
        readLocalCheckoutId: suspend () -> String?
    ): Result<CheckoutCompletionOutcome> {
        val flowResult = readLastFlow(scope)?.let(Result.Companion::success) ?: loadFlow()
        val flowState = flowResult.getOrNull()
        return if (flowState == null) {
            Result.failure(flowResult.exceptionOrNull()!!)
        } else {
            ensureSessionCurrent(origin)
            val activeCheckoutId = readLocalCheckoutId() ?: checkoutId
            if (flowState.paymentReadiness is CheckoutPaymentReadiness.Unavailable) {
                Result.success(
                    CheckoutCompletionOutcome.BlockedPaymentUnavailable("Payment is unavailable on storefront")
                )
            } else {
                when (val response = client.execute(SaleorCheckoutFlowQuery.completeCheckout(activeCheckoutId))) {
                    is SaleorResult.Success -> handleCompleteResponse(origin, scope, activeCheckoutId, response.data)
                    is SaleorResult.Failure -> handleCompleteFailure(origin, scope, activeCheckoutId, response.error)
                }
            }
        }
    }

    private suspend fun handlePendingVerification(
        origin: AccessScope,
        scope: CartScopeKey,
        checkoutId: String
    ): Result<CheckoutCompletionOutcome> = verifyByOrdersThenCheckout(origin, scope, checkoutId).fold(
        onSuccess = { recovery ->
            when (recovery) {
                is CheckoutOrderRecoveryResult.OrderConfirmed ->
                    Result.success(CheckoutCompletionOutcome.Confirmed(recovery.orderId, recovery.orderNumber))
                is CheckoutOrderRecoveryResult.DraftStillActive ->
                    Result.failure(
                        CartOperationException(
                            reason = CartErrorReason.TIMEOUT,
                            message = "Previous checkout completion did not create an order; draft is still active"
                        )
                    )
                CheckoutOrderRecoveryResult.NotFound ->
                    Result.success(
                        CheckoutCompletionOutcome.VerificationRequired(
                            "Order status could not be confirmed yet"
                        )
                    )
            }
        },
        onFailure = { error ->
            Result.success(CheckoutCompletionOutcome.VerificationRequired(error.message))
        }
    )

    private suspend fun handleCompleteResponse(
        origin: AccessScope,
        scope: CartScopeKey,
        checkoutId: String,
        response: SaleorCheckoutCompleteResponseDto
    ): Result<CheckoutCompletionOutcome> {
        ensureSessionCurrent(origin)
        val payload = response.checkoutComplete
            ?: return Result.failure(
                CartOperationException(CartErrorReason.INVALID_RESPONSE, "Empty checkoutComplete response")
            )
        val orderId = payload.order?.id?.trim()?.takeIf { it.isNotEmpty() }
        val orderNumber = payload.order?.number?.trim()?.takeIf { it.isNotEmpty() } ?: orderId

        return when {
            payload.confirmationNeeded == true -> {
                // Дополнительное подтверждение ещё не завершает заказ — корзину не очищаем.
                trackingMutex.withLock { pendingVerificationScopes.add(scope) }
                Result.success(
                    CheckoutCompletionOutcome.ConfirmationRequired(
                        confirmationData = payload.confirmationData,
                        orderId = orderId,
                        orderNumber = orderNumber
                    )
                )
            }
            orderId == null || orderNumber == null -> Result.failure(
                CartOperationException(CartErrorReason.INVALID_RESPONSE, "Saleor checkoutComplete returned no order")
            )
            else -> Result.success(finalizeConfirmedOrder(origin, scope, checkoutId, orderId, orderNumber))
        }
    }

    private suspend fun handleCompleteFailure(
        origin: AccessScope,
        scope: CartScopeKey,
        checkoutId: String,
        error: SaleorNetworkError
    ): Result<CheckoutCompletionOutcome> {
        ensureSessionCurrent(origin)
        val mapped = CheckoutIdMatcher.sanitizeException(SaleorCheckoutMapper.mapNetworkError(error), checkoutId)
        val lostResponse = mapped.reason == CartErrorReason.TIMEOUT ||
            mapped.reason == CartErrorReason.NETWORK_UNAVAILABLE
        if (!lostResponse) {
            return Result.failure(mapped)
        }

        trackingMutex.withLock { pendingVerificationScopes.add(scope) }
        return verifyByOrdersThenCheckout(origin, scope, checkoutId).fold(
            onSuccess = { recovery ->
                when (recovery) {
                    is CheckoutOrderRecoveryResult.OrderConfirmed ->
                        Result.success(CheckoutCompletionOutcome.Confirmed(recovery.orderId, recovery.orderNumber))
                    is CheckoutOrderRecoveryResult.DraftStillActive ->
                        Result.failure(
                            CartOperationException(
                                reason = mapped.reason,
                                message = "Order was not created; checkout draft is still active"
                            )
                        )
                    CheckoutOrderRecoveryResult.NotFound ->
                        Result.success(CheckoutCompletionOutcome.VerificationRequired(mapped.message))
                }
            },
            onFailure = {
                Result.success(CheckoutCompletionOutcome.VerificationRequired(mapped.message))
            }
        )
    }

    private suspend fun verifyByOrdersThenCheckout(
        origin: AccessScope,
        scope: CartScopeKey,
        checkoutId: String
    ): Result<CheckoutOrderRecoveryResult> {
        val initialLookup = findOrderByCheckoutId(origin, scope, checkoutId)
        val initialConfirmed = initialLookup.getOrNull()
        return when {
            initialLookup.isFailure -> Result.failure(initialLookup.exceptionOrNull()!!)
            initialConfirmed != null -> Result.success(initialConfirmed)
            else -> loadFlow().fold(
                onSuccess = { flowState ->
                    trackingMutex.withLock { pendingVerificationScopes.remove(scope) }
                    Result.success(CheckoutOrderRecoveryResult.DraftStillActive(flowState))
                },
                onFailure = { error ->
                    val notFound = (error as? CartOperationException)?.reason == CartErrorReason.CHECKOUT_NOT_FOUND
                    if (!notFound) {
                        Result.failure(error)
                    } else {
                        // Черновик мог завершиться между me.orders и checkout(id) — перечитываем me.orders.
                        findOrderByCheckoutId(origin, scope, checkoutId).map { confirmed ->
                            if (confirmed == null && trackingMutex.withLock { scope in pendingVerificationScopes }) {
                                // Сохраняем checkoutId для повторной сверки, пока исход не подтверждён.
                                checkoutIdStore.write(scope, checkoutId)
                            }
                            confirmed ?: CheckoutOrderRecoveryResult.NotFound
                        }
                    }
                }
            )
        }
    }

    private suspend fun findOrderByCheckoutId(
        origin: AccessScope,
        scope: CartScopeKey,
        checkoutId: String
    ): Result<CheckoutOrderRecoveryResult.OrderConfirmed?> {
        val ordersResponse = client.execute(SaleorCheckoutFlowQuery.verifyCheckoutOrder())
        ensureSessionCurrent(origin)
        return when (ordersResponse) {
            is SaleorResult.Failure -> Result.failure(
                CheckoutIdMatcher.sanitizeException(
                    SaleorCheckoutMapper.mapNetworkError(ordersResponse.error),
                    checkoutId
                )
            )
            is SaleorResult.Success -> {
                val matched = ordersResponse.data.me?.orders?.edges
                    .orEmpty()
                    .mapNotNull { it?.node }
                    .firstOrNull { node -> CheckoutIdMatcher.matches(checkoutId, node.checkoutId) }
                val matchedId = matched?.id?.trim()?.takeIf { it.isNotEmpty() }
                if (matchedId != null) {
                    val orderNumber = matched.number?.trim()?.ifEmpty { matchedId } ?: matchedId
                    finalizeConfirmedOrder(origin, scope, checkoutId, matchedId, orderNumber)
                    Result.success(CheckoutOrderRecoveryResult.OrderConfirmed(matchedId, orderNumber))
                } else {
                    Result.success(null)
                }
            }
        }
    }

    private suspend fun finalizeConfirmedOrder(
        origin: AccessScope,
        scope: CartScopeKey,
        checkoutId: String,
        orderId: String,
        orderNumber: String
    ): CheckoutCompletionOutcome.Confirmed {
        ensureSessionCurrent(origin)
        val confirmed = CheckoutCompletionOutcome.Confirmed(orderId = orderId, orderNumber = orderNumber)
        checkoutIdStore.remove(scope)
        clearCachedFlow(scope)
        trackingMutex.withLock {
            pendingVerificationScopes.remove(scope)
            lastConfirmedByScope[scope] = checkoutId to confirmed
        }
        onOrderConfirmed(scope)
        return confirmed
    }
}
