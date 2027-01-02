package ru.oneklass.products.feature.cart.impl.data.api

import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutDto
import ru.oneklass.products.feature.cart.impl.data.mapper.SaleorCheckoutMapper
import ru.oneklass.products.feature.cart.impl.data.repository.CheckoutIdStore

internal sealed interface CheckoutFetchOutcome {
    data class Found(val dto: SaleorCheckoutDto) : CheckoutFetchOutcome
    data object Empty : CheckoutFetchOutcome
    data class Failed(val error: CartOperationException) : CheckoutFetchOutcome
}

internal class SaleorCheckoutRemoteSource(
    private val client: SaleorGraphQlClient,
    private val checkoutIdStore: CheckoutIdStore
) {
    suspend fun fetchOrRecoverCheckout(scopeKey: CartScopeKey): CheckoutFetchOutcome {
        val storedId = checkoutIdStore.read(scopeKey)
        val directResult = if (storedId != null) {
            fetchByStoredId(scopeKey, storedId)
        } else {
            null
        }
        return directResult ?: recoverFromCurrentUser(scopeKey)
    }

    suspend fun createCheckout(channelSlug: String, variantId: String, quantity: Int): SaleorResult<SaleorCheckoutDto> =
        unwrapCheckoutMutation(
            client.execute(SaleorCheckoutQuery.createCheckout(channelSlug, variantId, quantity))
        ) { it.checkoutCreate?.checkout }

    suspend fun mutateLine(
        checkoutId: String,
        lineId: String?,
        variantId: String,
        quantity: Int
    ): SaleorResult<SaleorCheckoutDto> = when {
        quantity == 0 && lineId != null -> deleteLines(checkoutId, listOf(lineId))
        lineId != null -> unwrapCheckoutMutation(
            client.execute(SaleorCheckoutQuery.updateLineById(checkoutId, lineId, quantity))
        ) { it.checkoutLinesUpdate?.checkout }
        else -> unwrapCheckoutMutation(
            client.execute(SaleorCheckoutQuery.addLines(checkoutId, variantId, quantity))
        ) { it.checkoutLinesAdd?.checkout }
    }

    suspend fun deleteLines(checkoutId: String, lineIds: List<String>): SaleorResult<SaleorCheckoutDto> =
        unwrapCheckoutMutation(
            client.execute(SaleorCheckoutQuery.deleteLines(checkoutId, lineIds))
        ) { it.checkoutLinesDelete?.checkout }

    private suspend fun fetchByStoredId(scopeKey: CartScopeKey, checkoutId: String): CheckoutFetchOutcome? =
        when (val direct = client.execute(SaleorCheckoutQuery.getCheckout(checkoutId))) {
            is SaleorResult.Success -> {
                val dto = direct.data.checkout
                if (dto != null) {
                    CheckoutFetchOutcome.Found(dto)
                } else {
                    checkoutIdStore.remove(scopeKey)
                    null
                }
            }
            is SaleorResult.Failure -> CheckoutFetchOutcome.Failed(SaleorCheckoutMapper.mapNetworkError(direct.error))
        }

    private suspend fun recoverFromCurrentUser(scopeKey: CartScopeKey): CheckoutFetchOutcome =
        when (val recovery = client.execute(SaleorCheckoutQuery.getCurrentUserCheckouts(scopeKey.channelSlug))) {
            is SaleorResult.Success -> {
                val me = recovery.data.me
                if (me == null) {
                    CheckoutFetchOutcome.Failed(
                        CartOperationException(CartErrorReason.UNAUTHORIZED, "Customer session unauthorized on server")
                    )
                } else {
                    val matched = me.checkouts?.edges
                        .orEmpty()
                        .mapNotNull { it?.node }
                        .firstOrNull { node ->
                            val slug = node.channel?.slug?.trim()
                            slug == null || slug == scopeKey.channelSlug
                        }
                    if (matched != null) CheckoutFetchOutcome.Found(matched) else CheckoutFetchOutcome.Empty
                }
            }
            is SaleorResult.Failure -> CheckoutFetchOutcome.Failed(SaleorCheckoutMapper.mapNetworkError(recovery.error))
        }

    private fun <T> unwrapCheckoutMutation(
        result: SaleorResult<T>,
        extractCheckout: (T) -> SaleorCheckoutDto?
    ): SaleorResult<SaleorCheckoutDto> = when (result) {
        is SaleorResult.Failure -> result
        is SaleorResult.Success -> {
            val checkout = extractCheckout(result.data)
            if (checkout == null) {
                SaleorResult.Failure(SaleorNetworkError.EmptyData)
            } else {
                SaleorResult.Success(checkout)
            }
        }
    }
}
