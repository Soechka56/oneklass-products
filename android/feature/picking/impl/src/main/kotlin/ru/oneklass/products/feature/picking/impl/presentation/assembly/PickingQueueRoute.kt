package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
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
