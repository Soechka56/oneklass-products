package ru.oneklass.products

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.picking.api.navigation.PickingNavKey
import ru.oneklass.products.feature.stock.api.navigation.StockNavKey

internal fun openPickingQueueRoute(stack: NavBackStack<NavKey>, access: AccessScope?) {
    val storeId = access?.activeStoreId ?: return
    val key = PickingNavKey.Queue(storeId.value)
    if (!key.canOpen(access)) return
    val existingIndex = stack.indexOf(key)
    if (existingIndex >= 0) {
        while (stack.lastIndex > existingIndex) stack.removeAt(stack.lastIndex)
    } else {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (stack.lastOrNull() != key) stack.add(key)
    }
}

internal fun openPickingTaskRoute(
    stack: NavBackStack<NavKey>,
    access: AccessScope?,
    storeId: StoreId,
    orderId: String
) {
    if (orderId.isBlank()) return
    val key = PickingNavKey.Task(storeId = storeId.value, taskId = orderId)
    if (!key.canOpen(access)) return
    if (stack.lastOrNull() != key) {
        stack.add(key)
    }
}

internal fun openStockInventoryRoute(stack: NavBackStack<NavKey>, access: AccessScope?) {
    val storeId = access?.activeStoreId ?: return
    val key = StockNavKey.Inventory(storeId.value)
    if (!key.canOpen(access)) return
    val existingIndex = stack.indexOf(key)
    if (existingIndex >= 0) {
        while (stack.lastIndex > existingIndex) stack.removeAt(stack.lastIndex)
    } else {
        if (stack.firstOrNull() is PickingNavKey.Queue) {
            while (stack.size > 1) stack.removeAt(stack.lastIndex)
        }
        stack.add(key)
    }
}

internal fun openStockPositionRoute(
    stack: NavBackStack<NavKey>,
    access: AccessScope?,
    storeId: StoreId,
    variantId: String
) {
    if (variantId.isBlank()) return
    val key = StockNavKey.Position(storeId = storeId.value, variantId = variantId)
    if (!key.canOpen(access)) return
    if (stack.lastOrNull() != key) {
        stack.add(key)
    }
}
