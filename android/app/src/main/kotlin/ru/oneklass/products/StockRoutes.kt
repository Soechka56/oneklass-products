package ru.oneklass.products

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.stock.impl.presentation.inventory.StockDetailsRoute
import ru.oneklass.products.feature.stock.impl.presentation.inventory.StockRoute

@Composable
internal fun StockTabRoute(
    storeId: StoreId,
    onOpenPosition: (StoreId, String) -> Unit,
    onOpenQueue: () -> Unit,
    onOpenProfile: () -> Unit
) {
    EmployeeNavigationShell(
        selectedTab = EmployeeTab.STOCK,
        onSelectTab = { tab ->
            when (tab) {
                EmployeeTab.QUEUE -> onOpenQueue()
                EmployeeTab.STOCK -> Unit
            }
        },
        onProfile = onOpenProfile
    ) {
        StockRoute(
            storeId = storeId,
            onOpenPosition = onOpenPosition,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
internal fun StockPositionAppRoute(storeId: StoreId, variantId: String, onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        StockDetailsRoute(
            storeId = storeId,
            variantId = variantId,
            onBack = onBack,
            modifier = Modifier.fillMaxSize()
        )
    }
}
