package ru.oneklass.products.core.network.di

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import ru.oneklass.products.core.common.session.SessionCleanup
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.network.api.SaleorAuthApi
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.client.SaleorNetworkConfig
import ru.oneklass.products.core.network.client.SaleorTokenProvider
import ru.oneklass.products.core.network.client.TEST_ENDPOINT_URL
import ru.oneklass.products.core.network.session.SessionStore
import ru.oneklass.products.core.network.session.SessionTokenHolder

class SessionModuleTest {

    @Test
    fun `when networkModule and sessionModule load in Koin then graph resolves without cycles`() = runTest {
        var cleaned = 0
        val app = koinApplication {
            modules(
                module {
                    single { SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL) }
                    single<SessionCleanup> { SessionCleanup { cleaned++ } }
                },
                networkModule,
                sessionModule
            )
        }
        try {
            val koin = app.koin
            val client = koin.get<SaleorGraphQlClient>()
            val authApi = koin.get<SaleorAuthApi>()
            val sessionStore = koin.get<SessionStore>()
            val sessionReader = koin.get<SessionReader>()
            val tokenProvider = koin.get<SaleorTokenProvider>()
            val tokenHolder = koin.get<SessionTokenHolder>()

            assertSame(sessionStore, sessionReader)
            assertSame(tokenHolder, tokenProvider)
            assertFalse(sessionStore.isPersistentStorageEnabled)
            assertNull(tokenProvider.accessToken())
            assertNull(sessionReader.access.value)

            sessionStore.logout()
            assertEquals(1, cleaned)

            client.close()
            assertSame(authApi, koin.get<SaleorAuthApi>())
        } finally {
            app.close()
        }
    }
}
