package ru.oneklass.products.feature.cart.impl.navigation

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.cart.api.navigation.CartFeatureEntry
import ru.oneklass.products.feature.cart.api.navigation.CartNavKey

class CartFeatureEntryImpl(
    private val access: @Composable () -> AccessScope?,
    private val denied: @Composable () -> Unit,
    private val cart: @Composable () -> Unit,
    private val checkout: @Composable (CartNavKey.Checkout) -> Unit
) : CartFeatureEntry {
    override fun register(scope: EntryProviderScope<NavKey>) {
        scope.entry<CartNavKey.Root>(clazzContentKey = { "cart:root" }) { key ->
            if (key.canOpen(access())) cart() else denied()
        }
        scope.entry<CartNavKey.Checkout> { key ->
            if (key.canOpen(access())) checkout(key) else denied()
        }
    }
}
