package ru.oneklass.products.feature.stock.impl.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.stock.api.domain.model.StockAccessDeniedException
import ru.oneklass.products.feature.stock.api.domain.model.StockInventoryPage
import ru.oneklass.products.feature.stock.api.domain.repository.StockRepository
import ru.oneklass.products.feature.stock.api.domain.usecase.GetStoreStockUseCase

internal class GetStoreStockUseCaseImpl(private val session: SessionReader, private val repository: StockRepository) :
    GetStoreStockUseCase {

    override suspend operator fun invoke(
        origin: AccessScope,
        storeId: StoreId,
        query: String?,
        afterCursor: String?
    ): Result<StockInventoryPage> {
        currentCoroutineContext().ensureActive()
        if (origin.role != UserRole.EMPLOYEE || !origin.canManageStore(storeId) || !session.isCurrent(origin)) {
            return Result.failure(StockAccessDeniedException("Employee session required for store ${storeId.value}"))
        }

        val result = repository.loadInventory(storeId = storeId, query = query, afterCursor = afterCursor)
        currentCoroutineContext().ensureActive()
        val error = result.exceptionOrNull()
        if (error is CancellationException) throw error
        if (!session.isCurrent(origin)) {
            throw CancellationException("Employee session changed")
        }

        return result.mapCatching { page ->
            if (page.storeId != storeId || page.isServerWarehouseIsolationEnforced) {
                throw StockAccessDeniedException("Stock inventory scope mismatch for store ${storeId.value}")
            }
            page
        }
    }
}
