package ru.oneklass.products.feature.catalog.api.navigation

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey

/** Подключает каталог к общему стеку приложения. */
interface CatalogFeatureEntry {
    /** Регистрирует список и карточку товара в переданном провайдере Navigation 3. */
    fun register(scope: EntryProviderScope<NavKey>)
}
