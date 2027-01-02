package ru.oneklass.products.feature.orders.impl.di

import android.content.Context
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.impl.presentation.customerorders.CustomerOrderDetailsViewModel
import ru.oneklass.products.feature.orders.impl.presentation.customerorders.CustomerOrderHistoryViewModel
import ru.oneklass.products.feature.orders.impl.presentation.customerorders.DefaultOrderAssemblyLabelProvider
import ru.oneklass.products.feature.orders.impl.presentation.customerorders.OrderAssemblyLabelProvider
import ru.oneklass.products.feature.orders.impl.presentation.customerorders.OrderPaymentLabelProvider
import ru.oneklass.products.feature.orders.impl.presentation.customerorders.createAndroidAssemblyLabelProvider
import ru.oneklass.products.feature.orders.impl.presentation.customerorders.createAndroidPaymentLabelProvider

/** Регистрирует MVI ViewModel истории и деталей заказов поверх use case заказов. */
val ordersPresentationModule = module {
    single<OrderPaymentLabelProvider> {
        val context = getOrNull<Context>()
        if (context != null) {
            createAndroidPaymentLabelProvider(context)
        } else {
            OrderPaymentLabelProvider { state -> state.name }
        }
    }
    single<OrderAssemblyLabelProvider> {
        val context = getOrNull<Context>()
        if (context != null) {
            createAndroidAssemblyLabelProvider(context)
        } else {
            DefaultOrderAssemblyLabelProvider
        }
    }
    viewModel { (origin: AccessScope) ->
        CustomerOrderHistoryViewModel(
            origin = origin,
            session = get(),
            getOrderHistoryPage = get(),
            analytics = get()
        )
    }
    viewModel { params ->
        val origin = params.get<AccessScope>()
        val orderId = params.get<String>()
        val showBackButton = params.getOrNull<Boolean>() ?: true
        CustomerOrderDetailsViewModel(
            origin = origin,
            orderId = orderId,
            session = get(),
            getCustomerOrderDetails = get(),
            paymentLabelProvider = get(),
            analytics = get(),
            showBackButton = showBackButton,
            assemblyLabelProvider = get(),
            respondToOrderShortage = get()
        )
    }
}
