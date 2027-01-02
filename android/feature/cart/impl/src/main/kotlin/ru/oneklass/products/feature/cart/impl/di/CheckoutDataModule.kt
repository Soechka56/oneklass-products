package ru.oneklass.products.feature.cart.impl.di

import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutConfirmationHandler
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutRepository
import ru.oneklass.products.feature.cart.api.domain.usecase.PrepareCheckoutConfirmationUseCase
import ru.oneklass.products.feature.cart.impl.data.repository.CheckoutRepositoryImpl
import ru.oneklass.products.feature.cart.impl.domain.usecase.DeferredCheckoutConfirmationHandler
import ru.oneklass.products.feature.cart.impl.domain.usecase.PrepareCheckoutConfirmationUseCaseImpl
import ru.oneklass.products.feature.cart.impl.presentation.checkout.CheckoutViewModel

/**
 * Регистрирует доступную часть оформления заказа Saleor (C3) поверх [CheckoutIdStore] и [SaleorGraphQlClient].
 */
val checkoutDataModule = module {
    single<CheckoutRepository> {
        CheckoutRepositoryImpl(
            session = get(),
            client = get(),
            checkoutIdStore = get(),
            channelResolver = get()
        )
    }
    factory<PrepareCheckoutConfirmationUseCase> {
        PrepareCheckoutConfirmationUseCaseImpl(session = get())
    }
    single<CheckoutConfirmationHandler> {
        DeferredCheckoutConfirmationHandler()
    }
    viewModel {
        CheckoutViewModel(
            session = get(),
            checkoutRepository = get(),
            analytics = get(),
            prepareCheckoutConfirmation = get(),
            confirmationHandler = get()
        )
    }
}
