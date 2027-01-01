package ru.oneklass.products.feature.orders.impl.presentation

import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderUseCase

internal class OrderDetailsViewModel(
    private val origin: AccessScope,
    private val orderId: String,
    private val session: SessionReader,
    analytics: AnalyticsTracker,
    order: GetOrderUseCase
) : OrderLoadViewModel<OrderSummary>(
    AnalyticsScreen("order_details"),
    analytics,
    session,
    origin,
    keepHistory = false,
    load = { scope -> order(scope, orderId) }
) {
    val canRequestPickupCode: Boolean
        get() {
            val current = state.value
            val summary = current.data ?: return false
            return !current.loading &&
                current.error == null &&
                session.isCurrent(origin) &&
                summary.orderId == orderId &&
                summary.canRequestPickupCode(origin)
        }
}
