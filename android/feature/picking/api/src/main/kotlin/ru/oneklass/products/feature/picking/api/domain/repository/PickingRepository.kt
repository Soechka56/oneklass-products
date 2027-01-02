package ru.oneklass.products.feature.picking.api.domain.repository

import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage

/** Контракт чтения очереди сборки и деталей заказа канала для сотрудника. */
interface PickingRepository {
    /** Загружает страницу очереди заказов канала [storeId], начиная после [afterCursor]. */
    suspend fun loadQueue(storeId: StoreId, afterCursor: String? = null): Result<PickingQueuePage>

    /** Загружает детали заказа [orderId] с проверкой принадлежности каналу [storeId]. */
    suspend fun loadOrderDetails(storeId: StoreId, orderId: String): Result<PickingOrderDetails>

    /** Очищает локальный кэш очереди и карточек при выходе или смене аккаунта/точки. */
    suspend fun clearLocalSession()

    companion object {
        const val DEFAULT_PAGE_SIZE: Int = 20
    }
}
