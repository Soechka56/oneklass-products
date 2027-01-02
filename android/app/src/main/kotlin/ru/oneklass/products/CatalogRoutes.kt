package ru.oneklass.products

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.Flow
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogBrowseEffect
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogBrowseViewModel
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogScreen
import ru.oneklass.products.feature.catalog.impl.presentation.product.ProductDetailsEffect
import ru.oneklass.products.feature.catalog.impl.presentation.product.ProductDetailsScreen
import ru.oneklass.products.feature.catalog.impl.presentation.product.ProductDetailsViewModel

@Composable
internal fun CatalogRoute(
    cartCount: Int,
    onProduct: (String) -> Unit,
    onCart: () -> Unit,
    onOrders: () -> Unit,
    onProfile: () -> Unit,
    onSignIn: () -> Unit
) {
    val model = koinViewModel<CatalogBrowseViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    CollectEffects(model.effects) { effect ->
        when (effect) {
            is CatalogBrowseEffect.OpenProduct -> onProduct(effect.productId)
            CatalogBrowseEffect.RequireCustomerSignIn -> onSignIn()
            CatalogBrowseEffect.OpenLocationPicker -> onProfile()
        }
    }

    CustomerNavigationShell(
        selectedTab = CustomerTab.CATALOG,
        cartCount = cartCount,
        onSelectTab = { tab ->
            when (tab) {
                CustomerTab.CATALOG -> Unit
                CustomerTab.CART -> onCart()
                CustomerTab.ORDERS -> onOrders()
            }
        },
        onProfile = onProfile
    ) {
        // Для единственного канала стенда точка выдачи и адрес выбираются при оформлении.
        CatalogScreen(
            state = state.copy(
                storeName = stringResource(R.string.catalog_pickup_location),
                deliveryAddress = stringResource(R.string.catalog_delivery_address),
                canSelectStore = false
            ),
            onIntent = model::onIntent,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
internal fun ProductRoute(productId: String, onBack: () -> Unit, onSignIn: () -> Unit) {
    val model = koinViewModel<ProductDetailsViewModel> { parametersOf(productId) }
    val state by model.state.collectAsStateWithLifecycle()
    CollectEffects(model.effects) { effect ->
        when (effect) {
            ProductDetailsEffect.NavigateBack -> onBack()
            ProductDetailsEffect.RequireCustomerSignIn -> onSignIn()
            ProductDetailsEffect.OpenLocationPicker -> onBack()
        }
    }
    ProductDetailsScreen(state = state, onIntent = model::onIntent)
}

@Composable
private fun <E> CollectEffects(effects: Flow<E>, handle: (E) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val currentHandle by rememberUpdatedState(handle)
    LaunchedEffect(owner, effects) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            effects.collect { currentHandle(it) }
        }
    }
}
