package ru.oneklass.products.core.network.di

import org.koin.dsl.module
import ru.oneklass.products.core.network.api.SaleorAuthApi
import ru.oneklass.products.core.network.api.SaleorAuthApiImpl
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.client.createSaleorGraphQlClient

/** Регистрирует сетевой клиент Saleor GraphQL и API аутентификации. */
val networkModule = module {
    single<SaleorGraphQlClient> {
        createSaleorGraphQlClient(
            config = get(),
            tokenProvider = getOrNull()
        )
    }
    single<SaleorAuthApi> { SaleorAuthApiImpl(client = get()) }
}
