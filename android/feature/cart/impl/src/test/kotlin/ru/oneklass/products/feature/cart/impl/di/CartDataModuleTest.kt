package ru.oneklass.products.feature.cart.impl.di

import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertSame
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.feature.cart.api.domain.repository.CartActions
import ru.oneklass.products.feature.cart.api.domain.repository.CartReader
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository
import ru.oneklass.products.feature.cart.api.domain.usecase.SetCartQuantityUseCase
import ru.oneklass.products.feature.cart.impl.data.MockEngineCartGraphQlClient
import ru.oneklass.products.feature.cart.impl.data.respondJson

class CartDataModuleTest {

    @Test
    fun `when cartDataModule and cartDomainModule load in Koin then single CartRepository backs all cart contracts`() {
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
                },
                cartDataModule,
                cartDomainModule
            )
        }
        try {
            val koin = app.koin
            val repository = koin.get<CartRepository>()
            val reader = koin.get<CartReader>()
            val actions = koin.get<CartActions>()
            val useCase = koin.get<SetCartQuantityUseCase>()

            assertSame(repository, reader)
            assertSame(repository, actions)
            assertSame(useCase::class.java, koin.get<SetCartQuantityUseCase>()::class.java)
        } finally {
            app.close()
            client.close()
        }
    }
}
