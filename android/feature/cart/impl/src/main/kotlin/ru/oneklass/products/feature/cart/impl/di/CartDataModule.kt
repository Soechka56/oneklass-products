package ru.oneklass.products.feature.cart.impl.di

import android.content.Context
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
import ru.oneklass.products.feature.cart.impl.data.repository.createAndroidEncryptedCheckoutIdStore

/**
 * Регистрирует удалённую корзину Saleor с единой реализацией [CartRepositoryImpl]
 * и зашифрованным `AndroidKeyStore`-хранилищем `checkoutId` при наличии Android `Context`.
 */
val cartDataModule = module {
    single<CheckoutIdStore> {
        val context = getOrNull<Context>()
        if (context != null) {
            createAndroidEncryptedCheckoutIdStore(context)
        } else {
            InMemoryCheckoutIdStore()
        }
    }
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
