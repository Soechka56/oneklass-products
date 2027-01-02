package ru.oneklass.products.feature.picking.impl.di

import android.content.Context
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.picking.impl.presentation.assembly.DefaultPickingMessageProvider
import ru.oneklass.products.feature.picking.impl.presentation.assembly.PickingMessageProvider
import ru.oneklass.products.feature.picking.impl.presentation.assembly.PickingQueueViewModel
import ru.oneklass.products.feature.picking.impl.presentation.assembly.PickingTaskViewModel
import ru.oneklass.products.feature.picking.impl.presentation.assembly.createAndroidPickingMessageProvider

val pickingPresentationModule = module {
    single<PickingMessageProvider> {
        val context = getOrNull<Context>()
        if (context != null) {
            createAndroidPickingMessageProvider(context)
        } else {
            DefaultPickingMessageProvider
        }
    }
    viewModel { params ->
        PickingQueueViewModel(
            requestedStoreId = params.getOrNull<StoreId>(),
            session = get(),
            getPickingQueue = get(),
            repository = get(),
            analytics = get(),
            messageProvider = get()
        )
    }
    viewModel { (storeId: StoreId, orderId: String) ->
        PickingTaskViewModel(
            storeId = storeId,
            orderId = orderId,
            session = get(),
            getPickingTaskDetails = get(),
            repository = get(),
            analytics = get(),
            messageProvider = get(),
            fulfillPickingOrder = get(),
            approvePickingFulfillment = get(),
            cancelPickingFulfillment = get(),
            updatePickingTracking = get()
        )
    }
}
