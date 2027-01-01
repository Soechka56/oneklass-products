package ru.oneklass.products.feature.orders.impl.presentation

import ru.oneklass.products.core.common.AnalyticsScreen
import ru.oneklass.products.core.common.AnalyticsTracker
import ru.oneklass.products.core.common.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.OrderSummary
import ru.oneklass.products.feature.orders.impl.domain.GetOrderHistoryUseCase

internal class OrderHistoryViewModel(
    origin: AccessScope,
    session: SessionReader,
    analytics: AnalyticsTracker,
    history: GetOrderHistoryUseCase
) : OrderLoadViewModel<List<OrderSummary>>(
    AnalyticsScreen("order_history"),
    analytics,
    session,
    origin,
    keepHistory = true,
    load = history::invoke
)
