package ru.oneklass.products.feature.stock.impl

import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.oneklass.products.feature.stock.api.StockNavKey

class DefaultStockFeatureEntryTest {
    @Test
    fun `when the same variantId occurs in two stores then their saved state keys are different`() {
        val entry = DefaultStockFeatureEntry(access = { null }, denied = {}, inventory = {}, position = {})
        val provider = entryProvider<NavKey> { entry.register(this) }

        val keys = listOf(
            StockNavKey.Inventory("a"),
            StockNavKey.Inventory("b"),
            StockNavKey.Position("a", "1"),
            StockNavKey.Position("b", "1"),
            StockNavKey.Position("a", "2")
        )

        assertEquals(keys.size, keys.map { provider(it).contentKey }.distinct().size)
    }
}
