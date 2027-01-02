package ru.oneklass.products

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import org.junit.Assert.assertEquals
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

class AppCartNavigationTest {
    private val store = StoreId("default-channel")
    private val otherStore = StoreId("channel-pln")
    private val buyer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )
    private val employee = AccessScope(
        userId = UserId("picker-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when guest taps cart checkout or orders then sign in opens instead of customer routes`() {
        val stack = NavBackStack<NavKey>(CatalogNavKey.Root)
        val openSignIn = { openSignInRoute(stack, role = null) }

        openCartRoute(stack, access = null, onSignIn = openSignIn)
        assertEquals(listOf(CatalogNavKey.Root, SignIn), stack.toList())

        popBack(stack)
        openOrdersHistoryRoute(stack, access = null, onSignIn = openSignIn)
        assertEquals(listOf(CatalogNavKey.Root, SignIn), stack.toList())

        popBack(stack)
        openCheckoutRoute(stack, access = null, fulfillment = FulfillmentType.PICKUP, onSignIn = openSignIn)
        assertEquals(listOf(CatalogNavKey.Root, SignIn), stack.toList())

        popBack(stack)
        openOrderDetailsRoute(stack, access = null, orderId = "ord-1")
        assertEquals(listOf(CatalogNavKey.Root), stack.toList())
    }

    @Test
    fun `when customer navigates catalog cart orders checkout and confirmed order then stack stays clean`() {
        val stack = NavBackStack<NavKey>(CatalogNavKey.Root)
        val openSignIn = { openSignInRoute(stack, role = buyer.role) }

        openCartRoute(stack, access = buyer, onSignIn = openSignIn)
        assertEquals(listOf(CatalogNavKey.Root, CartNavKey.Root), stack.toList())

        // Переключение Cart <-> Orders заменяет вторичную вкладку без дубликатов.
        openOrdersHistoryRoute(stack, access = buyer, onSignIn = openSignIn)
        assertEquals(listOf(CatalogNavKey.Root, OrdersNavKey.History), stack.toList())

        openOrderDetailsRoute(stack, access = buyer, orderId = "ord-100")
        assertEquals(listOf(CatalogNavKey.Root, OrdersNavKey.History, OrdersNavKey.Details("ord-100")), stack.toList())

        popBack(stack)
        assertEquals(listOf(CatalogNavKey.Root, OrdersNavKey.History), stack.toList())

        openCartRoute(stack, access = buyer, onSignIn = openSignIn)
        assertEquals(listOf(CatalogNavKey.Root, CartNavKey.Root), stack.toList())

        openCheckoutRoute(stack, access = buyer, fulfillment = FulfillmentType.DELIVERY, onSignIn = openSignIn)
        assertEquals(
            listOf(CatalogNavKey.Root, CartNavKey.Root, CartNavKey.Checkout(FulfillmentType.DELIVERY)),
            stack.toList()
        )

        // Повторный вызов Checkout не дублирует маршрут в стеке.
        openCheckoutRoute(stack, access = buyer, fulfillment = FulfillmentType.PICKUP, onSignIn = openSignIn)
        assertEquals(3, stack.size)

        // Подтверждённый заказ удаляет Checkout и открывает OrderDetails; Back ведёт в Cart, не в Checkout.
        openConfirmedOrderRoute(stack, access = buyer, orderId = "ord-200")
        assertEquals(
            listOf(CatalogNavKey.Root, CartNavKey.Root, OrdersNavKey.Details("ord-200")),
            stack.toList()
        )
        popBack(stack)
        assertEquals(listOf(CatalogNavKey.Root, CartNavKey.Root), stack.toList())

        returnToCatalogRoot(stack)
        assertEquals(listOf(CatalogNavKey.Root), stack.toList())
    }

    @Test
    fun `when start destination is resolved then each role opens its authorized root screen`() {
        assertEquals(CatalogNavKey.Root, resolveStartDestination(null))
        assertEquals(CatalogNavKey.Root, resolveStartDestination(buyer))
        assertEquals(PickingNavKey.Queue(store.value), resolveStartDestination(employee))

        val employeeWithoutStore = employee.copy(activeStoreId = null, allowedStoreIds = emptySet())
        assertEquals(Profile, resolveStartDestination(employeeWithoutStore))

        val employeeUnselectedStore = employee.copy(activeStoreId = null, allowedStoreIds = setOf(store, otherStore))
        assertEquals(Profile, resolveStartDestination(employeeUnselectedStore))
    }

    @Test
    fun `when employee navigates queue task stock position and profile then back stack stays clean and scoped`() {
        val stack = NavBackStack<NavKey>(resolveStartDestination(employee))
        assertEquals(listOf(PickingNavKey.Queue(store.value)), stack.toList())

        openPickingTaskRoute(stack, employee, store, "ord-55")
        assertEquals(
            listOf(PickingNavKey.Queue(store.value), PickingNavKey.Task(store.value, "ord-55")),
            stack.toList()
        )

        // Чужая точка отклоняется.
        openPickingTaskRoute(stack, employee, otherStore, "ord-99")
        assertEquals(2, stack.size)

        popBack(stack)
        assertEquals(listOf(PickingNavKey.Queue(store.value)), stack.toList())

        openStockInventoryRoute(stack, employee)
        assertEquals(listOf(PickingNavKey.Queue(store.value), StockNavKey.Inventory(store.value)), stack.toList())

        openStockPositionRoute(stack, employee, store, "var-1")
        assertEquals(
            listOf(
                PickingNavKey.Queue(store.value),
                StockNavKey.Inventory(store.value),
                StockNavKey.Position(store.value, "var-1")
            ),
            stack.toList()
        )

        // Чужая точка для остатков отклоняется.
        openStockPositionRoute(stack, employee, otherStore, "var-2")
        assertEquals(3, stack.size)

        openPickingQueueRoute(stack, employee)
        assertEquals(listOf(PickingNavKey.Queue(store.value)), stack.toList())

        openProfileRoute(stack)
        assertEquals(listOf(PickingNavKey.Queue(store.value), Profile), stack.toList())
        popBack(stack)
        assertEquals(listOf(PickingNavKey.Queue(store.value)), stack.toList())
    }

    @Test
    fun `when roles attempt cross-role navigation then customer and employee areas remain strictly isolated`() {
        val employeeStack = NavBackStack<NavKey>(resolveStartDestination(employee))
        var signInCalls = 0

        openCartRoute(employeeStack, access = employee, onSignIn = { signInCalls += 1 })
        openOrdersHistoryRoute(employeeStack, access = employee, onSignIn = { signInCalls += 1 })
        openCheckoutRoute(
            stack = employeeStack,
            access = employee,
            fulfillment = FulfillmentType.PICKUP,
            onSignIn = { signInCalls += 1 }
        )
        openOrderDetailsRoute(employeeStack, access = employee, orderId = "ord-1")
        openConfirmedOrderRoute(employeeStack, access = employee, orderId = "ord-1")

        assertEquals(listOf(PickingNavKey.Queue(store.value)), employeeStack.toList())
        assertEquals(3, signInCalls)

        val buyerStack = NavBackStack<NavKey>(CatalogNavKey.Root)
        openPickingQueueRoute(buyerStack, access = buyer)
        openPickingTaskRoute(buyerStack, access = buyer, storeId = store, orderId = "ord-1")
        openStockInventoryRoute(buyerStack, access = buyer)
        openStockPositionRoute(buyerStack, access = buyer, storeId = store, variantId = "var-1")
        assertEquals(listOf(CatalogNavKey.Root), buyerStack.toList())

        val guestStack = NavBackStack<NavKey>(CatalogNavKey.Root)
        openPickingQueueRoute(guestStack, access = null)
        openPickingTaskRoute(guestStack, access = null, storeId = store, orderId = "ord-1")
        openStockInventoryRoute(guestStack, access = null)
        openStockPositionRoute(guestStack, access = null, storeId = store, variantId = "var-1")
        assertEquals(listOf(CatalogNavKey.Root), guestStack.toList())
    }
}
