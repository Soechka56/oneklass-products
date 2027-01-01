package ru.oneklass.products.feature.stock.api.navigation

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey

/** Подключает остатки и партии для активной точки сотрудника. */
interface StockFeatureEntry {
    /** Регистрирует маршруты в общем провайдере приложения. */
    fun register(scope: EntryProviderScope<NavKey>)
}
