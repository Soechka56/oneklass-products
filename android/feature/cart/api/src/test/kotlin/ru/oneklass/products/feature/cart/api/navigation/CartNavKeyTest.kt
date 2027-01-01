package ru.oneklass.products.feature.cart.api.navigation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.serialization.NavBackStackSerializer
import androidx.navigation3.runtime.serialization.NavKeySerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole

class CartNavKeyTest {
    @Test
    fun `when checkout is restored then both pickup and delivery keep the selected method`() {
        val serializer = NavBackStackSerializer(NavKeySerializer<NavKey>())

        for (method in FulfillmentType.entries) {
            val checkout = CartNavKey.Checkout(method)
            val stack = NavBackStack<NavKey>(CartNavKey.Root, checkout)
            val encoded = Json.encodeToString(serializer, stack)

            assertEquals(listOf(CartNavKey.Root, checkout), Json.decodeFromString(serializer, encoded).toList())
        }
    }

    @Test
    fun `when session ends or switches to employee then restored cart and checkout are blocked`() {
        val user = AccessScope(UserId("buyer"), UserRole.CUSTOMER, null, generation = SessionGeneration.INITIAL)
        val employee = user.switchAccount(UserId("picker"), UserRole.EMPLOYEE, null)

        val routes = listOf(CartNavKey.Root) + FulfillmentType.entries.map { CartNavKey.Checkout(it) }

        for (key in routes) {
            assertTrue(key.canOpen(user))
            assertFalse(key.canOpen(null))
            assertFalse(key.canOpen(employee))
        }
    }
}
