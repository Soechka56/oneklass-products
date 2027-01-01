package ru.oneklass.products.feature.catalog.impl.di

import org.koin.dsl.module
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetCatalogProductsUseCase
import ru.oneklass.products.feature.catalog.impl.domain.usecase.GetCatalogProductsUseCaseImpl

val catalogDomainModule = module {
    factory<GetCatalogProductsUseCase> {
        GetCatalogProductsUseCaseImpl(
            session = get(),
            repository = get()
        )
    }
}
