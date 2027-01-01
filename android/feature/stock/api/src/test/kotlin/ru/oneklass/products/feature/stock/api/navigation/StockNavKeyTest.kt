package ru.oneklass.products.feature.stock.api.navigation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.serialization.NavBackStackSerializer
import androidx.navigation3.runtime.serialization.NavKeySerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole

class StockNavKeyTest {
    private val first = StoreId("first")
    private val second = StoreId("second")
    private val employee = AccessScope(
        UserId("picker"),
        UserRole.EMPLOYEE,
        first,
        setOf(first, second),
        SessionGeneration.INITIAL
    )
    private val routes = listOf(StockNavKey.Inventory(first.value), StockNavKey.Position(first.value, "id/+="))

    @Test
    fun `when stock stack is restored then store and item IDs survive`() {
        val serializer = NavBackStackSerializer(NavKeySerializer<NavKey>())
        val stack = NavBackStack<NavKey>(*routes.toTypedArray())

        val restored = Json.decodeFromString(serializer, Json.encodeToString(serializer, stack))

        assertEquals(routes, restored.toList())
    }

    @Test
    fun `when changing between permitted stores then the original stock stack becomes inaccessible`() {
        val moved = employee.switchStore(second)

        for (route in routes) {
            assertTrue(route.canOpen(employee))
            assertFalse(route.canOpen(moved))
        }
        assertTrue(StockNavKey.Position(second.value, "id/+=").canOpen(moved))
        assertFalse(StockNavKey.Position("other", "id/+=").canOpen(employee))
    }

    @Test
    fun `when role or active store is missing then even saved stock routes are blocked`() {
        val customer = employee.switchAccount(UserId("buyer"), UserRole.CUSTOMER, first)

        for (route in routes) {
            assertFalse(route.canOpen(null))
            assertFalse(route.canOpen(customer))
            assertFalse(route.canOpen(employee.copy(activeStoreId = null)))
        }
    }

    @Test
    fun `when store or item ID is blank then stock links are invalid`() {
        assertThrows(IllegalArgumentException::class.java) { StockNavKey.Inventory("") }
        assertThrows(IllegalArgumentException::class.java) { StockNavKey.Position(" ", "valid") }
        assertThrows(IllegalArgumentException::class.java) { StockNavKey.Position("first", " ") }
        assertThrows(IllegalArgumentException::class.java) {
            Json.decodeFromString<StockNavKey.Position>("""{"storeId":"first","variantId":""}""")
        }
    }
}
