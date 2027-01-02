package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import ru.oneklass.products.core.model.StoreId

@Composable
fun PickingQueueRoute(
    storeId: StoreId,
    onOpenTask: (StoreId, String) -> Unit,
    onSelectStore: () -> Unit = {},
    onActionBlocked: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val viewModel: PickingQueueViewModel = koinViewModel(
        key = "picking_queue:${storeId.value}",
        parameters = { parametersOf(storeId) }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnOpenTask by rememberUpdatedState(onOpenTask)
    val currentOnSelectStore by rememberUpdatedState(onSelectStore)
    val currentOnActionBlocked by rememberUpdatedState(onActionBlocked)
    var hasResumedOnce by remember(viewModel) { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (hasResumedOnce) {
                    viewModel.onIntent(PickingQueueIntent.Refresh)
                } else {
                    hasResumedOnce = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(lifecycleOwner, viewModel.effects) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.effects.collect { effect ->
                when (effect) {
                    is PickingQueueEffect.OpenTask -> currentOnOpenTask(effect.storeId, effect.orderId)
                    PickingQueueEffect.OpenStorePicker -> currentOnSelectStore()
                    is PickingQueueEffect.ActionBlocked -> currentOnActionBlocked(effect.message)
                }
            }
        }
    }

    PickingQueueScreen(
        state = state,
        onIntent = viewModel::onIntent,
        modifier = modifier
    )
}
