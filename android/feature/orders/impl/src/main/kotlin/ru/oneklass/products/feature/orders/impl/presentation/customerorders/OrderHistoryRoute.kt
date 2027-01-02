package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import ru.oneklass.products.core.model.AccessScope

@Composable
fun OrderHistoryRoute(
    origin: AccessScope,
    onOpenOrder: (String) -> Unit,
    onNavigateToCatalog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val viewModel: CustomerOrderHistoryViewModel = koinViewModel(
        key = "order_history_${origin.userId.value}_${origin.generation.value}",
        parameters = { parametersOf(origin) }
    )
    OrderHistoryRouteContent(
        viewModel = viewModel,
        onOpenOrder = onOpenOrder,
        onNavigateToCatalog = onNavigateToCatalog,
        modifier = modifier
    )
}

@Composable
internal fun OrderHistoryRouteContent(
    viewModel: CustomerOrderHistoryViewModel,
    onOpenOrder: (String) -> Unit,
    onNavigateToCatalog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnOpenOrder by rememberUpdatedState(onOpenOrder)
    val currentOnNavigateToCatalog by rememberUpdatedState(onNavigateToCatalog)

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (viewModel.resumeRefreshGate.onLifecycleEvent(event)) {
                viewModel.onIntent(OrderHistoryIntent.Refresh)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(lifecycleOwner, viewModel.effects) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.effects.collect { effect ->
                when (effect) {
                    is CustomerOrdersEffect.OpenOrder -> currentOnOpenOrder(effect.orderId)
                    CustomerOrdersEffect.NavigateToCatalog -> currentOnNavigateToCatalog()
                    CustomerOrdersEffect.NavigateBack -> Unit
                }
            }
        }
    }

    OrderHistoryScreen(
        state = state,
        onIntent = viewModel::onIntent,
        modifier = modifier
    )
}
