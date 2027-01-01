package ru.oneklass.products.feature.orders.impl.di

import org.koin.dsl.module
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderHistoryUseCase
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderUseCase
import ru.oneklass.products.feature.orders.impl.domain.usecase.GetOrderHistoryUseCaseImpl
import ru.oneklass.products.feature.orders.impl.domain.usecase.GetOrderUseCaseImpl

val ordersDomainModule = module {
    factory<GetOrderHistoryUseCase> {
        GetOrderHistoryUseCaseImpl(
            session = get(),
            orders = get()
        )
    }
    factory<GetOrderUseCase> {
        GetOrderUseCaseImpl(
            session = get(),
            orders = get()
        )
    }
}
