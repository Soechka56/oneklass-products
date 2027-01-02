package ru.oneklass.products.feature.stock.impl.di

import org.koin.dsl.module
import ru.oneklass.products.feature.stock.api.domain.repository.StockRepository
import ru.oneklass.products.feature.stock.impl.data.repository.StockRepositoryImpl

val stockDataModule = module {
    single<StockRepository> {
        StockRepositoryImpl(
            session = get(),
            client = get()
        )
    }
}
