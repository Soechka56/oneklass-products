package ru.oneklass.products.feature.cart.impl.di

import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutConfirmationHandler
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutRepository
import ru.oneklass.products.feature.cart.api.domain.usecase.CompleteCheckoutUseCase
import ru.oneklass.products.feature.cart.api.domain.usecase.PrepareCheckoutConfirmationUseCase
import ru.oneklass.products.feature.cart.impl.data.MockEngineCartGraphQlClient
import ru.oneklass.products.feature.cart.impl.data.respondJson
import ru.oneklass.products.feature.cart.impl.domain.usecase.SaleorCheckoutConfirmationHandler
import ru.oneklass.products.feature.cart.impl.presentation.checkout.CheckoutViewModel

@OptIn(ExperimentalCoroutinesApi::class)
class CheckoutDataModuleTest {

    @Test
    fun `when checkoutDataModule loads in Koin then checkout repository use cases handler and viewModel resolve`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        val client = MockEngineCartGraphQlClient(MockEngine { respondJson("""{"data":{}}""") })
        val app = koinApplication {
            modules(
                module {
                    single<SessionReader> {
                        object : SessionReader {
                            override val access = MutableStateFlow<AccessScope?>(null)
                        }
                    }
                    single<SaleorGraphQlClient> { client }
                    single<AnalyticsTracker> { AnalyticsTracker { } }
                },
                cartDataModule,
                checkoutDataModule
            )
        }
        try {
            val koin = app.koin
            assertNotNull(koin.get<CheckoutRepository>())
            assertNotNull(koin.get<PrepareCheckoutConfirmationUseCase>())
            assertNotNull(koin.get<CompleteCheckoutUseCase>())
            assertTrue(koin.get<CheckoutConfirmationHandler>() is SaleorCheckoutConfirmationHandler)
            assertNotNull(koin.get<CheckoutViewModel>())
        } finally {
            app.close()
            client.close()
            Dispatchers.resetMain()
        }
    }
}
