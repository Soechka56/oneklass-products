package ru.oneklass.products.navigation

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
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.navigation.CartNavKey
import ru.oneklass.products.feature.catalog.api.navigation.CatalogNavKey
import ru.oneklass.products.feature.orders.api.navigation.OrdersNavKey
import ru.oneklass.products.feature.picking.api.navigation.PickingNavKey
import ru.oneklass.products.feature.stock.api.navigation.StockNavKey

class SessionNavigationTest {
    private val a = StoreId("a")
    private val b = StoreId("b")
    private val buyer = AccessScope(UserId("buyer"), UserRole.CUSTOMER, a, generation = SessionGeneration.INITIAL)
    private val staff = buyer.switchAccount(UserId("staff"), UserRole.EMPLOYEE, a, setOf(a, b))

    @Test
    fun `when access changes then each role starts in its own section and logout clears everything`() {
        val nav = SessionNavigation(null)
        assertTrue(nav.backStack.isEmpty())
        assertFalse(nav.open(buyer, CatalogNavKey.Root))

        nav.bind(buyer)
        assertEquals(listOf(CatalogNavKey.Root), nav.backStack)
        nav.bind(staff)
        assertEquals(listOf(PickingNavKey.Queue("a")), nav.backStack)
        nav.bind(null)
        assertTrue(nav.backStack.isEmpty())
        assertFalse(nav.back())
    }

    @Test
    fun `when staff has no active store then no protected route is available`() {
        val unassigned = staff.copy(activeStoreId = null)
        val nav = SessionNavigation(unassigned)

        assertTrue(nav.backStack.isEmpty())
        assertFalse(nav.open(unassigned, PickingNavKey.Queue("a")))
        assertFalse(nav.open(unassigned, StockNavKey.Inventory("a")))
    }

    @Test
    fun `when a link targets another role or an inactive store then navigation stays unchanged`() {
        val nav = SessionNavigation(buyer)
        assertFalse(nav.open(buyer, StockNavKey.Position("a", "milk")))
        assertFalse(nav.open(buyer, PickingNavKey.Queue("a")))
        nav.bind(staff)

        assertFalse(nav.open(staff, CartNavKey.Root))
        assertFalse(nav.open(staff, CatalogNavKey.Product("milk")))
        assertFalse(nav.open(staff, OrdersNavKey.Details("id")))
        assertFalse(nav.open(staff, PickingNavKey.Task("b", "id")))
        assertTrue(nav.open(staff, StockNavKey.Inventory("a")))
        assertEquals(listOf(PickingNavKey.Queue("a"), StockNavKey.Inventory("a")), nav.backStack)
    }

    @Test
    fun `when a customer repeats or revisits a destination then its state key is not duplicated`() {
        val nav = SessionNavigation(buyer)
        repeat(2) { assertTrue(nav.open(buyer, OrdersNavKey.History)) }
        assertTrue(nav.open(buyer, OrdersNavKey.Details("order")))
        nav.bind(buyer.copy())
        assertEquals(3, nav.backStack.size)
        nav.open(buyer, OrdersNavKey.History)

        assertEquals(listOf(CatalogNavKey.Root, OrdersNavKey.History), nav.backStack)
        assertTrue(nav.back())
        assertFalse(nav.back())
    }

    @Test
    fun `when checkout is restored for the same scope then pickup and delivery survive serialization`() {
        val serializer = NavBackStackSerializer(NavKeySerializer<NavKey>())
        for (method in FulfillmentType.entries) {
            val saved = NavBackStack<NavKey>(CatalogNavKey.Root, CartNavKey.Root, CartNavKey.Checkout(method))
            val restored = Json.decodeFromString(serializer, Json.encodeToString(serializer, saved))
            val nav = SessionNavigation(buyer.copy())

            assertTrue(nav.restore(buyer, restored))
            restored.clear()
            assertEquals(saved.toList(), nav.backStack)
        }
    }

    @Test
    fun `when a saved stack is inconsistent then even an accessible top screen is discarded`() {
        val nav = SessionNavigation(buyer)
        val root = CatalogNavKey.Root
        val stacks = listOf(
            emptyList(),
            listOf(CartNavKey.Root),
            listOf(root, root),
            listOf(root, StockNavKey.Inventory("a"), CartNavKey.Root)
        )

        for (keys in stacks) {
            nav.open(buyer, OrdersNavKey.History)
            assertFalse(nav.restore(buyer, keys))
            assertEquals(listOf(root), nav.backStack)
        }
    }

    @Test
    fun `when permissions narrow or the active store changes then staff cannot restore the old stack`() {
        val nav = SessionNavigation(staff)
        val saved = listOf(PickingNavKey.Queue("a"), PickingNavKey.Task("a", "task"))
        assertTrue(nav.restore(staff, saved))
        nav.bind(staff.copy(allowedStoreIds = setOf(a)))
        assertFalse(nav.restore(staff, saved))
        assertEquals(listOf(PickingNavKey.Queue("a")), nav.backStack)

        nav.bind(staff.switchStore(b))
        assertFalse(nav.restore(staff, saved))
        assertEquals(listOf(PickingNavKey.Queue("b")), nav.backStack)
    }

    @Test
    fun `when buyer signs back in then neither a stale action nor restoration replaces current navigation`() {
        val nav = SessionNavigation(buyer)
        val fresh = buyer.switchAccount(buyer.userId, buyer.role, a)
        nav.bind(fresh)
        nav.open(fresh, CartNavKey.Root)

        assertFalse(nav.open(buyer, OrdersNavKey.Details("order")))
        assertFalse(nav.restore(buyer, listOf(CatalogNavKey.Root, OrdersNavKey.History)))
        assertEquals(listOf(CatalogNavKey.Root, CartNavKey.Root), nav.backStack)
    }
}
