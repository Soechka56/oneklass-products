package ru.oneklass.products.feature.stock.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.stock.api.domain.model.StockInventoryPage

/** Загружает страницу складских остатков для разрешённой точки сотрудника. */
interface GetStoreStockUseCase {
    /** Возвращает страницу остатков точки [storeId] в области доступа [origin]. */
    suspend operator fun invoke(
        origin: AccessScope,
        storeId: StoreId,
        query: String? = null,
        afterCursor: String? = null
    ): Result<StockInventoryPage>
}
