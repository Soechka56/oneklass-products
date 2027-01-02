package ru.oneklass.products

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.navigation.CartNavKey
import ru.oneklass.products.feature.catalog.api.navigation.CatalogNavKey
import ru.oneklass.products.feature.orders.api.navigation.OrdersNavKey
import ru.oneklass.products.feature.picking.api.navigation.PickingNavKey

internal fun resolveStartDestination(access: AccessScope?): NavKey {
    if (access?.role == UserRole.EMPLOYEE) {
        val storeId = access.activeStoreId?.takeIf(access::canManageStore)
        return if (storeId != null) PickingNavKey.Queue(storeId.value) else Profile
    }
    return CatalogNavKey.Root
}

internal fun popBack(stack: NavBackStack<NavKey>) {
    if (stack.size > 1) stack.removeAt(stack.lastIndex)
}

internal fun openSignInRoute(stack: NavBackStack<NavKey>, role: UserRole?) {
    if (role == null && stack.lastOrNull() != SignIn) stack.add(SignIn)
}

internal fun openProfileRoute(stack: NavBackStack<NavKey>) {
    if (stack.lastOrNull() != Profile) stack.add(Profile)
}

internal fun openProductRoute(stack: NavBackStack<NavKey>, productId: String) {
    if (productId.isBlank()) return
    if (stack.lastOrNull() == CatalogNavKey.Root) stack.add(CatalogNavKey.Product(productId))
}

internal fun returnToCatalogRoot(stack: NavBackStack<NavKey>) {
    while (stack.size > 1 && stack.last() != CatalogNavKey.Root) {
        stack.removeAt(stack.lastIndex)
    }
}

internal fun openCartRoute(stack: NavBackStack<NavKey>, access: AccessScope?, onSignIn: () -> Unit) {
    if (!CartNavKey.Root.canOpen(access)) {
        onSignIn()
        return
    }
    switchCustomerSecondaryTab(stack, CartNavKey.Root)
}

internal fun openOrdersHistoryRoute(stack: NavBackStack<NavKey>, access: AccessScope?, onSignIn: () -> Unit) {
    if (!OrdersNavKey.History.canOpen(access)) {
        onSignIn()
        return
    }
    switchCustomerSecondaryTab(stack, OrdersNavKey.History)
}

internal fun openCheckoutRoute(
    stack: NavBackStack<NavKey>,
    access: AccessScope?,
    fulfillment: FulfillmentType,
    onSignIn: () -> Unit
) {
    val key = CartNavKey.Checkout(fulfillment)
    if (!key.canOpen(access)) {
        onSignIn()
        return
    }
    if (stack.lastOrNull() !is CartNavKey.Checkout) {
        stack.add(key)
    }
}

internal fun openOrderDetailsRoute(stack: NavBackStack<NavKey>, access: AccessScope?, orderId: String) {
    if (orderId.isBlank()) return
    val key = OrdersNavKey.Details(orderId)
    if (!key.canOpen(access)) return
    if (stack.lastOrNull() != key) {
        stack.add(key)
    }
}

internal fun openConfirmedOrderRoute(stack: NavBackStack<NavKey>, access: AccessScope?, orderId: String) {
    if (orderId.isBlank()) return
    val key = OrdersNavKey.Details(orderId)
    if (!key.canOpen(access)) return
    // Убираем завершённый Checkout из истории, чтобы Back не возвращал на оформленную корзину.
    while (stack.isNotEmpty() && stack.last() is CartNavKey.Checkout) {
        stack.removeAt(stack.lastIndex)
    }
    if (stack.lastOrNull() != key) {
        stack.add(key)
    }
}

private fun switchCustomerSecondaryTab(stack: NavBackStack<NavKey>, target: NavKey) {
    val existingIndex = stack.indexOf(target)
    if (existingIndex >= 0) {
        while (stack.lastIndex > existingIndex) stack.removeAt(stack.lastIndex)
        return
    }
    if (stack.firstOrNull() == CatalogNavKey.Root) {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    stack.add(target)
}
