package ru.oneklass.products.feature.cart.impl.di

import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutRepository
import ru.oneklass.products.feature.cart.impl.data.repository.CheckoutRepositoryImpl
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
    viewModel {
        CheckoutViewModel(
            session = get(),
            checkoutRepository = get(),
            analytics = get()
        )
    }
}
