package ru.oneklass.products.feature.cart.impl.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutAddressInput
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutOrderRecoveryResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentReadiness
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutRepository
import ru.oneklass.products.feature.cart.impl.data.api.SaleorCheckoutFlowQuery
import ru.oneklass.products.feature.cart.impl.data.api.SaleorCheckoutQuery
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutFlowDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutShopDto
import ru.oneklass.products.feature.cart.impl.data.mapper.SaleorCheckoutFlowMapper
import ru.oneklass.products.feature.cart.impl.data.mapper.SaleorCheckoutMapper

private const val REDACTED_TOKEN: String = "[REDACTED]"

/**
 * Реализация доступной части оформления заказа Saleor (C3).
 *
 * Изолирует приватный `checkoutId` через [CheckoutIdStore], автоматически сбрасывает кэш при смене
 * пользователя, поколения сессии или очистке хранилища, не вызывает `checkoutComplete` и платёжные
 * мутации, а при потере ответа (`UC-02`) сверяет `Order.checkoutId` через `me.orders`.
 */
class CheckoutRepositoryImpl(
    private val session: SessionReader,
    private val client: SaleorGraphQlClient,
    private val checkoutIdStore: CheckoutIdStore,
    private val channelResolver: CartChannelResolver = DefaultCartChannelResolver(),
    private val clock: () -> Long = System::currentTimeMillis
) : CheckoutRepository {

    private val stateMutex = Mutex()
    private val lastFlowByScope = LinkedHashMap<CartScopeKey, CheckoutFlowState>()
    private var activeUserId: UserId? = null
    private var activeGeneration: SessionGeneration? = null

    override suspend fun loadCheckoutFlow(): Result<CheckoutFlowState> = runWithActiveCheckout { origin, scope, id ->
        executeFlowRequest(
            origin = origin,
            scope = scope,
            checkoutId = id,
            response = client.execute(SaleorCheckoutFlowQuery.getCheckoutFlow(id)),
            extractCheckout = { it.checkout },
            extractShop = { it.shop }
        )
    }

    override suspend fun updateShippingAddress(address: CheckoutAddressInput): Result<CheckoutFlowState> =
        runWithActiveCheckout { origin, scope, id ->
            executeFlowRequest(
                origin = origin,
                scope = scope,
                checkoutId = id,
                response = client.execute(SaleorCheckoutFlowQuery.updateShippingAddress(id, address)),
                extractCheckout = { it.checkoutShippingAddressUpdate?.checkout },
                extractShop = { it.shop }
            )
        }

    override suspend fun selectDeliveryMethod(deliveryMethodId: String?): Result<CheckoutFlowState> =
        runWithActiveCheckout { origin, scope, id ->
            executeFlowRequest(
                origin = origin,
                scope = scope,
                checkoutId = id,
                response = client.execute(SaleorCheckoutFlowQuery.updateDeliveryMethod(id, deliveryMethodId)),
                extractCheckout = { it.checkoutDeliveryMethodUpdate?.checkout },
                extractShop = { it.shop }
            )
        }

    override suspend fun updateCustomerNote(customerNote: String): Result<CheckoutFlowState> =
        runWithActiveCheckout { origin, scope, id ->
            executeFlowRequest(
                origin = origin,
                scope = scope,
                checkoutId = id,
                response = client.execute(SaleorCheckoutFlowQuery.updateCustomerNote(id, customerNote)),
                extractCheckout = { it.checkoutCustomerNoteUpdate?.checkout },
                extractShop = { it.shop }
            )
        }

    override suspend fun verifySubmittedOrder(): Result<CheckoutOrderRecoveryResult> {
        currentCoroutineContext().ensureActive()
        val resolved = resolveCustomerScope()
        if (resolved == null) {
            stateMutex.withLock {
                lastFlowByScope.clear()
                activeUserId = null
                activeGeneration = null
            }
            return Result.failure(SecurityException("Customer session with active store required"))
        }
        val (origin, scope) = resolved
        val checkoutId = syncSessionAndReadLocalId(origin, scope)
        return if (checkoutId == null) {
            Result.success(CheckoutOrderRecoveryResult.NotFound)
        } else {
            verifyByOrdersThenCheckout(origin, scope, checkoutId)
        }
    }

    private suspend fun <R> executeFlowRequest(
        origin: AccessScope,
        scope: CartScopeKey,
        checkoutId: String,
        response: SaleorResult<R>,
        extractCheckout: (R) -> SaleorCheckoutFlowDto?,
        extractShop: (R) -> SaleorCheckoutShopDto?
    ): Result<CheckoutFlowState> = when (response) {
        is SaleorResult.Failure -> {
            ensureSessionCurrent(origin)
            Result.failure(sanitizeException(SaleorCheckoutMapper.mapNetworkError(response.error), checkoutId))
        }
        is SaleorResult.Success -> mapAndStoreFlow(
            origin = origin,
            scope = scope,
            requestCheckoutId = checkoutId,
            checkoutDto = extractCheckout(response.data),
            shopDto = extractShop(response.data)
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
            else -> loadCheckoutFlow().fold(
                onSuccess = { Result.success(CheckoutOrderRecoveryResult.DraftStillActive(it)) },
                onFailure = { error ->
                    val notFound = (error as? CartOperationException)?.reason == CartErrorReason.CHECKOUT_NOT_FOUND
                    if (!notFound) {
                        Result.failure(error)
                    } else {
                        // Черновик мог завершиться между me.orders и checkout(id) — перечитываем me.orders.
                        findOrderByCheckoutId(origin, scope, checkoutId).map { confirmed ->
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
                sanitizeException(SaleorCheckoutMapper.mapNetworkError(ordersResponse.error), checkoutId)
            )
            is SaleorResult.Success -> {
                val matched = ordersResponse.data.me?.orders?.edges
                    .orEmpty()
                    .mapNotNull { it?.node }
                    .firstOrNull { node ->
                        val orderCheckoutId = node.checkoutId?.trim()
                        orderCheckoutId != null && orderCheckoutId == checkoutId
                    }
                val matchedId = matched?.id?.trim()?.takeIf { it.isNotEmpty() }
                if (matchedId != null) {
                    checkoutIdStore.remove(scope)
                    stateMutex.withLock { lastFlowByScope.remove(scope) }
                    val orderNumber = matched.number?.trim()?.ifEmpty { matchedId } ?: matchedId
                    Result.success(CheckoutOrderRecoveryResult.OrderConfirmed(matchedId, orderNumber))
                } else {
                    Result.success(null)
                }
            }
        }
    }

    private suspend fun runWithActiveCheckout(
        block: suspend (AccessScope, CartScopeKey, String) -> Result<CheckoutFlowState>
    ): Result<CheckoutFlowState> {
        currentCoroutineContext().ensureActive()
        val resolved = resolveCustomerScope()
        if (resolved == null) {
            stateMutex.withLock {
                lastFlowByScope.clear()
                activeUserId = null
                activeGeneration = null
            }
            return Result.failure(SecurityException("Customer session with active store required"))
        }
        val (origin, scope) = resolved
        val checkoutIdResult = resolveCheckoutId(origin, scope)
        return checkoutIdResult.fold(
            onSuccess = { checkoutId -> block(origin, scope, checkoutId) },
            onFailure = { error -> Result.failure(error) }
        )
    }

    private suspend fun resolveCheckoutId(origin: AccessScope, scope: CartScopeKey): Result<String> {
        val local = syncSessionAndReadLocalId(origin, scope)
        if (local != null) return Result.success(local)

        return when (val res = client.execute(SaleorCheckoutQuery.getCurrentUserCheckouts(scope.channelSlug))) {
            is SaleorResult.Success -> {
                ensureSessionCurrent(origin)
                val found = res.data.me?.checkouts?.edges
                    .orEmpty()
                    .mapNotNull { it?.node?.id?.trim()?.takeIf(String::isNotEmpty) }
                    .firstOrNull()
                if (found != null) {
                    checkoutIdStore.write(scope, found)
                    Result.success(found)
                } else {
                    Result.failure(
                        CartOperationException(CartErrorReason.CHECKOUT_NOT_FOUND, "No active checkout found for scope")
                    )
                }
            }
            is SaleorResult.Failure -> {
                ensureSessionCurrent(origin)
                Result.failure(sanitizeException(SaleorCheckoutMapper.mapNetworkError(res.error), checkoutId = null))
            }
        }
    }

    private suspend fun syncSessionAndReadLocalId(origin: AccessScope, scope: CartScopeKey): String? {
        val previousUserToClear: UserId? = stateMutex.withLock {
            val previousUser = activeUserId
            val userChanged = previousUser != null && previousUser != origin.userId
            val generationChanged = activeGeneration != null && activeGeneration != origin.generation
            if (userChanged || generationChanged) {
                lastFlowByScope.clear()
            }
            activeUserId = origin.userId
            activeGeneration = origin.generation
            previousUser.takeIf { userChanged }
        }
        previousUserToClear?.let { checkoutIdStore.clearUser(it) }

        val local = checkoutIdStore.read(scope)
        if (local == null) {
            stateMutex.withLock { lastFlowByScope.remove(scope) }
        }
        return local
    }

    private suspend fun mapAndStoreFlow(
        origin: AccessScope,
        scope: CartScopeKey,
        requestCheckoutId: String,
        checkoutDto: SaleorCheckoutFlowDto?,
        shopDto: SaleorCheckoutShopDto?
    ): Result<CheckoutFlowState> {
        ensureSessionCurrent(origin)
        return if (checkoutDto == null) {
            checkoutIdStore.remove(scope)
            stateMutex.withLock { lastFlowByScope.remove(scope) }
            Result.failure(CartOperationException(CartErrorReason.CHECKOUT_NOT_FOUND, "Saleor checkout not found"))
        } else {
            val previous = stateMutex.withLock { lastFlowByScope[scope] }
            try {
                val (checkoutId, mapped) = SaleorCheckoutFlowMapper.mapFlowState(
                    dto = checkoutDto,
                    shopDto = shopDto,
                    scope = scope,
                    previousSnapshot = previous?.snapshot,
                    previousPaymentReadiness = previous?.paymentReadiness ?: CheckoutPaymentReadiness.Unavailable,
                    updatedAtEpochMs = clock(),
                    previousDefaultCountryCode = previous?.defaultCountryCode
                )
                ensureSessionCurrent(origin)
                checkoutIdStore.write(scope, checkoutId)
                stateMutex.withLock {
                    ensureSessionCurrent(origin)
                    lastFlowByScope[scope] = mapped
                }
                Result.success(mapped)
            } catch (error: CartOperationException) {
                Result.failure(sanitizeException(error, requestCheckoutId))
            }
        }
    }

    private fun resolveCustomerScope(): Pair<AccessScope, CartScopeKey>? {
        val current = session.access.value
        val storeId = current?.activeStoreId
        return if (current == null || storeId == null || current.role != UserRole.CUSTOMER) {
            null
        } else {
            current to CartScopeKey(current.userId, storeId, channelResolver.resolveChannelSlug(storeId))
        }
    }

    private suspend fun ensureSessionCurrent(origin: AccessScope) {
        if (!session.isCurrent(origin)) {
            stateMutex.withLock {
                lastFlowByScope.keys.removeAll { it.userId == origin.userId }
                if (activeUserId == origin.userId) {
                    activeUserId = null
                    activeGeneration = null
                }
            }
            throw CancellationException("Customer session changed")
        }
    }
}

private fun sanitizeException(error: CartOperationException, checkoutId: String?): CartOperationException {
    val rawMessage = error.message.orEmpty()
    return if (checkoutId.isNullOrBlank() || !rawMessage.contains(checkoutId)) {
        error
    } else {
        CartOperationException(
            reason = error.reason,
            message = rawMessage.replace(checkoutId, REDACTED_TOKEN),
            errorCode = error.errorCode,
            availableQuantity = error.availableQuantity,
            cause = error.cause
        )
    }
}
