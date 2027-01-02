package ru.oneklass.products.feature.picking.api.domain.repository

import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillRequest
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage

/** Контракт чтения очереди сборки, деталей заказа и серверных отгрузок канала для сотрудника. */
interface PickingRepository {
    /** Загружает страницу очереди заказов канала [storeId], начиная после [afterCursor]. */
    suspend fun loadQueue(storeId: StoreId, afterCursor: String? = null): Result<PickingQueuePage>

    /** Загружает детали заказа [orderId] с проверкой принадлежности каналу [storeId]. */
    suspend fun loadOrderDetails(storeId: StoreId, orderId: String): Result<PickingOrderDetails>

    /** Выполняет поддерживаемую сервером Saleor мутацию `orderFulfill` для заказа в канале [storeId]. */
    suspend fun fulfillOrder(storeId: StoreId, request: PickingFulfillRequest): Result<PickingOrderDetails> =
        Result.failure(UnsupportedOperationException("fulfillOrder is not implemented"))

    /** Подтверждает отгрузку `orderFulfillmentApprove` в статусе ожидания одобрения. */
    suspend fun approveFulfillment(
        storeId: StoreId,
        fulfillmentId: String,
        notifyCustomer: Boolean = true
    ): Result<PickingOrderDetails> =
        Result.failure(UnsupportedOperationException("approveFulfillment is not implemented"))

    /** Отменяет отгрузку `orderFulfillmentCancel` с возвратом остатка на склад [warehouseId]. */
    suspend fun cancelFulfillment(
        storeId: StoreId,
        fulfillmentId: String,
        warehouseId: String
    ): Result<PickingOrderDetails> =
        Result.failure(UnsupportedOperationException("cancelFulfillment is not implemented"))

    /** Обновляет трек-номер активной отгрузки через `orderFulfillmentUpdateTracking`. */
    suspend fun updateFulfillmentTracking(
        storeId: StoreId,
        fulfillmentId: String,
        trackingNumber: String,
        notifyCustomer: Boolean = true
    ): Result<PickingOrderDetails> =
        Result.failure(UnsupportedOperationException("updateFulfillmentTracking is not implemented"))

    /** Очищает локальный кэш очереди и карточек при выходе или смене аккаунта/точки. */
    suspend fun clearLocalSession()

    companion object {
        const val DEFAULT_PAGE_SIZE: Int = 20
    }
}
