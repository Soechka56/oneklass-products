package ru.oneklass.products.feature.cart.api.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.UserRole

/** Маршруты корзины покупателя. В стеке нет адреса, цен или содержимого заказа. */
@Serializable
sealed interface CartNavKey : NavKey {
    /** Текущая корзина. */
    @Serializable
    data object Root : CartNavKey

    /** Один экран для обоих способов получения. */
    @Serializable
    data class Checkout(val fulfillment: FulfillmentType) : CartNavKey

    /** Проверяет доступ к экрану перед показом и после восстановления стека. */
    fun canOpen(scope: AccessScope?): Boolean = scope?.role == UserRole.CUSTOMER
}
