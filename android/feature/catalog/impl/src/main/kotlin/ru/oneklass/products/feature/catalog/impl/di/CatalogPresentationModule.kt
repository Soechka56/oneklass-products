package ru.oneklass.products.feature.catalog.impl.di

import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogBrowseViewModel
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogChannelResolver
import ru.oneklass.products.feature.catalog.impl.presentation.product.ProductDetailsViewModel

/** Регистрирует MVI ViewModel каталога (B3) и карточки товара (B4). */
val catalogPresentationModule = module {
    single<CatalogChannelResolver> { CatalogChannelResolver { CatalogBrowseViewModel.DEFAULT_CHANNEL_SLUG } }
    viewModel {
        CatalogBrowseViewModel(
            session = get(),
            getCatalogProducts = get(),
            cartReader = get(),
            setCartQuantity = get(),
            analytics = get(),
            channelResolver = get()
        )
    }
    viewModel { (productId: String) ->
        ProductDetailsViewModel(
            productId = productId,
            session = get(),
            getProductDetails = get(),
            cartReader = get(),
            setCartQuantity = get(),
            analytics = get(),
            channelResolver = get()
        )
    }
}
