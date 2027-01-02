package ru.oneklass.products.feature.picking.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage

/** Загружает страницу очереди сборки для разрешённого канала сотрудника. */
interface GetPickingQueueUseCase {
    /** Возвращает страницу очереди канала [storeId] в области доступа [origin]. */
    suspend operator fun invoke(
        origin: AccessScope,
        storeId: StoreId,
        afterCursor: String? = null
    ): Result<PickingQueuePage>
}
