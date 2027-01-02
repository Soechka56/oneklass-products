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
import ru.oneklass.products.feature.picking.impl.presentation.assembly.PickingQueueRoute
import ru.oneklass.products.feature.picking.impl.presentation.assembly.PickingTaskRoute

@Composable
internal fun PickingQueueTabRoute(
    storeId: StoreId,
    onOpenTask: (StoreId, String) -> Unit,
    onOpenStock: () -> Unit,
    onOpenProfile: () -> Unit
) {
    EmployeeNavigationShell(
        selectedTab = EmployeeTab.QUEUE,
        onSelectTab = { tab ->
            when (tab) {
                EmployeeTab.QUEUE -> Unit
                EmployeeTab.STOCK -> onOpenStock()
            }
        },
        onProfile = onOpenProfile
    ) {
        PickingQueueRoute(
            storeId = storeId,
            onOpenTask = onOpenTask,
            onSelectStore = onOpenProfile,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
internal fun PickingTaskAppRoute(storeId: StoreId, orderId: String, onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        PickingTaskRoute(
            storeId = storeId,
            orderId = orderId,
            onBack = onBack,
            modifier = Modifier.fillMaxSize()
        )
    }
}
