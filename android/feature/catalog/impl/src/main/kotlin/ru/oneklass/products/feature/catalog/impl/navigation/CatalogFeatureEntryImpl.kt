package ru.oneklass.products.feature.catalog.impl.navigation

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import ru.oneklass.products.feature.catalog.api.navigation.CatalogFeatureEntry
import ru.oneklass.products.feature.catalog.api.navigation.CatalogNavKey

class CatalogFeatureEntryImpl(
    private val catalog: @Composable () -> Unit,
    private val product: @Composable (CatalogNavKey.Product) -> Unit
) : CatalogFeatureEntry {
    override fun register(scope: EntryProviderScope<NavKey>) {
        scope.entry<CatalogNavKey.Root> { catalog() }
        scope.entry<CatalogNavKey.Product> { key -> product(key) }
    }
}
