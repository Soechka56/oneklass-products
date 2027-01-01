package ru.oneklass.products.feature.cart.impl.di

import org.koin.dsl.binds
import org.koin.dsl.module
import ru.oneklass.products.feature.cart.api.domain.repository.CartActions
import ru.oneklass.products.feature.cart.api.domain.repository.CartReader
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository
import ru.oneklass.products.feature.cart.impl.data.repository.CartChannelResolver
import ru.oneklass.products.feature.cart.impl.data.repository.CartRepositoryImpl
import ru.oneklass.products.feature.cart.impl.data.repository.CheckoutIdStore
import ru.oneklass.products.feature.cart.impl.data.repository.DefaultCartChannelResolver
import ru.oneklass.products.feature.cart.impl.data.repository.InMemoryCheckoutIdStore

/**
 * Регистрирует удалённую корзину Saleor с единой реализацией [CartRepositoryImpl]
 * для [CartRepository], [CartReader] (чтение корзины из каталога) и [CartActions].
 */
val cartDataModule = module {
    single<CheckoutIdStore> { InMemoryCheckoutIdStore() }
    single<CartChannelResolver> { DefaultCartChannelResolver() }
    single {
        CartRepositoryImpl(
            session = get(),
            client = get(),
            checkoutIdStore = get(),
            channelResolver = get()
        )
    } binds arrayOf(CartRepository::class, CartReader::class, CartActions::class)
}
