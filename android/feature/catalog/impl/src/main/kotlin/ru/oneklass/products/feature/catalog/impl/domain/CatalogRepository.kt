package ru.oneklass.products.feature.catalog.impl.domain

import ru.oneklass.products.core.model.AccessScope

interface CatalogRepository {
    suspend fun getPage(accessScope: AccessScope?, request: CatalogPageRequest): Result<CatalogPageResult>
}
