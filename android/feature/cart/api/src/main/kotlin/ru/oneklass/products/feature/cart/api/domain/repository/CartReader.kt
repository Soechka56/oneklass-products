package ru.oneklass.products.feature.cart.api.domain.repository

import kotlinx.coroutines.flow.StateFlow
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot

/**
 * Публичный контракт чтения подтверждённого состояния корзины.
 * Используется каталогом, карточкой товара и экраном корзины без импорта `feature:cart:impl`.
 */
interface CartReader {
    /** Единый наблюдаемый источник подтверждённого сервером состояния корзины. */
    val cart: StateFlow<CartSnapshot>

    /** Возвращает текущее подтверждённое количество для [variantId]. */
    fun confirmedQuantity(variantId: String): Int = cart.value.quantityOf(variantId)
}

/**
 * Полный доменный контракт удалённой корзины, объединяющий наблюдение, запись и синхронизацию.
 */
interface CartRepository :
    CartReader,
    CartActions {
    /** Синхронизирует и при необходимости восстанавливает серверный checkout для активной сессии. */
    suspend fun sync(): Result<CartSnapshot>

    /** Удаляет все позиции активного серверного checkout и возвращает подтверждённый снимок. */
    suspend fun clearCart(): Result<CartSnapshot> =
        Result.failure(UnsupportedOperationException("Cart clearing is not supported by this repository"))

    /**
     * Очищает локальный снимок корзины и приватную привязку `checkoutId` для подтверждённого [scope]
     * после завершения заказа, не затрагивая остальные магазины и сессию пользователя.
     */
    suspend fun clearConfirmedCheckout(scope: CartScopeKey) {
        clearLocalSession()
    }

    /** Очищает локальное состояние и приватную привязку `checkoutId` при выходе из аккаунта. */
    suspend fun clearLocalSession()
}
