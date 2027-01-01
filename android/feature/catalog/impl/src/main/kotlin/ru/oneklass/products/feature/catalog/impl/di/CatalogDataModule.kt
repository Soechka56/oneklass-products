package ru.oneklass.products.feature.catalog.impl.di

import org.koin.dsl.module
import ru.oneklass.products.feature.catalog.api.domain.repository.CatalogRepository
import ru.oneklass.products.feature.catalog.impl.data.repository.CatalogRepositoryImpl

val catalogDataModule = module {
    single<CatalogRepository> {
        CatalogRepositoryImpl(
            client = get(),
            cacheStore = get()
        )
    }
}
