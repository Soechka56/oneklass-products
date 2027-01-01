package ru.oneklass.products.feature.picking.impl.navigation

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.picking.api.navigation.PickingFeatureEntry
import ru.oneklass.products.feature.picking.api.navigation.PickingNavKey

class PickingFeatureEntryImpl(
    private val access: @Composable () -> AccessScope?,
    private val denied: @Composable () -> Unit,
    private val queue: @Composable (PickingNavKey.Queue) -> Unit,
    private val task: @Composable (PickingNavKey.Task) -> Unit
) : PickingFeatureEntry {
    override fun register(scope: EntryProviderScope<NavKey>) {
        scope.entry<PickingNavKey.Queue> { key ->
            if (key.canOpen(access())) queue(key) else denied()
        }
        scope.entry<PickingNavKey.Task>(
            clazzContentKey = { "picking:${it.storeId.length}:${it.storeId}:${it.taskId}" }
        ) { key ->
            if (key.canOpen(access())) task(key) else denied()
        }
    }
}
