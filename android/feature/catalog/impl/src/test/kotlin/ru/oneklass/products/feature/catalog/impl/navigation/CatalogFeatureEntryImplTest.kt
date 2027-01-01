package ru.oneklass.products.feature.catalog.impl.navigation

import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.oneklass.products.feature.catalog.api.navigation.CatalogNavKey

class CatalogFeatureEntryImplTest {
    @Test
    fun `when entries are resolved then each product and the catalog have distinct stable content keys`() {
        val feature = CatalogFeatureEntryImpl(catalog = {}, product = {})
        val provider = entryProvider<NavKey> { feature.register(this) }
        val product = CatalogNavKey.Product("first")

        val root = provider(CatalogNavKey.Root)
        val first = provider(product)
        val second = provider(CatalogNavKey.Product("second"))

        assertEquals(3, setOf(root.contentKey, first.contentKey, second.contentKey).size)
        assertEquals(first.contentKey, provider(product.copy()).contentKey)
    }
}
