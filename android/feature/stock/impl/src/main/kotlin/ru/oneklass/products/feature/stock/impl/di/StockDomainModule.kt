package ru.oneklass.products.feature.stock.impl.di

import org.koin.dsl.module
import ru.oneklass.products.feature.stock.api.domain.usecase.GetStockPositionUseCase
import ru.oneklass.products.feature.stock.api.domain.usecase.GetStoreStockUseCase
import ru.oneklass.products.feature.stock.impl.domain.usecase.GetStockPositionUseCaseImpl
import ru.oneklass.products.feature.stock.impl.domain.usecase.GetStoreStockUseCaseImpl

val stockDomainModule = module {
    factory<GetStoreStockUseCase> {
        GetStoreStockUseCaseImpl(
            session = get(),
            repository = get()
        )
    }
    factory<GetStockPositionUseCase> {
        GetStockPositionUseCaseImpl(
            session = get(),
            repository = get()
        )
    }
}
