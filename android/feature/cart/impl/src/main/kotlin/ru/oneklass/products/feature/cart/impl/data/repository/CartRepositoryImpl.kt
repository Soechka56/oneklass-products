package ru.oneklass.products.feature.cart.impl.data.repository

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot
import ru.oneklass.products.feature.cart.api.domain.repository.CartQuantity
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository
import ru.oneklass.products.feature.cart.impl.data.api.CheckoutFetchOutcome
import ru.oneklass.products.feature.cart.impl.data.api.SaleorCheckoutRemoteSource
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutDto
import ru.oneklass.products.feature.cart.impl.data.mapper.MappedCheckout
import ru.oneklass.products.feature.cart.impl.data.mapper.SaleorCheckoutMapper

/**
 * Реализация удалённой корзины Saleor Checkout API.
 *
 * Гарантирует:
 * - единый наблюдаемый источник подтверждённого сервером состояния [cart];
 * - изоляцию корзин и приватных `checkoutId` по `(userId, storeId, channelSlug)`;
 * - сериализацию конкурирующих изменений одного варианта при независимой обработке разных вариантов;
 * - сверку фактического серверного checkout при потере ответа для исключения дублирования строк.
 */
class CartRepositoryImpl(
    private val session: SessionReader,
    private val client: SaleorGraphQlClient,
    private val checkoutIdStore: CheckoutIdStore,
    private val channelResolver: CartChannelResolver = DefaultCartChannelResolver(),
    private val clock: () -> Long = System::currentTimeMillis
) : CartRepository {

    private data class VariantLockKey(val scope: CartScopeKey, val variantId: String)

    private val remoteSource = SaleorCheckoutRemoteSource(client = client, checkoutIdStore = checkoutIdStore)
    private val stateMutex = Mutex()
    private val variantMutexes = ConcurrentHashMap<VariantLockKey, Mutex>()
    private val checkoutCreationMutexes = ConcurrentHashMap<CartScopeKey, Mutex>()
    private val snapshotsByScope = LinkedHashMap<CartScopeKey, CartSnapshot>()
    private val reconciliationPendingScopes = HashSet<CartScopeKey>()

    private var activeUserId: UserId? = null

    private val mutableCart = MutableStateFlow(CartSnapshot.EMPTY)
    override val cart: StateFlow<CartSnapshot> = mutableCart.asStateFlow()

    override suspend fun sync(): Result<CartSnapshot> {
        currentCoroutineContext().ensureActive()
        val resolved = resolveCustomerScope()
        return if (resolved == null) {
            Result.failure(SecurityException("Customer session with active store required"))
        } else {
            val (origin, scopeKey) = resolved
            ensureScopeContext(origin, scopeKey)
            reconcileFromServer(origin, scopeKey)
        }
    }

    override suspend fun setQuantity(target: CartQuantity): Result<CartQuantity> {
        currentCoroutineContext().ensureActive()
        val resolved = resolveCustomerScope()
        return if (resolved == null) {
            Result.failure(SecurityException("Customer session with active store required"))
        } else {
            val (origin, scopeKey) = resolved
            ensureScopeContext(origin, scopeKey)
            val variantLock = variantMutexes.computeIfAbsent(VariantLockKey(scopeKey, target.variantId)) { Mutex() }
            variantLock.withLock {
                session.ensureActiveCustomerSession(origin)
                ensureScopeContext(origin, scopeKey)
                val pendingReconcile = stateMutex.withLock { scopeKey in reconciliationPendingScopes }
                val preReconcileError = if (pendingReconcile) {
                    reconcileFromServer(origin, scopeKey).exceptionOrNull()
                } else {
                    null
                }
                val currentCheckoutId = if (preReconcileError == null) checkoutIdStore.read(scopeKey) else null
                when {
                    preReconcileError != null -> Result.failure(preReconcileError)
                    currentCheckoutId == null -> handleWithoutLocalCheckout(origin, scopeKey, target)
                    else -> mutateExistingCheckout(origin, scopeKey, target, currentCheckoutId)
                }
            }
        }
    }

    override suspend fun clearCart(): Result<CartSnapshot> {
        currentCoroutineContext().ensureActive()
        val (origin, scopeKey) = resolveCustomerScope()
            ?: return Result.failure(SecurityException("Customer session with active store required"))
        ensureScopeContext(origin, scopeKey)
        return checkoutCreationMutexes.computeIfAbsent(scopeKey) { Mutex() }.withLock {
            session.ensureActiveCustomerSession(origin)
            ensureScopeContext(origin, scopeKey)
            val cached = stateMutex.withLock {
                snapshotsByScope[scopeKey].takeIf { scopeKey !in reconciliationPendingScopes }
            }
            val currentSnapshot = if (cached == null) {
                reconcileFromServer(origin, scopeKey).getOrElse { return@withLock Result.failure(it) }
            } else {
                cached
            }
            val activeCheckoutId = checkoutIdStore.read(scopeKey)
            val lineIds = currentSnapshot.lines.map { it.lineId }
            if (activeCheckoutId == null || lineIds.isEmpty()) {
                Result.success(currentSnapshot)
            } else {
                // В Saleor 3.20+ checkoutDelete требует MANAGE_CHECKOUTS,
                // поэтому очищаем корзину через checkoutLinesDelete.
                when (val result = remoteSource.deleteLines(activeCheckoutId, lineIds)) {
                    is SaleorResult.Success -> {
                        session.ensureActiveCustomerSession(origin)
                        Result.success(commitCheckout(origin, scopeKey, result.data, requestedTarget = null))
                    }
                    is SaleorResult.Failure -> {
                        session.ensureActiveCustomerSession(origin)
                        val mappedError = SaleorCheckoutMapper.mapNetworkError(result.error)
                        when (mappedError.reason) {
                            CartErrorReason.CHECKOUT_NOT_FOUND -> {
                                checkoutIdStore.remove(scopeKey)
                                Result.success(commitEmpty(origin, scopeKey))
                            }
                            in RECOVERABLE_CLEAR_REASONS -> {
                                if (mappedError.reason in NETWORK_CLEAR_REASONS) {
                                    stateMutex.withLock { reconciliationPendingScopes.add(scopeKey) }
                                }
                                val recovered = reconcileFromServer(origin, scopeKey).getOrNull()
                                if (recovered != null && recovered.lines.isEmpty()) {
                                    Result.success(recovered)
                                } else {
                                    Result.failure(mappedError)
                                }
                            }
                            else -> Result.failure(mappedError)
                        }
                    }
                }
            }
        }
    }

    override suspend fun clearConfirmedCheckout(scope: CartScopeKey) {
        checkoutIdStore.remove(scope)
        stateMutex.withLock {
            reconciliationPendingScopes.remove(scope)
            snapshotsByScope.remove(scope)
            if (mutableCart.value.scope == scope || mutableCart.value.scope == null) {
                mutableCart.value = CartSnapshot.EMPTY.copy(scope = scope, updatedAtEpochMs = clock())
            }
        }
    }

    override suspend fun clearLocalSession() {
        stateMutex.withLock {
            snapshotsByScope.clear()
            reconciliationPendingScopes.clear()
            activeUserId = null
            mutableCart.value = CartSnapshot.EMPTY
        }
        checkoutIdStore.clearAll()
    }

    private suspend fun mutateExistingCheckout(
        origin: AccessScope,
        scopeKey: CartScopeKey,
        target: CartQuantity,
        checkoutId: String
    ): Result<CartQuantity> {
        val existingLine = stateMutex.withLock { snapshotsByScope[scopeKey]?.lineForVariant(target.variantId) }
        return if (target.quantity == 0 && existingLine == null) {
            val reconciled = reconcileFromServer(origin, scopeKey)
            if (reconciled.isFailure) {
                Result.failure(reconciled.exceptionOrNull()!!)
            } else {
                val refreshedLine = stateMutex.withLock { snapshotsByScope[scopeKey]?.lineForVariant(target.variantId) }
                if (refreshedLine == null) {
                    Result.success(target)
                } else {
                    val activeId = checkoutIdStore.read(scopeKey) ?: checkoutId
                    applyMutationResult(
                        origin = origin,
                        scopeKey = scopeKey,
                        target = target,
                        result = remoteSource.mutateLine(activeId, refreshedLine.lineId, target.variantId, 0)
                    )
                }
            }
        } else {
            applyMutationResult(
                origin = origin,
                scopeKey = scopeKey,
                target = target,
                result = remoteSource.mutateLine(checkoutId, existingLine?.lineId, target.variantId, target.quantity)
            )
        }
    }

    private suspend fun handleWithoutLocalCheckout(
        origin: AccessScope,
        scopeKey: CartScopeKey,
        target: CartQuantity
    ): Result<CartQuantity> {
        val creationLock = checkoutCreationMutexes.computeIfAbsent(scopeKey) { Mutex() }
        return creationLock.withLock {
            session.ensureActiveCustomerSession(origin)
            val alreadyCreatedId = checkoutIdStore.read(scopeKey)
            when {
                alreadyCreatedId != null -> mutateExistingCheckout(origin, scopeKey, target, alreadyCreatedId)
                target.quantity == 0 -> {
                    commitEmpty(origin, scopeKey)
                    Result.success(target)
                }
                else -> applyMutationResult(
                    origin = origin,
                    scopeKey = scopeKey,
                    target = target,
                    result = remoteSource.createCheckout(scopeKey.channelSlug, target.variantId, target.quantity)
                )
            }
        }
    }

    private suspend fun applyMutationResult(
        origin: AccessScope,
        scopeKey: CartScopeKey,
        target: CartQuantity,
        result: SaleorResult<SaleorCheckoutDto>
    ): Result<CartQuantity> = when (result) {
        is SaleorResult.Success -> {
            session.ensureActiveCustomerSession(origin)
            val snapshot = commitCheckout(origin, scopeKey, result.data, target)
            Result.success(CartQuantity(target.variantId, snapshot.quantityOf(target.variantId)))
        }
        is SaleorResult.Failure -> handleMutationFailure(origin, scopeKey, target, result.error)
    }

    private suspend fun handleMutationFailure(
        origin: AccessScope,
        scopeKey: CartScopeKey,
        target: CartQuantity,
        error: SaleorNetworkError
    ): Result<CartQuantity> {
        session.ensureActiveCustomerSession(origin)
        val mappedError = SaleorCheckoutMapper.mapNetworkError(error)
        return when (mappedError.reason) {
            CartErrorReason.CHECKOUT_NOT_FOUND -> {
                checkoutIdStore.remove(scopeKey)
                commitEmpty(origin, scopeKey)
                if (target.quantity == 0) Result.success(target) else Result.failure(mappedError)
            }
            CartErrorReason.TIMEOUT,
            CartErrorReason.NETWORK_UNAVAILABLE -> {
                stateMutex.withLock { reconciliationPendingScopes.add(scopeKey) }
                val recovered = reconcileFromServer(origin, scopeKey).getOrNull()
                val actualQty = recovered?.quantityOf(target.variantId)
                if (recovered != null && actualQty == target.quantity) {
                    Result.success(CartQuantity(target.variantId, actualQty))
                } else {
                    Result.failure(mappedError)
                }
            }
            CartErrorReason.INSUFFICIENT_STOCK,
            CartErrorReason.QUANTITY_LIMIT_EXCEEDED,
            CartErrorReason.VARIANT_UNAVAILABLE -> {
                val refreshed = reconcileFromServer(origin, scopeKey).getOrNull()
                val available = refreshed?.lineForVariant(target.variantId)?.quantityAvailable
                Result.failure(
                    CartOperationException(
                        reason = mappedError.reason,
                        message = mappedError.message ?: "Cart stock constraint",
                        errorCode = mappedError.errorCode,
                        availableQuantity = available
                    )
                )
            }
            else -> Result.failure(mappedError)
        }
    }

    private suspend fun reconcileFromServer(origin: AccessScope, scopeKey: CartScopeKey): Result<CartSnapshot> {
        session.ensureActiveCustomerSession(origin)
        return when (val fetched = remoteSource.fetchOrRecoverCheckout(scopeKey)) {
            is CheckoutFetchOutcome.Found -> {
                session.ensureActiveCustomerSession(origin)
                Result.success(commitCheckout(origin, scopeKey, fetched.dto, requestedTarget = null))
            }
            CheckoutFetchOutcome.Empty -> {
                session.ensureActiveCustomerSession(origin)
                commitEmpty(origin, scopeKey)
                Result.success(CartSnapshot.EMPTY.copy(scope = scopeKey))
            }
            is CheckoutFetchOutcome.Failed -> {
                session.ensureActiveCustomerSession(origin)
                Result.failure(fetched.error)
            }
        }
    }

    private suspend fun commitCheckout(
        origin: AccessScope,
        scopeKey: CartScopeKey,
        dto: SaleorCheckoutDto,
        requestedTarget: CartQuantity?
    ): CartSnapshot {
        session.ensureActiveCustomerSession(origin)
        val previous = stateMutex.withLock { snapshotsByScope[scopeKey] }
        val mapped: MappedCheckout = SaleorCheckoutMapper.mapCheckout(
            dto = dto,
            scope = scopeKey,
            previousSnapshot = previous,
            updatedAtEpochMs = clock()
        )
        val enrichedSnapshot = SaleorCheckoutMapper.attachAdjustmentIssueIfNeeded(
            snapshot = mapped.snapshot,
            requestedVariantId = requestedTarget?.variantId,
            requestedQty = requestedTarget?.quantity
        )
        session.ensureActiveCustomerSession(origin)
        checkoutIdStore.write(scopeKey, mapped.checkoutId)
        stateMutex.withLock {
            session.ensureActiveCustomerSession(origin)
            reconciliationPendingScopes.remove(scopeKey)
            snapshotsByScope[scopeKey] = enrichedSnapshot
            activeUserId = origin.userId
            mutableCart.value = enrichedSnapshot
        }
        return enrichedSnapshot
    }

    private suspend fun commitEmpty(origin: AccessScope, scopeKey: CartScopeKey): CartSnapshot {
        session.ensureActiveCustomerSession(origin)
        val empty = CartSnapshot.EMPTY.copy(scope = scopeKey, updatedAtEpochMs = clock())
        stateMutex.withLock {
            session.ensureActiveCustomerSession(origin)
            reconciliationPendingScopes.remove(scopeKey)
            snapshotsByScope[scopeKey] = empty
            activeUserId = origin.userId
            mutableCart.value = empty
        }
        return empty
    }

    private suspend fun ensureScopeContext(origin: AccessScope, scopeKey: CartScopeKey) {
        val previousUserToClear: UserId? = stateMutex.withLock {
            val previousUser = activeUserId
            val switchingUser = previousUser != null && previousUser != origin.userId
            if (switchingUser) {
                snapshotsByScope.keys.removeAll { it.userId == previousUser }
                reconciliationPendingScopes.removeAll { it.userId == previousUser }
            }
            activeUserId = origin.userId
            mutableCart.value = snapshotsByScope[scopeKey] ?: CartSnapshot.EMPTY.copy(scope = scopeKey)
            previousUser.takeIf { switchingUser }
        }
        previousUserToClear?.let { checkoutIdStore.clearUser(it) }
    }

    private fun resolveCustomerScope(): Pair<AccessScope, CartScopeKey>? {
        val current = session.access.value
        val storeId = current?.activeStoreId
        return if (current == null || storeId == null || current.role != UserRole.CUSTOMER) {
            null
        } else {
            val scopeKey = CartScopeKey(
                userId = current.userId,
                storeId = storeId,
                channelSlug = channelResolver.resolveChannelSlug(storeId)
            )
            current to scopeKey
        }
    }

    private companion object {
        val NETWORK_CLEAR_REASONS = setOf(
            CartErrorReason.TIMEOUT,
            CartErrorReason.NETWORK_UNAVAILABLE
        )
        val RECOVERABLE_CLEAR_REASONS = setOf(
            CartErrorReason.TIMEOUT,
            CartErrorReason.NETWORK_UNAVAILABLE,
            CartErrorReason.GRAPHQL_ERROR
        )
    }
}
