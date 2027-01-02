package ru.oneklass.products.feature.catalog.impl.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogCategoryInfo
import ru.oneklass.products.feature.catalog.api.domain.repository.CatalogRepository
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetCatalogCategoriesUseCase

class GetCatalogCategoriesUseCaseImpl(private val session: SessionReader, private val repository: CatalogRepository) :
    GetCatalogCategoriesUseCase {
    override suspend operator fun invoke(origin: AccessScope?, channelSlug: String): Result<List<CatalogCategoryInfo>> {
        currentCoroutineContext().ensureActive()
        return when {
            origin?.role == UserRole.EMPLOYEE ->
                Result.failure(SecurityException("Employee session cannot access customer catalog"))
            channelSlug.isBlank() ->
                Result.failure(IllegalArgumentException("Catalog channelSlug must not be blank"))
            else -> loadCategories(origin, channelSlug)
        }
    }

    private suspend fun loadCategories(origin: AccessScope?, channelSlug: String): Result<List<CatalogCategoryInfo>> {
        ensureOriginCurrent(origin, "Catalog access scope changed before category request")

        val result = repository.getCategories(channelSlug)
        currentCoroutineContext().ensureActive()

        val failure = result.exceptionOrNull()
        if (failure is CancellationException) throw failure

        // Отбрасываем результат, если за время загрузки сменилась сессия, точка или поколение доступа.
        ensureOriginCurrent(origin, "Catalog access scope changed during category request")

        return result.map { categories ->
            val unique = LinkedHashMap<String, CatalogCategoryInfo>(categories.size)
            for (category in categories) {
                unique.putIfAbsent(category.id, category)
            }
            unique.values.toList()
        }
    }

    override suspend operator fun invoke(channelSlug: String): Result<List<CatalogCategoryInfo>> =
        invoke(origin = session.access.value, channelSlug = channelSlug)

    private fun ensureOriginCurrent(origin: AccessScope?, message: String) {
        val current = session.access.value
        val valid = when (origin) {
            null -> current == null
            else -> !origin.isStaleFor(current)
        }
        if (!valid) throw CancellationException(message)
    }
}
