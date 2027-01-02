package ru.oneklass.products.feature.cart.impl.di

import android.content.Context
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import ru.oneklass.products.feature.cart.impl.presentation.basket.CartMessageProvider
import ru.oneklass.products.feature.cart.impl.presentation.basket.CartViewModel
import ru.oneklass.products.feature.cart.impl.presentation.basket.DefaultCartMessageProvider
import ru.oneklass.products.feature.cart.impl.presentation.basket.createAndroidCartMessageProvider

/** Регистрирует MVI ViewModel экрана корзины и провайдер локализованных сообщений. */
val cartPresentationModule = module {
    single<CartMessageProvider> {
        val context = getOrNull<Context>()
        if (context != null) {
            createAndroidCartMessageProvider(context)
        } else {
            DefaultCartMessageProvider
        }
    }
    viewModel {
        CartViewModel(
            session = get(),
            cartReader = get(),
            cartRepository = get(),
            setCartQuantity = get(),
            clearCart = get(),
            analytics = get(),
            messageProvider = get()
        )
    }
}
