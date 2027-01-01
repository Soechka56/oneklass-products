package ru.oneklass.products.feature.orders.impl.di

import android.content.Context
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.impl.presentation.customerorders.CustomerOrderDetailsViewModel
import ru.oneklass.products.feature.orders.impl.presentation.customerorders.CustomerOrderHistoryViewModel
import ru.oneklass.products.feature.orders.impl.presentation.customerorders.OrderPaymentLabelProvider
import ru.oneklass.products.feature.orders.impl.presentation.customerorders.createAndroidPaymentLabelProvider

/** Регистрирует MVI ViewModel истории и деталей заказов (D3) поверх [OrderRepository]. */
val ordersPresentationModule = module {
    single<OrderPaymentLabelProvider> {
        val context = getOrNull<Context>()
        if (context != null) {
            createAndroidPaymentLabelProvider(context)
        } else {
            OrderPaymentLabelProvider { state -> state.name }
        }
    }
    viewModel { (origin: AccessScope) ->
        CustomerOrderHistoryViewModel(
            origin = origin,
            session = get(),
            repository = get(),
            analytics = get()
        )
    }
    viewModel { (origin: AccessScope, orderId: String) ->
        CustomerOrderDetailsViewModel(
            origin = origin,
            orderId = orderId,
            session = get(),
            repository = get(),
            paymentLabelProvider = get(),
            analytics = get()
        )
    }
}
