package ru.oneklass.products.core.network.di

import android.content.Context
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
import ru.oneklass.products.core.network.session.createAndroidEncryptedSessionTokenStorage

/**
 * Регистрирует управление сессией без циклических зависимостей Koin:
 * при наличии Android `Context` использует зашифрованное хранилище `AndroidKeyStore` + `AES-256-GCM`,
 * а в изолированных JVM-тестах без `Context` — безопасный in-memory fallback.
 */
val sessionModule = module {
    single { SessionTokenHolder() } bind SaleorTokenProvider::class
    single<SessionTokenStorage> {
        val context = getOrNull<Context>()
        if (context != null) {
            createAndroidEncryptedSessionTokenStorage(context)
        } else {
            InMemorySessionTokenStorage()
        }
    }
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
