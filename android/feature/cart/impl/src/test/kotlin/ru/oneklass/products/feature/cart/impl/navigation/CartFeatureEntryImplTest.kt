package ru.oneklass.products.feature.cart.impl.navigation

import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.feature.cart.api.navigation.CartNavKey

class CartFeatureEntryImplTest {
    @Test
    fun `when fulfillment changes then checkout does not reuse the previous saved state`() {
        val entry = CartFeatureEntryImpl(access = { null }, denied = {}, cart = {}, checkout = {})
        val provider = entryProvider<NavKey> { entry.register(this) }

        val keys = listOf(CartNavKey.Root) + FulfillmentType.entries.map { CartNavKey.Checkout(it) }

        assertEquals(3, keys.map { provider(it).contentKey }.distinct().size)
    }
}
