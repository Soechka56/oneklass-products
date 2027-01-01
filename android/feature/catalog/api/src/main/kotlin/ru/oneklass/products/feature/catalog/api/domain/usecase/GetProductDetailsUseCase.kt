package ru.oneklass.products.feature.catalog.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProductDetails

/** Загружает детали товара для PDP с проверкой области доступа и актуальности поколения сессии. */
interface GetProductDetailsUseCase {
    suspend operator fun invoke(
        origin: AccessScope?,
        productId: String,
        channelSlug: String
    ): Result<CatalogProductDetails>
}
