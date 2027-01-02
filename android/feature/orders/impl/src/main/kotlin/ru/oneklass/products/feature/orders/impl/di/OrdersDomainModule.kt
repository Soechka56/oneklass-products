package ru.oneklass.products.feature.orders.impl.di

import org.koin.dsl.module
import ru.oneklass.products.feature.orders.api.domain.usecase.GetCustomerOrderDetailsUseCase
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderHistoryPageUseCase
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderHistoryUseCase
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderUseCase
import ru.oneklass.products.feature.orders.api.domain.usecase.RespondToOrderShortageUseCase
import ru.oneklass.products.feature.orders.impl.domain.usecase.GetCustomerOrderDetailsUseCaseImpl
import ru.oneklass.products.feature.orders.impl.domain.usecase.GetOrderHistoryPageUseCaseImpl
import ru.oneklass.products.feature.orders.impl.domain.usecase.GetOrderHistoryUseCaseImpl
import ru.oneklass.products.feature.orders.impl.domain.usecase.GetOrderUseCaseImpl
import ru.oneklass.products.feature.orders.impl.domain.usecase.RespondToOrderShortageUseCaseImpl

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
    factory<GetOrderHistoryPageUseCase> {
        GetOrderHistoryPageUseCaseImpl(
            session = get(),
            orders = get()
        )
    }
    factory<GetCustomerOrderDetailsUseCase> {
        GetCustomerOrderDetailsUseCaseImpl(
            session = get(),
            orders = get()
        )
    }
    factory<RespondToOrderShortageUseCase> {
        RespondToOrderShortageUseCaseImpl(
            session = get(),
            orders = get()
        )
    }
}
