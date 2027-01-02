package ru.oneklass.products

import android.app.Application
import android.util.Log
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.session.SessionCleanup
import ru.oneklass.products.core.database.di.databaseModule
import ru.oneklass.products.core.database.model.CatalogCacheAccount
import ru.oneklass.products.core.database.store.CatalogCacheStore
import ru.oneklass.products.core.network.client.SaleorNetworkConfig
import ru.oneklass.products.core.network.di.networkModule
import ru.oneklass.products.core.network.di.sessionModule
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository
import ru.oneklass.products.feature.cart.impl.di.cartDataModule
import ru.oneklass.products.feature.cart.impl.di.cartDomainModule
import ru.oneklass.products.feature.cart.impl.di.cartPresentationModule
import ru.oneklass.products.feature.cart.impl.di.checkoutDataModule
import ru.oneklass.products.feature.catalog.impl.di.catalogDataModule
import ru.oneklass.products.feature.catalog.impl.di.catalogDomainModule
import ru.oneklass.products.feature.catalog.impl.di.catalogPresentationModule
import ru.oneklass.products.feature.orders.impl.di.ordersDataModule
import ru.oneklass.products.feature.orders.impl.di.ordersDomainModule
import ru.oneklass.products.feature.orders.impl.di.ordersPresentationModule
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.impl.di.pickingDataModule
import ru.oneklass.products.feature.picking.impl.di.pickingDomainModule
import ru.oneklass.products.feature.picking.impl.di.pickingPresentationModule
import ru.oneklass.products.feature.stock.api.domain.repository.StockRepository
import ru.oneklass.products.feature.stock.impl.di.stockDataModule
import ru.oneklass.products.feature.stock.impl.di.stockDomainModule
import ru.oneklass.products.feature.stock.impl.di.stockPresentationModule

class OneKlassApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@OneKlassApplication)
            modules(appKoinModules())
        }
    }
}

internal fun appKoinModules(): List<Module> = listOf(
    applicationModule,
    networkModule,
    databaseModule,
    sessionModule,
    cartDataModule,
    cartDomainModule,
    cartPresentationModule,
    checkoutDataModule,
    catalogDataModule,
    catalogDomainModule,
    catalogPresentationModule,
    ordersDataModule,
    ordersDomainModule,
    ordersPresentationModule,
    pickingDataModule,
    pickingDomainModule,
    pickingPresentationModule,
    stockDataModule,
    stockDomainModule,
    stockPresentationModule
)

internal val applicationModule = module {
    single { SaleorNetworkConfig(endpointUrl = "https://store-bmtvxslx.eu.saleor.cloud/graphql/") }
    single<AnalyticsTracker> {
        AnalyticsTracker { screen ->
            if (Log.isLoggable("OneKlass", Log.DEBUG)) Log.d("OneKlass", screen.value)
        }
    }
    single<SessionCleanup> {
        // Репозитории зависят от SessionReader; получаем их лениво после создания сессии.
        SessionCleanup { previous ->
            get<CartRepository>().clearLocalSession()
            previous?.let { get<CatalogCacheStore>().clearAccount(CatalogCacheAccount.Authenticated(it.userId)) }
            get<PickingRepository>().clearLocalSession()
            get<StockRepository>().clearLocalSession()
        }
    }
    viewModel { AppSessionViewModel(get(), get()) }
}
