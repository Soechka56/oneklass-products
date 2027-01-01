package ru.oneklass.products.feature.cart.impl.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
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

/**
 * Реализация доступной части оформления заказа Saleor (C3).
 *
 * Изолирует приватный `checkoutId` через [CheckoutIdStore], проверяет сессию до и после каждого сетевого запроса,
 * не вызывает `checkoutComplete` и платёжные мутации при отсутствии шлюза на стенде,
 * а при потере ответа (`UC-02`) сверяет `Order.checkoutId` через `me.orders`.
 */
class CheckoutRepositoryImpl(
    private val session: SessionReader,
    private val client: SaleorGraphQlClient,
    private val checkoutIdStore: CheckoutIdStore,
    private val channelResolver: CartChannelResolver = DefaultCartChannelResolver(),
    private val clock: () -> Long = System::currentTimeMillis
) : CheckoutRepository {

    private val stateMutex = Mutex()
    private var lastFlowByScope = LinkedHashMap<CartScopeKey, CheckoutFlowState>()

    override suspend fun loadCheckoutFlow(): Result<CheckoutFlowState> = runWithActiveCheckout { origin, scope, id ->
        when (val response = client.execute(SaleorCheckoutFlowQuery.getCheckoutFlow(id))) {
            is SaleorResult.Failure -> {
                ensureSessionCurrent(origin)
                Result.failure(SaleorCheckoutMapper.mapNetworkError(response.error))
            }
            is SaleorResult.Success -> mapAndStoreFlow(
                origin = origin,
                scope = scope,
                checkoutDto = response.data.checkout,
                shopDto = response.data.shop
            )
        }
    }

    override suspend fun updateShippingAddress(address: CheckoutAddressInput): Result<CheckoutFlowState> =
        runWithActiveCheckout { origin, scope, id ->
            val op = SaleorCheckoutFlowQuery.updateShippingAddress(id, address)
            when (val response = client.execute(op)) {
                is SaleorResult.Failure -> {
                    ensureSessionCurrent(origin)
                    Result.failure(SaleorCheckoutMapper.mapNetworkError(response.error))
                }
                is SaleorResult.Success -> mapAndStoreFlow(
                    origin = origin,
                    scope = scope,
                    checkoutDto = response.data.checkoutShippingAddressUpdate?.checkout,
                    shopDto = response.data.shop
                )
            }
        }

    override suspend fun selectDeliveryMethod(deliveryMethodId: String?): Result<CheckoutFlowState> =
        runWithActiveCheckout { origin, scope, id ->
            val op = SaleorCheckoutFlowQuery.updateDeliveryMethod(id, deliveryMethodId)
            when (val response = client.execute(op)) {
                is SaleorResult.Failure -> {
                    ensureSessionCurrent(origin)
                    Result.failure(SaleorCheckoutMapper.mapNetworkError(response.error))
                }
                is SaleorResult.Success -> mapAndStoreFlow(
                    origin = origin,
                    scope = scope,
                    checkoutDto = response.data.checkoutDeliveryMethodUpdate?.checkout,
                    shopDto = response.data.shop
                )
            }
        }

    override suspend fun updateCustomerNote(customerNote: String): Result<CheckoutFlowState> =
        runWithActiveCheckout { origin, scope, id ->
            val op = SaleorCheckoutFlowQuery.updateCustomerNote(id, customerNote)
            when (val response = client.execute(op)) {
                is SaleorResult.Failure -> {
                    ensureSessionCurrent(origin)
                    Result.failure(SaleorCheckoutMapper.mapNetworkError(response.error))
                }
                is SaleorResult.Success -> mapAndStoreFlow(
                    origin = origin,
                    scope = scope,
                    checkoutDto = response.data.checkoutCustomerNoteUpdate?.checkout,
                    shopDto = response.data.shop
                )
            }
        }

    override suspend fun verifySubmittedOrder(): Result<CheckoutOrderRecoveryResult> {
        currentCoroutineContext().ensureActive()
        val resolved = resolveCustomerScope()
        return if (resolved == null) {
            Result.failure(SecurityException("Customer session with active store required"))
        } else {
            val (origin, scope) = resolved
            val checkoutId = checkoutIdStore.read(scope)
            if (checkoutId == null) {
                Result.success(CheckoutOrderRecoveryResult.NotFound)
            } else {
                verifyByOrdersThenCheckout(origin, scope, checkoutId)
            }
        }
    }

    private suspend fun verifyByOrdersThenCheckout(
        origin: AccessScope,
        scope: CartScopeKey,
        checkoutId: String
    ): Result<CheckoutOrderRecoveryResult> {
        val ordersResponse = client.execute(SaleorCheckoutFlowQuery.verifyCheckoutOrder())
        ensureSessionCurrent(origin)
        return when (ordersResponse) {
            is SaleorResult.Failure -> Result.failure(SaleorCheckoutMapper.mapNetworkError(ordersResponse.error))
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
                    loadCheckoutFlow().fold(
                        onSuccess = { Result.success(CheckoutOrderRecoveryResult.DraftStillActive(it)) },
                        onFailure = { error ->
                            val notFound = (error as? CartOperationException)?.reason ==
                                CartErrorReason.CHECKOUT_NOT_FOUND
                            if (notFound) {
                                Result.success(CheckoutOrderRecoveryResult.NotFound)
                            } else {
                                Result.failure(error)
                            }
                        }
                    )
                }
            }
        }
    }

    private suspend fun runWithActiveCheckout(
        block: suspend (AccessScope, CartScopeKey, String) -> Result<CheckoutFlowState>
    ): Result<CheckoutFlowState> {
        currentCoroutineContext().ensureActive()
        val resolved = resolveCustomerScope()
        return if (resolved == null) {
            Result.failure(SecurityException("Customer session with active store required"))
        } else {
            val (origin, scope) = resolved
            val checkoutId = resolveCheckoutId(origin, scope)
            if (checkoutId == null) {
                Result.failure(
                    CartOperationException(CartErrorReason.CHECKOUT_NOT_FOUND, "No active checkout found for scope")
                )
            } else {
                block(origin, scope, checkoutId)
            }
        }
    }

    private suspend fun resolveCheckoutId(origin: AccessScope, scope: CartScopeKey): String? {
        val local = checkoutIdStore.read(scope)
        return if (local != null) {
            local
        } else {
            when (val res = client.execute(SaleorCheckoutQuery.getCurrentUserCheckouts(scope.channelSlug))) {
                is SaleorResult.Success -> {
                    ensureSessionCurrent(origin)
                    val found = res.data.me?.checkouts?.edges
                        .orEmpty()
                        .mapNotNull { it?.node?.id?.trim()?.takeIf(String::isNotEmpty) }
                        .firstOrNull()
                    found?.also { checkoutIdStore.write(scope, it) }
                }
                is SaleorResult.Failure -> null
            }
        }
    }

    private suspend fun mapAndStoreFlow(
        origin: AccessScope,
        scope: CartScopeKey,
        checkoutDto: SaleorCheckoutFlowDto?,
        shopDto: SaleorCheckoutShopDto?
    ): Result<CheckoutFlowState> {
        ensureSessionCurrent(origin)
        return if (checkoutDto == null) {
            checkoutIdStore.remove(scope)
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
                    updatedAtEpochMs = clock()
                )
                ensureSessionCurrent(origin)
                checkoutIdStore.write(scope, checkoutId)
                stateMutex.withLock {
                    ensureSessionCurrent(origin)
                    lastFlowByScope[scope] = mapped
                }
                Result.success(mapped)
            } catch (error: CartOperationException) {
                Result.failure(error)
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

    private fun ensureSessionCurrent(origin: AccessScope) {
        if (!session.isCurrent(origin)) {
            throw CancellationException("Customer session changed")
        }
    }
}
