package ru.oneklass.products.feature.stock.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.stock.api.domain.model.StockPosition

/** Загружает актуальную карточку складского остатка варианта для разрешённой точки сотрудника. */
interface GetStockPositionUseCase {
    /** Возвращает позицию [variantId] точки [storeId] в области доступа [origin]. */
    suspend operator fun invoke(origin: AccessScope, storeId: StoreId, variantId: String): Result<StockPosition>
}
