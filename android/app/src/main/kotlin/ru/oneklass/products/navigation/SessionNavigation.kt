package ru.oneklass.products.navigation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import java.util.Collections
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.navigation.CartNavKey
import ru.oneklass.products.feature.catalog.api.navigation.CatalogNavKey
import ru.oneklass.products.feature.orders.api.navigation.OrdersNavKey
import ru.oneklass.products.feature.picking.api.navigation.PickingNavKey
import ru.oneklass.products.feature.stock.api.navigation.StockNavKey

internal class SessionNavigation(initial: AccessScope?) {
    private var access = initial
    private val stack = NavBackStack<NavKey>()

    val backStack: List<NavKey> = Collections.unmodifiableList(stack)

    init {
        reset()
    }

    fun bind(current: AccessScope?) {
        if (access == current) return
        access = current
        reset()
    }

    fun open(origin: AccessScope, key: NavKey): Boolean {
        if (access != origin || !key.permitted(origin)) return false

        val existing = stack.indexOf(key)
        if (existing < 0) {
            stack.add(key)
        } else {
            while (stack.lastIndex > existing) stack.removeAt(stack.lastIndex)
        }
        return true
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    // Область доступа до восстановления берётся из владельца сессии, а не из параметров ссылки.
    fun restore(origin: AccessScope, keys: List<NavKey>): Boolean {
        if (origin != access) return false
        val restored = keys.toList()
        val valid = canRestore(origin, restored)
        if (valid) {
            stack.clear()
            stack.addAll(restored)
        } else {
            reset()
        }
        return valid
    }

    private fun canRestore(origin: AccessScope, keys: List<NavKey>): Boolean = keys.isNotEmpty() &&
        keys.first() == origin.home() &&
        keys.all { it.permitted(origin) } &&
        keys.distinct().size == keys.size

    private fun reset() {
        stack.clear()
        access?.home()?.let(stack::add)
    }
}

private fun AccessScope.home(): NavKey? = when (role) {
    UserRole.CUSTOMER -> CatalogNavKey.Root
    UserRole.EMPLOYEE -> activeStoreId?.takeIf(::canManageStore)?.let { PickingNavKey.Queue(it.value) }
}

private fun NavKey.permitted(scope: AccessScope): Boolean = when (this) {
    is CatalogNavKey -> scope.role == UserRole.CUSTOMER
    is CartNavKey -> canOpen(scope)
    is OrdersNavKey -> canOpen(scope)
    is PickingNavKey -> canOpen(scope)
    is StockNavKey -> canOpen(scope)
    else -> false
}
