package ru.oneklass.products.feature.cart.impl.di

import androidx.lifecycle.viewModelScope
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.feature.cart.api.domain.repository.CartReader
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository
import ru.oneklass.products.feature.cart.api.domain.usecase.ClearCartUseCase
import ru.oneklass.products.feature.cart.api.domain.usecase.SetCartQuantityUseCase
import ru.oneklass.products.feature.cart.impl.data.MockEngineCartGraphQlClient
import ru.oneklass.products.feature.cart.impl.data.respondJson
import ru.oneklass.products.feature.cart.impl.presentation.basket.CartMessageProvider
import ru.oneklass.products.feature.cart.impl.presentation.basket.CartViewModel

@OptIn(ExperimentalCoroutinesApi::class)
class CartPresentationModuleTest {

    @Test
    fun `when cart modules load in Koin then CartViewModel and use cases resolve and track cart_basket screen`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val openedScreens = mutableListOf<AnalyticsScreen>()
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
                        single<AnalyticsTracker> { AnalyticsTracker { openedScreens += it } }
                    },
                    cartDataModule,
                    cartDomainModule,
                    cartPresentationModule
                )
            }
            var viewModel: CartViewModel? = null
            try {
                val koin = app.koin
                assertSame(koin.get<CartRepository>(), koin.get<CartReader>())
                assertNotNull(koin.get<SetCartQuantityUseCase>())
                assertNotNull(koin.get<ClearCartUseCase>())
                assertNotNull(koin.get<CartMessageProvider>())

                viewModel = koin.get<CartViewModel>()
                runCurrent()
                assertEquals(listOf(AnalyticsScreen("cart_basket")), openedScreens)
            } finally {
                viewModel?.viewModelScope?.cancel()
                runCurrent()
                app.close()
                client.close()
                Dispatchers.resetMain()
            }
        }
}
