package ru.oneklass.products.feature.catalog.impl.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProductDetails
import ru.oneklass.products.feature.catalog.api.domain.repository.ProductDetailsRepository
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetProductDetailsUseCase

class GetProductDetailsUseCaseImpl(
    private val session: SessionReader,
    private val repository: ProductDetailsRepository
) : GetProductDetailsUseCase {
    override suspend operator fun invoke(
        origin: AccessScope?,
        productId: String,
        channelSlug: String
    ): Result<CatalogProductDetails> {
        currentCoroutineContext().ensureActive()
        if (origin?.role == UserRole.EMPLOYEE) {
            return Result.failure(SecurityException("Employee session cannot access customer product details"))
        }
        ensureOriginCurrent(origin)

        val result = repository.getProductDetails(origin, productId, channelSlug)
        currentCoroutineContext().ensureActive()
        val failure = result.exceptionOrNull()
        if (failure is CancellationException) throw failure
        ensureOriginCurrent(origin)
        return result
    }

    private fun ensureOriginCurrent(origin: AccessScope?) {
        val current = session.access.value
        val valid = when (origin) {
            null -> current == null
            else -> !origin.isStaleFor(current)
        }
        if (!valid) {
            throw CancellationException("Catalog access scope changed during product details load")
        }
    }
}
