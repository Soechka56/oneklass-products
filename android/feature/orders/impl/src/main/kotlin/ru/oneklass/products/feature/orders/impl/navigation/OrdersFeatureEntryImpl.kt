package ru.oneklass.products.feature.orders.impl.navigation

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.navigation.OrdersFeatureEntry
import ru.oneklass.products.feature.orders.api.navigation.OrdersNavKey

class OrdersFeatureEntryImpl(
    private val access: @Composable () -> AccessScope?,
    private val denied: @Composable () -> Unit,
    private val history: @Composable () -> Unit,
    private val details: @Composable (OrdersNavKey.Details) -> Unit
) : OrdersFeatureEntry {
    override fun register(scope: EntryProviderScope<NavKey>) {
        scope.entry<OrdersNavKey.History> { key ->
            if (key.canOpen(access())) history() else denied()
        }
        scope.entry<OrdersNavKey.Details> { key ->
            if (key.canOpen(access())) details(key) else denied()
        }
    }
}
