package ru.oneklass.products.feature.picking.impl.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage

internal class PickingSessionCache {
    private data class CacheOwnerKey(val userId: UserId, val generation: SessionGeneration, val activeStoreId: StoreId?)

    private val mutex = Mutex()
    private var owner: CacheOwnerKey? = null
    private val queuePages = LinkedHashMap<Pair<StoreId, String?>, PickingQueuePage>()
    private val orderDetails = LinkedHashMap<Pair<StoreId, String>, PickingOrderDetails>()

    suspend fun clear() {
        mutex.withLock {
            owner = null
            queuePages.clear()
            orderDetails.clear()
        }
    }

    suspend fun evictIfSessionChanged(origin: AccessScope) {
        val key = origin.toOwnerKey()
        mutex.withLock {
            if (owner != null && owner != key) {
                queuePages.clear()
                orderDetails.clear()
            }
            owner = key
        }
    }

    suspend fun putQueuePage(
        origin: AccessScope,
        storeId: StoreId,
        afterCursor: String?,
        page: PickingQueuePage,
        isCurrentSession: () -> Boolean
    ) {
        val key = origin.toOwnerKey()
        mutex.withLock {
            if (!isCurrentSession()) throw CancellationException("Employee session changed")
            owner = key
            queuePages[storeId to afterCursor] = page
        }
    }

    suspend fun putOrderDetails(
        origin: AccessScope,
        storeId: StoreId,
        details: PickingOrderDetails,
        invalidateStoreQueue: Boolean,
        isCurrentSession: () -> Boolean
    ) {
        val key = origin.toOwnerKey()
        mutex.withLock {
            if (!isCurrentSession()) throw CancellationException("Employee session changed")
            owner = key
            if (invalidateStoreQueue) {
                queuePages.keys.removeAll { it.first == storeId }
            }
            orderDetails[storeId to details.orderId] = details
        }
    }

    private fun AccessScope.toOwnerKey(): CacheOwnerKey = CacheOwnerKey(userId, generation, activeStoreId)
}
