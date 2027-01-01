package ru.oneklass.products.feature.orders.impl.presentation

import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderHistoryUseCase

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
