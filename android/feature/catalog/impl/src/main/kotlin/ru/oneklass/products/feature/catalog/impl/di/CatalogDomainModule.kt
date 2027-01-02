package ru.oneklass.products.feature.catalog.impl.di

import org.koin.dsl.module
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetCatalogCategoriesUseCase
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetCatalogProductsUseCase
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetProductDetailsUseCase
import ru.oneklass.products.feature.catalog.impl.domain.usecase.GetCatalogCategoriesUseCaseImpl
import ru.oneklass.products.feature.catalog.impl.domain.usecase.GetCatalogProductsUseCaseImpl
import ru.oneklass.products.feature.catalog.impl.domain.usecase.GetProductDetailsUseCaseImpl

val catalogDomainModule = module {
    factory<GetCatalogProductsUseCase> {
        GetCatalogProductsUseCaseImpl(
            session = get(),
            repository = get()
        )
    }
    factory<GetCatalogCategoriesUseCase> {
        GetCatalogCategoriesUseCaseImpl(
            session = get(),
            repository = get()
        )
    }
    factory<GetProductDetailsUseCase> {
        GetProductDetailsUseCaseImpl(
            session = get(),
            repository = get()
        )
    }
}
