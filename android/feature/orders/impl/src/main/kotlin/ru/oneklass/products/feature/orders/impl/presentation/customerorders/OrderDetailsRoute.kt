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
fun OrderDetailsRoute(
    origin: AccessScope,
    orderId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = true
) {
    val viewModel: CustomerOrderDetailsViewModel = koinViewModel(
        key = "order_details_${origin.userId.value}_${origin.generation.value}_$orderId",
        parameters = { parametersOf(origin, orderId, showBackButton) }
    )
    OrderDetailsRouteContent(
        viewModel = viewModel,
        onBack = onBack,
        modifier = modifier
    )
}

@Composable
internal fun OrderDetailsRouteContent(
    viewModel: CustomerOrderDetailsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnBack by rememberUpdatedState(onBack)

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (viewModel.resumeRefreshGate.onLifecycleEvent(event)) {
                viewModel.onIntent(OrderDetailsIntent.Refresh)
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
                    CustomerOrdersEffect.NavigateBack -> currentOnBack()
                    is CustomerOrdersEffect.OpenOrder,
                    CustomerOrdersEffect.NavigateToCatalog -> Unit
                }
            }
        }
    }

    OrderDetailsScreen(
        state = state,
        onIntent = viewModel::onIntent,
        modifier = modifier
    )
}
