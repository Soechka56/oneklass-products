package ru.oneklass.products.feature.catalog.api.domain.repository

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogCategoryInfo
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageResult

interface CatalogRepository {
    suspend fun getPage(accessScope: AccessScope?, request: CatalogPageRequest): Result<CatalogPageResult>

    suspend fun getPage(
        accessScope: AccessScope?,
        request: CatalogPageRequest,
        shouldPersist: () -> Boolean
    ): Result<CatalogPageResult> = getPage(accessScope, request)

    suspend fun getCategories(channelSlug: String): Result<List<CatalogCategoryInfo>> = Result.success(emptyList())
}
