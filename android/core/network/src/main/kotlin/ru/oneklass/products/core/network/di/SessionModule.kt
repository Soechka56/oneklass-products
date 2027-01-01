package ru.oneklass.products.core.network.di

import org.koin.dsl.bind
import org.koin.dsl.module
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.network.client.SaleorTokenProvider
import ru.oneklass.products.core.network.session.DefaultEmployeeAllowedStoresResolver
import ru.oneklass.products.core.network.session.EmployeeAllowedStoresResolver
import ru.oneklass.products.core.network.session.InMemorySessionTokenStorage
import ru.oneklass.products.core.network.session.SessionStore
import ru.oneklass.products.core.network.session.SessionStoreImpl
import ru.oneklass.products.core.network.session.SessionTokenHolder
import ru.oneklass.products.core.network.session.SessionTokenStorage

/**
 * Регистрирует управление сессией без циклических зависимостей Koin:
 * `SaleorGraphQlClient -> SaleorTokenProvider (SessionTokenHolder)` не зависит от `SessionStoreImpl`,
 * тогда как `SessionStoreImpl -> SaleorAuthApi -> SaleorGraphQlClient` обновляет `SessionTokenHolder`.
 */
val sessionModule = module {
    single { SessionTokenHolder() } bind SaleorTokenProvider::class
    single<SessionTokenStorage> { InMemorySessionTokenStorage() }
    single<EmployeeAllowedStoresResolver> { DefaultEmployeeAllowedStoresResolver }
    single<SessionStore> {
        SessionStoreImpl(
            authApi = get(),
            tokenHolder = get(),
            tokenStorage = get(),
            allowedStoresResolver = get(),
            cleanups = getAll()
        )
    } bind SessionReader::class
}
