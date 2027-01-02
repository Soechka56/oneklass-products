package ru.oneklass.products.feature.catalog.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogCategoryInfo

/** Загружает непустые категории каталога канала с проверкой области доступа текущей сессии. */
interface GetCatalogCategoriesUseCase {
    /** Загружает категории канала [channelSlug] для зафиксированной области доступа [origin]. */
    suspend operator fun invoke(origin: AccessScope?, channelSlug: String): Result<List<CatalogCategoryInfo>>

    /** Загружает категории канала [channelSlug] для текущей области доступа из сессии. */
    suspend operator fun invoke(channelSlug: String): Result<List<CatalogCategoryInfo>>
}
