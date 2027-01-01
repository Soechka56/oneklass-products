package ru.oneklass.products.feature.orders.api.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.UserRole

/** Заказы текущего покупателя. В ключах нет адресов, состава заказа или кода выдачи. */
@Serializable
sealed interface OrdersNavKey : NavKey {
    /** История заказов. */
    @Serializable
    data object History : OrdersNavKey

    /** При открытии требуется заново проверить владельца заказа на сервере. */
    @Serializable
    data class Details(val orderId: String) : OrdersNavKey {
        init {
            require(orderId.isNotBlank()) { "Order ID must not be blank" }
        }
    }

    /** Проверяет только роль для входа в раздел. */
    fun canOpen(scope: AccessScope?): Boolean = scope?.role == UserRole.CUSTOMER
}
