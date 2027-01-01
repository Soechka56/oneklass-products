package ru.oneklass.products.feature.catalog.impl.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataErrorReason
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageResult
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.repository.CatalogRepository
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetCatalogProductsUseCase

class GetCatalogProductsUseCaseImpl(private val session: SessionReader, private val repository: CatalogRepository) :
    GetCatalogProductsUseCase {
    override suspend operator fun invoke(origin: AccessScope?, request: CatalogPageRequest): Result<CatalogPageResult> {
        currentCoroutineContext().ensureActive()

        if (origin?.role == UserRole.EMPLOYEE) {
            return Result.failure(SecurityException("Employee session cannot access customer catalog"))
        }
        ensureOriginCurrent(origin, "Catalog access scope changed before request")

        val result = repository.getPage(origin, request) { isOriginCurrent(origin) }
        currentCoroutineContext().ensureActive()

        val failure = result.exceptionOrNull()
        if (failure is CancellationException) throw failure

        // Отбрасываем ответ, если за время загрузки сменилась сессия, точка или поколение доступа.
        ensureOriginCurrent(origin, "Catalog access scope changed during request")

        return result.mapCatching { page ->
            validatePageIdentifiers(page)
            page
        }
    }

    override suspend operator fun invoke(request: CatalogPageRequest): Result<CatalogPageResult> =
        invoke(origin = session.access.value, request = request)

    private fun isOriginCurrent(origin: AccessScope?): Boolean {
        val current = session.access.value
        return when (origin) {
            null -> current == null
            else -> !origin.isStaleFor(current)
        }
    }

    private fun ensureOriginCurrent(origin: AccessScope?, message: String) {
        if (!isOriginCurrent(origin)) throw CancellationException(message)
    }

    private fun validatePageIdentifiers(page: CatalogPageResult) {
        val productIds = HashSet<String>(page.products.size)
        val variantIds = HashSet<String>()
        for (product in page.products) {
            if (product.productId.isBlank()) {
                failCatalogData(CatalogDataErrorReason.INVALID_RESPONSE_SHAPE, "Catalog productId must not be blank")
            }
            if (!productIds.add(product.productId)) {
                failCatalogData(
                    CatalogDataErrorReason.DUPLICATE_ID,
                    "Duplicate productId '${product.productId}' in catalog page"
                )
            }
            validateProductVariants(product, variantIds)
        }
        val collision = variantIds.firstOrNull { it in productIds }
        if (collision != null) {
            failCatalogData(
                CatalogDataErrorReason.ID_COLLISION,
                "Catalog variantId '$collision' collides with a productId"
            )
        }
    }

    private fun validateProductVariants(product: CatalogProduct, seenVariantIds: MutableSet<String>) {
        for (variant in product.variants) {
            if (variant.variantId.isBlank()) {
                failCatalogData(CatalogDataErrorReason.INVALID_RESPONSE_SHAPE, "Catalog variantId must not be blank")
            }
            if (variant.variantId == product.productId) {
                failCatalogData(
                    CatalogDataErrorReason.ID_COLLISION,
                    "Catalog variantId '${variant.variantId}' equals productId"
                )
            }
            if (!seenVariantIds.add(variant.variantId)) {
                failCatalogData(
                    CatalogDataErrorReason.DUPLICATE_ID,
                    "Duplicate variantId '${variant.variantId}' in catalog page"
                )
            }
        }
    }

    private fun failCatalogData(reason: CatalogDataErrorReason, message: String): Nothing =
        throw CatalogDataException(reason = reason, message = message)
}
