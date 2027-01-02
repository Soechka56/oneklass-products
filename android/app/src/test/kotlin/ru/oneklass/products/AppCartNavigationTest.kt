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

class AppCartNavigationTest {
    private val store = StoreId("default-channel")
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
    fun `when guest taps cart or checkout then sign in opens instead of cart routes`() {
        val stack = NavBackStack<NavKey>(CatalogNavKey.Root)
        val openSignIn = { openSignInRoute(stack, role = null) }

        openCartRoute(stack, access = null, onSignIn = openSignIn)
        assertEquals(listOf(CatalogNavKey.Root, SignIn), stack.toList())

        popBack(stack)
        openCheckoutRoute(stack, access = null, fulfillment = FulfillmentType.PICKUP, onSignIn = openSignIn)
        assertEquals(listOf(CatalogNavKey.Root, SignIn), stack.toList())
    }

    @Test
    fun `when customer navigates catalog to cart to checkout and back then stack stays clean`() {
        val stack = NavBackStack<NavKey>(CatalogNavKey.Root)
        val openSignIn = { openSignInRoute(stack, role = buyer.role) }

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

        // Возврат в корзину и обратно в каталог.
        openCartRoute(stack, access = buyer, onSignIn = openSignIn)
        assertEquals(listOf(CatalogNavKey.Root, CartNavKey.Root), stack.toList())

        returnToCatalogRoot(stack)
        assertEquals(listOf(CatalogNavKey.Root), stack.toList())
    }

    @Test
    fun `when employee attempts to open cart or checkout then routes remain blocked`() {
        val stack = NavBackStack<NavKey>(Profile)
        var signInCalls = 0

        openCartRoute(stack, access = employee, onSignIn = { signInCalls += 1 })
        openCheckoutRoute(
            stack = stack,
            access = employee,
            fulfillment = FulfillmentType.PICKUP,
            onSignIn = { signInCalls += 1 }
        )

        assertEquals(listOf(Profile), stack.toList())
        assertEquals(2, signInCalls)
    }
}
