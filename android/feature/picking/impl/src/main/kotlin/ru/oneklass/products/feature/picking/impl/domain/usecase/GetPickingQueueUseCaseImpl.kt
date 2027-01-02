package ru.oneklass.products.feature.picking.impl.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.picking.api.domain.model.PickingAccessDeniedException
import ru.oneklass.products.feature.picking.api.domain.model.PickingIsolationScope
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingQueueUseCase

internal class GetPickingQueueUseCaseImpl(
    private val session: SessionReader,
    private val repository: PickingRepository
) : GetPickingQueueUseCase {

    override suspend operator fun invoke(
        origin: AccessScope,
        storeId: StoreId,
        afterCursor: String?
    ): Result<PickingQueuePage> {
        currentCoroutineContext().ensureActive()
        if (origin.role != UserRole.EMPLOYEE || !origin.canManageStore(storeId) || !session.isCurrent(origin)) {
            return Result.failure(
                PickingAccessDeniedException("Employee session required for channel ${storeId.value}")
            )
        }

        val result = repository.loadQueue(storeId = storeId, afterCursor = afterCursor)
        currentCoroutineContext().ensureActive()
        val error = result.exceptionOrNull()
        if (error is CancellationException) throw error
        if (!session.isCurrent(origin)) {
            throw CancellationException("Employee session changed")
        }

        return result.mapCatching { page ->
            val invalidScope = page.storeId != storeId ||
                page.serverIsolationScope != PickingIsolationScope.CHANNEL_ONLY ||
                page.isServerWarehouseIsolationEnforced ||
                page.items.any { !it.belongsToStore(storeId) }
            if (invalidScope) {
                throw PickingAccessDeniedException("Picking queue contains orders outside channel ${storeId.value}")
            }
            page
        }
    }
}
