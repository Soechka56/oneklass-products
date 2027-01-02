package ru.oneklass.products.feature.stock.api.domain.repository

import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.stock.api.domain.model.StockInventoryPage
import ru.oneklass.products.feature.stock.api.domain.model.StockPosition

/** Контракт чтения складских остатков точки для сотрудника (без партий и сроков годности). */
interface StockRepository {
    /** Загружает страницу остатков точки [storeId] с опциональным поиском [query] и курсором [afterCursor]. */
    suspend fun loadInventory(
        storeId: StoreId,
        query: String? = null,
        afterCursor: String? = null
    ): Result<StockInventoryPage>

    /** Загружает актуальную позицию остатка варианта [variantId] для точки [storeId]. */
    suspend fun loadPosition(storeId: StoreId, variantId: String): Result<StockPosition>

    /** Очищает локальные кэши остатков при выходе или смене аккаунта/точки. */
    suspend fun clearLocalSession()

    companion object {
        const val DEFAULT_PAGE_SIZE: Int = 20
    }
}
