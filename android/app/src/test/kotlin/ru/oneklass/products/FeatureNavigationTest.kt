package ru.oneklass.products

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.serialization.NavBackStackSerializer
import androidx.navigation3.runtime.serialization.NavKeySerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.navigation.CartNavKey
import ru.oneklass.products.feature.cart.impl.navigation.CartFeatureEntryImpl
import ru.oneklass.products.feature.catalog.api.navigation.CatalogNavKey
import ru.oneklass.products.feature.catalog.impl.navigation.CatalogFeatureEntryImpl
import ru.oneklass.products.feature.orders.api.navigation.OrdersNavKey
import ru.oneklass.products.feature.orders.impl.navigation.OrdersFeatureEntryImpl
import ru.oneklass.products.feature.picking.api.navigation.PickingNavKey
import ru.oneklass.products.feature.picking.impl.navigation.PickingFeatureEntryImpl
import ru.oneklass.products.feature.stock.api.navigation.StockNavKey
import ru.oneklass.products.feature.stock.impl.navigation.StockFeatureEntryImpl
import ru.oneklass.products.navigation.SessionNavigation

class FeatureNavigationTest {
    private val provider = entryProvider<NavKey> {
        CatalogFeatureEntryImpl({}, {}).register(this)
        CartFeatureEntryImpl({ null }, {}, {}, {}).register(this)
        OrdersFeatureEntryImpl({ null }, {}, {}, {}).register(this)
        PickingFeatureEntryImpl({ null }, {}, {}, {}).register(this)
        StockFeatureEntryImpl({ null }, {}, {}, {}).register(this)
    }

    @Test
    fun `when all features share a provider then saved state keys stay distinct after restoration`() {
        val routes = NavBackStack<NavKey>(
            CatalogNavKey.Root,
            CatalogNavKey.Product("id"),
            CartNavKey.Root,
            CartNavKey.Checkout(FulfillmentType.PICKUP),
            CartNavKey.Checkout(FulfillmentType.DELIVERY),
            OrdersNavKey.History,
            OrdersNavKey.Details("id"),
            PickingNavKey.Queue("store"),
            PickingNavKey.Task("store", "id"),
            StockNavKey.Inventory("store"),
            StockNavKey.Position("store", "id")
        )
        val serializer = NavBackStackSerializer(NavKeySerializer<NavKey>())

        val restored = Json.decodeFromString(serializer, Json.encodeToString(serializer, routes))
        val keys = restored.map { provider(it).contentKey }

        assertEquals(routes.toList(), restored.toList())
        assertEquals(routes.map { provider(it).contentKey }, keys)
        assertEquals(routes.size, keys.distinct().size)
    }

    @Test
    fun `when store and entity IDs contain delimiters then content keys still isolate stores`() {
        val taskA = PickingNavKey.Task("a, taskId=b", "c")
        val taskB = PickingNavKey.Task("a", "b, taskId=c")
        val stockA = StockNavKey.Position("a, variantId=b", "c")
        val stockB = StockNavKey.Position("a", "b, variantId=c")

        assertNotEquals(provider(taskA).contentKey, provider(taskB).contentKey)
        assertNotEquals(provider(stockA).contentKey, provider(stockB).contentKey)
    }

    @Test
    fun `when user logs out or switches account then back never exposes previous user stack`() {
        val store = StoreId("default-channel")
        val buyer = AccessScope(
            userId = UserId("buyer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = store,
            allowedStoreIds = setOf(store),
            generation = SessionGeneration.INITIAL
        )
        val employee = buyer.switchAccount(
            userId = UserId("staff-1"),
            role = UserRole.EMPLOYEE,
            activeStoreId = store,
            allowedStoreIds = setOf(store)
        )

        val nav = SessionNavigation(buyer)
        assertTrue(nav.open(buyer, OrdersNavKey.History))
        assertTrue(nav.open(buyer, OrdersNavKey.Details("ord-1")))
        assertEquals(3, nav.backStack.size)

        // После выхода стек пуст и Back не возвращает экран предыдущего покупателя.
        nav.bind(null)
        assertTrue(nav.backStack.isEmpty())
        assertFalse(nav.back())

        // После входа сотрудника стек стартует с очереди точки, а выход очищает и его.
        nav.bind(employee)
        assertEquals(listOf(PickingNavKey.Queue(store.value)), nav.backStack)
        assertTrue(nav.open(employee, StockNavKey.Inventory(store.value)))
        assertTrue(nav.open(employee, StockNavKey.Position(store.value, "var-1")))
        assertEquals(3, nav.backStack.size)

        nav.bind(null)
        assertTrue(nav.backStack.isEmpty())
        assertFalse(nav.back())
    }
}
