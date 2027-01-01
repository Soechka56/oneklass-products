package ru.oneklass.products.feature.orders.api.navigation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.serialization.NavBackStackSerializer
import androidx.navigation3.runtime.serialization.NavKeySerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole

class OrdersNavKeyTest {
    @Test
    fun `when details are restored then only the opaque order ID survives with history`() {
        val details = OrdersNavKey.Details("id+=/21")
        val stack = NavBackStack<NavKey>(OrdersNavKey.History, details)
        val serializer = NavBackStackSerializer(NavKeySerializer<NavKey>())

        val restored = Json.decodeFromString(serializer, Json.encodeToString(serializer, stack))

        assertEquals(listOf(OrdersNavKey.History, details), restored.toList())
        val payload = Json.encodeToJsonElement(OrdersNavKey.Details.serializer(), details)
        assertEquals(setOf("orderId"), payload.jsonObject.keys)
    }

    @Test
    fun `when order ID is blank then construction and restoration reject it`() {
        assertThrows(IllegalArgumentException::class.java) { OrdersNavKey.Details(" ") }
        assertThrows(IllegalArgumentException::class.java) {
            Json.decodeFromString<OrdersNavKey.Details>("""{"orderId":""}""")
        }
    }

    @Test
    fun `when user logs out or becomes employee then customer order routes are unavailable`() {
        val user = AccessScope(UserId("buyer"), UserRole.CUSTOMER, null, generation = SessionGeneration.INITIAL)
        val employee = user.switchAccount(UserId("picker"), UserRole.EMPLOYEE, null)

        for (key in listOf(OrdersNavKey.History, OrdersNavKey.Details("id"))) {
            assertTrue(key.canOpen(user))
            assertFalse(key.canOpen(null))
            assertFalse(key.canOpen(employee))
        }
    }
}
