package ru.oneklass.products

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.impl.presentation.customerorders.OrderDetailsRoute
import ru.oneklass.products.feature.orders.impl.presentation.customerorders.OrderHistoryRoute

@Composable
internal fun OrderHistoryTabRoute(
    origin: AccessScope,
    cartCount: Int,
    onOpenCatalog: () -> Unit,
    onOpenCart: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenOrder: (String) -> Unit
) {
    CustomerNavigationShell(
        selectedTab = CustomerTab.ORDERS,
        cartCount = cartCount,
        onSelectTab = { tab ->
            when (tab) {
                CustomerTab.CATALOG -> onOpenCatalog()
                CustomerTab.CART -> onOpenCart()
                CustomerTab.ORDERS -> Unit
            }
        },
        onProfile = onOpenProfile
    ) {
        OrderHistoryRoute(
            origin = origin,
            onOpenOrder = onOpenOrder,
            onNavigateToCatalog = onOpenCatalog,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
internal fun OrderDetailsAppRoute(origin: AccessScope, orderId: String, onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        OrderDetailsRoute(
            origin = origin,
            orderId = orderId,
            onBack = onBack,
            showBackButton = true,
            modifier = Modifier.fillMaxSize()
        )
    }
}
