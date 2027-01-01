package ru.oneklass.products.feature.cart.api.navigation

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey

/** Подключает корзину и оформление заказа покупателя. */
interface CartFeatureEntry {
    /** Регистрирует маршруты в общем провайдере приложения. */
    fun register(scope: EntryProviderScope<NavKey>)
}
