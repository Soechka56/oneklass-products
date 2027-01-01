package ru.oneklass.products.feature.catalog.api.domain.repository

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProductDetails

/** Репозиторий загрузки актуальных деталей одного товара из Saleor. */
interface ProductDetailsRepository {
    /** Загружает карточку товара [productId] для канала [channelSlug] в контексте [accessScope]. */
    suspend fun getProductDetails(
        accessScope: AccessScope?,
        productId: String,
        channelSlug: String
    ): Result<CatalogProductDetails>
}
