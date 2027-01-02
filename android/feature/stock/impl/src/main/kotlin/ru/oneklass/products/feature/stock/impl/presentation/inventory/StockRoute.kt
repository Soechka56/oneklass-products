package ru.oneklass.products.feature.stock.impl.presentation.inventory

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
fun StockRoute(
    storeId: StoreId,
    onOpenPosition: (StoreId, String) -> Unit,
    onStoreSelected: (StoreId) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val viewModel: StockInventoryViewModel = koinViewModel(
        key = "stock_inventory:${storeId.value}",
        parameters = { parametersOf(storeId) }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnOpenPosition by rememberUpdatedState(onOpenPosition)
    val currentOnStoreSelected by rememberUpdatedState(onStoreSelected)
    var hasResumedOnce by remember(viewModel) { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (hasResumedOnce) {
                    viewModel.onIntent(StockIntent.Refresh)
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
                    is StockEffect.OpenPosition -> currentOnOpenPosition(effect.storeId, effect.variantId)
                    is StockEffect.StoreSelected -> currentOnStoreSelected(effect.storeId)
                    StockEffect.NavigateBack -> Unit
                }
            }
        }
    }

    StockScreen(
        state = state,
        onIntent = viewModel::onIntent,
        modifier = modifier
    )
}

@Composable
fun StockDetailsRoute(storeId: StoreId, variantId: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val viewModel: StockInventoryViewModel = koinViewModel(
        key = "stock_details:${storeId.value}:$variantId",
        parameters = { parametersOf(storeId, variantId) }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnBack by rememberUpdatedState(onBack)
    var hasResumedOnce by remember(viewModel) { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (hasResumedOnce) {
                    viewModel.onIntent(StockIntent.Refresh)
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
                if (effect == StockEffect.NavigateBack) {
                    currentOnBack()
                }
            }
        }
    }

    val detailsState = state.selectedDetails ?: StockDetailsUiState(
        storeId = storeId,
        contentStoreId = null,
        scopeId = state.scopeId,
        contentScopeId = null,
        storeStatus = state.storeStatus,
        loadState = state.loadState,
        position = null,
        batchTracking = BatchTrackingState.Unknown,
        showBackButton = true
    )
    StockDetailsScreen(
        state = detailsState,
        onIntent = viewModel::onIntent,
        modifier = modifier
    )
}
