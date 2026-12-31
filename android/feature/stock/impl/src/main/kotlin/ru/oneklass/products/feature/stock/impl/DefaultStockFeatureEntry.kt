package ru.oneklass.products.feature.stock.impl

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.stock.api.StockFeatureEntry
import ru.oneklass.products.feature.stock.api.StockNavKey

class DefaultStockFeatureEntry(
    private val access: @Composable () -> AccessScope?,
    private val denied: @Composable () -> Unit,
    private val inventory: @Composable (StockNavKey.Inventory) -> Unit,
    private val position: @Composable (StockNavKey.Position) -> Unit
) : StockFeatureEntry {
    override fun register(scope: EntryProviderScope<NavKey>) {
        scope.entry<StockNavKey.Inventory> { key ->
            if (key.canOpen(access())) inventory(key) else denied()
        }
        scope.entry<StockNavKey.Position>(
            clazzContentKey = { "stock:${it.storeId.length}:${it.storeId}:${it.variantId}" }
        ) { key ->
            if (key.canOpen(access())) position(key) else denied()
        }
    }
}
