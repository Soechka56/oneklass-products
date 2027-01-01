package ru.oneklass.products.feature.catalog.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageResult

/** Загружает страницу каталога с проверкой области доступа текущей сессии. */
interface GetCatalogProductsUseCase {
    /** Выполняет загрузку страницы каталога для зафиксированной области доступа [origin]. */
    suspend operator fun invoke(origin: AccessScope?, request: CatalogPageRequest): Result<CatalogPageResult>

    /** Выполняет загрузку страницы каталога для текущей области доступа из сессии. */
    suspend operator fun invoke(request: CatalogPageRequest): Result<CatalogPageResult>
}
