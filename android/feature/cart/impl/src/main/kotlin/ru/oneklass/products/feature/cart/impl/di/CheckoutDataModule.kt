package ru.oneklass.products.feature.cart.impl.di

import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutConfirmationHandler
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutRepository
import ru.oneklass.products.feature.cart.api.domain.usecase.CompleteCheckoutUseCase
import ru.oneklass.products.feature.cart.api.domain.usecase.PrepareCheckoutConfirmationUseCase
import ru.oneklass.products.feature.cart.impl.data.repository.CheckoutRepositoryImpl
import ru.oneklass.products.feature.cart.impl.domain.usecase.CompleteCheckoutUseCaseImpl
import ru.oneklass.products.feature.cart.impl.domain.usecase.PrepareCheckoutConfirmationUseCaseImpl
import ru.oneklass.products.feature.cart.impl.domain.usecase.SaleorCheckoutConfirmationHandler
import ru.oneklass.products.feature.cart.impl.presentation.checkout.CheckoutViewModel

/**
 * Регистрирует оформление и завершение заказа Saleor поверх [CheckoutIdStore],
 * [CartRepository] и [SaleorGraphQlClient].
 */
val checkoutDataModule = module {
    single<CheckoutRepository> {
        val cartRepository = getOrNull<CartRepository>()
        CheckoutRepositoryImpl(
            session = get(),
            client = get(),
            checkoutIdStore = get(),
            channelResolver = get(),
            onOrderConfirmed = { scope -> cartRepository?.clearConfirmedCheckout(scope) }
        )
    }
    factory<PrepareCheckoutConfirmationUseCase> {
        PrepareCheckoutConfirmationUseCaseImpl(session = get())
    }
    factory<CompleteCheckoutUseCase> {
        CompleteCheckoutUseCaseImpl(
            session = get(),
            checkoutRepository = get()
        )
    }
    single<CheckoutConfirmationHandler> {
        SaleorCheckoutConfirmationHandler(completeCheckout = get())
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
