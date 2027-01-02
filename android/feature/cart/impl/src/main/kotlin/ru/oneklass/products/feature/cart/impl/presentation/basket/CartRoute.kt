package ru.oneklass.products.feature.cart.impl.presentation.basket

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
import ru.oneklass.products.core.model.FulfillmentType

@Composable
fun CartRoute(
    onNavigateToCatalog: () -> Unit,
    onOpenStorePicker: () -> Unit,
    onProceedToCheckout: (FulfillmentType) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CartViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnCatalog by rememberUpdatedState(onNavigateToCatalog)
    val currentOnStorePicker by rememberUpdatedState(onOpenStorePicker)
    val currentOnCheckout by rememberUpdatedState(onProceedToCheckout)

    LaunchedEffect(lifecycleOwner, viewModel.effects) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.effects.collect { effect ->
                when (effect) {
                    CartEffect.NavigateToCatalog -> currentOnCatalog()
                    CartEffect.OpenStorePicker -> currentOnStorePicker()
                    is CartEffect.OpenCheckout -> currentOnCheckout(effect.fulfillment)
                }
            }
        }
    }

    CartScreen(
        state = state,
        onIntent = viewModel::onIntent,
        modifier = modifier
    )
}
