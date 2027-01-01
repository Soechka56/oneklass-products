package ru.oneklass.products.feature.picking.api.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId

/** Подключает очередь и задания сборки для активной точки сотрудника. */
@Serializable
sealed interface PickingNavKey : NavKey {
    /** Идентификатор точки из маршрута. Сам по себе не даёт прав доступа. */
    val storeId: String

    /** Очередь сборки. */
    @Serializable
    data class Queue(override val storeId: String) : PickingNavKey {
        init {
            require(storeId.isNotBlank()) { "Store ID must not be blank" }
        }
    }

    /** Лист сборки выбранного задания. */
    @Serializable
    data class Task(override val storeId: String, val taskId: String) : PickingNavKey {
        init {
            require(storeId.isNotBlank() && taskId.isNotBlank()) { "Invalid picking route" }
        }
    }

    /** Отсекает старый маршрут, даже если сотруднику разрешены обе точки. */
    fun canOpen(scope: AccessScope?): Boolean {
        val requested = StoreId(storeId)
        return scope != null && scope.activeStoreId == requested && scope.canManageStore(requested)
    }
}
