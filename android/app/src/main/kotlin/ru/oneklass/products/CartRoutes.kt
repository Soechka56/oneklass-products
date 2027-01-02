package ru.oneklass.products

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import ru.oneklass.products.account.BrandHeader
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository
import ru.oneklass.products.feature.cart.impl.presentation.basket.CartRoute
import ru.oneklass.products.feature.cart.impl.presentation.checkout.CheckoutEffect
import ru.oneklass.products.feature.cart.impl.presentation.checkout.CheckoutIntent
import ru.oneklass.products.feature.cart.impl.presentation.checkout.CheckoutScreen
import ru.oneklass.products.feature.cart.impl.presentation.checkout.CheckoutViewModel

@Composable
internal fun CartTabRoute(
    cartCount: Int,
    onOpenCatalog: () -> Unit,
    onOpenOrders: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenCheckout: (FulfillmentType) -> Unit
) {
    CustomerNavigationShell(
        selectedTab = CustomerTab.CART,
        cartCount = cartCount,
        onSelectTab = { tab ->
            when (tab) {
                CustomerTab.CATALOG -> onOpenCatalog()
                CustomerTab.CART -> Unit
                CustomerTab.ORDERS -> onOpenOrders()
            }
        },
        onProfile = onOpenProfile
    ) {
        CartRoute(
            onNavigateToCatalog = onOpenCatalog,
            onOpenStorePicker = onOpenProfile,
            onProceedToCheckout = onOpenCheckout,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
internal fun CheckoutRoute(
    initialFulfillment: FulfillmentType,
    onBack: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenConfirmedOrder: (String) -> Unit
) {
    val model = koinViewModel<CheckoutViewModel>()
    val cartRepository = koinInject<CartRepository>()
    val scope = rememberCoroutineScope()
    val state by model.state.collectAsStateWithLifecycle()
    val returnToCart: () -> Unit = {
        scope.launch(Dispatchers.IO) { cartRepository.sync() }
        onBack()
    }

    LaunchedEffect(initialFulfillment) {
        model.onIntent(CheckoutIntent.SelectFulfillment(initialFulfillment))
    }

    CollectCheckoutEffects(model.effects) { effect ->
        when (effect) {
            CheckoutEffect.ReturnToCart -> returnToCart()
            is CheckoutEffect.OpenConfirmedOrder -> {
                scope.launch(Dispatchers.IO) { cartRepository.sync() }
                onOpenConfirmedOrder(effect.orderId)
            }
        }
    }

    // CheckoutDockBar сам учитывает navigationBars.union(ime), поэтому дополнительный нижний отступ здесь не нужен.
    Column(modifier = Modifier.fillMaxSize()) {
        BrandHeader(
            onBackClick = returnToCart,
            onProfileClick = onOpenProfile
        )
        CheckoutScreen(
            state = state,
            onIntent = model::onIntent,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun <E> CollectCheckoutEffects(effects: Flow<E>, handle: (E) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val currentHandle by rememberUpdatedState(handle)
    LaunchedEffect(owner, effects) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            effects.collect { currentHandle(it) }
        }
    }
}
