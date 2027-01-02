package ru.oneklass.products.feature.stock.impl.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.stock.api.domain.model.StockAccessDeniedException
import ru.oneklass.products.feature.stock.api.domain.model.StockPosition
import ru.oneklass.products.feature.stock.api.domain.repository.StockRepository
import ru.oneklass.products.feature.stock.api.domain.usecase.GetStockPositionUseCase

internal class GetStockPositionUseCaseImpl(
    private val session: SessionReader,
    private val repository: StockRepository
) : GetStockPositionUseCase {

    override suspend operator fun invoke(
        origin: AccessScope,
        storeId: StoreId,
        variantId: String
    ): Result<StockPosition> {
        currentCoroutineContext().ensureActive()
        val preflightFailure = when {
            variantId.isBlank() -> IllegalArgumentException("Variant ID must not be blank")
            origin.role != UserRole.EMPLOYEE || !origin.canManageStore(storeId) || !session.isCurrent(origin) ->
                StockAccessDeniedException("Employee session required for store ${storeId.value}")
            else -> null
        }
        if (preflightFailure != null) return Result.failure(preflightFailure)

        val result = repository.loadPosition(storeId = storeId, variantId = variantId)
        currentCoroutineContext().ensureActive()
        val error = result.exceptionOrNull()
        if (error is CancellationException) throw error
        if (!session.isCurrent(origin)) {
            throw CancellationException("Employee session changed")
        }

        return result.mapCatching { position ->
            if (position.variantId != variantId) {
                throw StockAccessDeniedException("Stock position variant mismatch")
            }
            position
        }
    }
}
