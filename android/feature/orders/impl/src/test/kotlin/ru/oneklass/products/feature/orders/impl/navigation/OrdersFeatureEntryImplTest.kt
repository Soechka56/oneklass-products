package ru.oneklass.products.feature.orders.impl.navigation

import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.oneklass.products.feature.orders.api.navigation.OrdersNavKey

class OrdersFeatureEntryImplTest {
    @Test
    fun `when history and two orders open then their saved state keys are distinct`() {
        val entry = OrdersFeatureEntryImpl(access = { null }, denied = {}, history = {}, details = {})
        val provider = entryProvider<NavKey> { entry.register(this) }

        val keys = listOf(OrdersNavKey.History, OrdersNavKey.Details("a"), OrdersNavKey.Details("b"))

        assertEquals(3, keys.map { provider(it).contentKey }.distinct().size)
    }
}
