package ru.oneklass.products.feature.stock.impl.di

import android.content.Context
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.stock.impl.presentation.inventory.DefaultStockMessageProvider
import ru.oneklass.products.feature.stock.impl.presentation.inventory.StockInventoryViewModel
import ru.oneklass.products.feature.stock.impl.presentation.inventory.StockMessageProvider
import ru.oneklass.products.feature.stock.impl.presentation.inventory.createAndroidStockMessageProvider

val stockPresentationModule = module {
    single<StockMessageProvider> {
        val context = getOrNull<Context>()
        if (context != null) {
            createAndroidStockMessageProvider(context)
        } else {
            DefaultStockMessageProvider
        }
    }
    viewModel { params ->
        StockInventoryViewModel(
            requestedStoreId = params.getOrNull<StoreId>(),
            initialVariantId = params.getOrNull<String>(),
            session = get(),
            getStoreStock = get(),
            getStockPosition = get(),
            repository = get(),
            analytics = get(),
            messageProvider = get()
        )
    }
}
