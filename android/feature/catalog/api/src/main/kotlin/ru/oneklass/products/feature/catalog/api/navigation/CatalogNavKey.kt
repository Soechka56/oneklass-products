package ru.oneklass.products.feature.catalog.api.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Маршруты покупателя. Данные товара загружаются заново в текущей области доступа. */
@Serializable
sealed interface CatalogNavKey : NavKey {
    /** Список товаров выбранного магазина. */
    @Serializable
    data object Root : CatalogNavKey

    /** Карточка товара с непрозрачным идентификатором из каталога. */
    @Serializable
    data class Product(val productId: String) : CatalogNavKey {
        init {
            require(productId.isNotBlank()) { "Product ID must not be blank" }
        }
    }
}
