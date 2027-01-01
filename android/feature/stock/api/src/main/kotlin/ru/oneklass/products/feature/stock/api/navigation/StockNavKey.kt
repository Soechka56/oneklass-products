package ru.oneklass.products.feature.stock.api.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId

/** Подключает остатки и партии для активной точки сотрудника. */
@Serializable
sealed interface StockNavKey : NavKey {
    /** Идентификатор точки из маршрута. Сам по себе не даёт прав доступа. */
    val storeId: String

    /** Остатки магазина. */
    @Serializable
    data class Inventory(override val storeId: String) : StockNavKey {
        init {
            require(storeId.isNotBlank()) { "Store ID must not be blank" }
        }
    }

    /** Партии выбранного варианта товара. */
    @Serializable
    data class Position(override val storeId: String, val variantId: String) : StockNavKey {
        init {
            require(storeId.isNotBlank() && variantId.isNotBlank()) { "Invalid stock route" }
        }
    }

    /** Отсекает старый маршрут, даже если сотруднику разрешены обе точки. */
    fun canOpen(scope: AccessScope?): Boolean {
        val requested = StoreId(storeId)
        return scope != null && scope.activeStoreId == requested && scope.canManageStore(requested)
    }
}
