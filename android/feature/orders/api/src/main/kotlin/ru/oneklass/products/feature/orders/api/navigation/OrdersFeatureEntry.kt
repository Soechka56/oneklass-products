package ru.oneklass.products.feature.orders.api.navigation

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey

/** Подключает историю и карточки заказов покупателя. */
interface OrdersFeatureEntry {
    /** Регистрирует маршруты в общем провайдере приложения. */
    fun register(scope: EntryProviderScope<NavKey>)
}
