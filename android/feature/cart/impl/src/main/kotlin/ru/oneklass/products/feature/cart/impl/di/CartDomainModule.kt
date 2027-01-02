package ru.oneklass.products.feature.cart.impl.di

import org.koin.dsl.module
import ru.oneklass.products.feature.cart.api.domain.usecase.ClearCartUseCase
import ru.oneklass.products.feature.cart.api.domain.usecase.SetCartQuantityUseCase
import ru.oneklass.products.feature.cart.impl.domain.usecase.ClearCartUseCaseImpl
import ru.oneklass.products.feature.cart.impl.domain.usecase.SetCartQuantityUseCaseImpl

val cartDomainModule = module {
    factory<SetCartQuantityUseCase> {
        SetCartQuantityUseCaseImpl(
            session = get(),
            cart = get()
        )
    }
    factory<ClearCartUseCase> {
        ClearCartUseCaseImpl(
            session = get(),
            cart = get()
        )
    }
}
