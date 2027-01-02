package ru.oneklass.products

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import ru.oneklass.products.account.AccountCapabilities
import ru.oneklass.products.account.AccountIntent
import ru.oneklass.products.account.AccountProfile
import ru.oneklass.products.account.AccountScreen
import ru.oneklass.products.account.AccountUiState
import ru.oneklass.products.account.SignInRoute
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.impl.navigation.CartFeatureEntryImpl
import ru.oneklass.products.feature.catalog.impl.navigation.CatalogFeatureEntryImpl
import ru.oneklass.products.feature.orders.impl.navigation.OrdersFeatureEntryImpl
import ru.oneklass.products.feature.picking.impl.navigation.PickingFeatureEntryImpl
import ru.oneklass.products.feature.stock.impl.navigation.StockFeatureEntryImpl

internal enum class CustomerTab {
    CATALOG,
    CART,
    ORDERS
}

internal enum class EmployeeTab {
    QUEUE,
    STOCK
}

@Serializable
internal data object Profile : NavKey

@Serializable
internal data object SignIn : NavKey

@Composable
internal fun AppRoot(mode: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    val session = koinViewModel<AppSessionViewModel>()
    val restoring by session.isRestoring.collectAsStateWithLifecycle()
    val signingOut by session.isSigningOut.collectAsStateWithLifecycle()
    val sessionError by session.sessionError.collectAsStateWithLifecycle()
    val access by session.access.collectAsStateWithLifecycle()
    val cartSnapshot by session.cartSnapshot.collectAsStateWithLifecycle()
    if (restoring) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else {
        val cartCount = if (access?.role == UserRole.CUSTOMER) cartSnapshot.totalQuantity else 0
        val sessionViewModelStore = session.viewModelStoreFor(access?.generation, access?.role)
        // При смене пользователя старые экраны и их ViewModel не должны оставаться в истории.
        key(access?.generation, access?.role) {
            StoreNavigation(
                access = access,
                cartCount = cartCount,
                mode = mode,
                isSigningOut = signingOut,
                errorMessage = sessionError?.let { stringResource(mapSessionErrorMessageRes(it)) },
                sessionViewModelStore = sessionViewModelStore,
                onSelect = onSelect,
                onLogout = session::logout
            )
        }
    }
}

@Composable
private fun StoreNavigation(
    access: AccessScope?,
    cartCount: Int,
    mode: ThemeMode,
    isSigningOut: Boolean,
    errorMessage: String?,
    sessionViewModelStore: ViewModelStore,
    onSelect: (ThemeMode) -> Unit,
    onLogout: () -> Unit
) {
    val role = access?.role
    val customerArea = role != UserRole.EMPLOYEE
    val stack = rememberNavBackStack(resolveStartDestination(access))
    val sessionStoreOwner = remember(sessionViewModelStore) {
        object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = sessionViewModelStore
        }
    }
    val back: () -> Unit = { popBack(stack) }
    // Navigation 3 кэширует NavEntry по ключу, поэтому динамические значения читаем через State внутри entry.
    val accessState = rememberUpdatedState(access)
    val cartCountState = rememberUpdatedState(cartCount)
    val modeState = rememberUpdatedState(mode)
    val signingOutState = rememberUpdatedState(isSigningOut)
    val errorState = rememberUpdatedState(errorMessage)
    val canGoBackState = rememberUpdatedState(stack.size > 1)
    val openSignIn: () -> Unit = { openSignInRoute(stack, accessState.value?.role) }
    val renderProfile: @Composable () -> Unit = {
        ProfileEntry(
            role = accessState.value?.role,
            mode = modeState.value,
            isSigningOut = signingOutState.value,
            showBack = canGoBackState.value,
            errorMessage = errorState.value,
            onSelect = onSelect,
            onBack = back,
            onOpenSignIn = openSignIn,
            onLogout = onLogout
        )
    }

    NavDisplay(
        backStack = stack,
        onBack = back,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(viewModelStoreOwner = sessionStoreOwner)
        ),
        entryProvider = entryProvider {
            if (customerArea) {
                registerCustomerEntries(
                    stack = stack,
                    accessState = accessState,
                    cartCountState = cartCountState,
                    onBack = back,
                    onSignIn = openSignIn
                )
            } else {
                registerEmployeeEntries(
                    stack = stack,
                    accessState = accessState,
                    onBack = back,
                    deniedProfile = renderProfile
                )
            }
            entry<Profile> { renderProfile() }
            if (role == null) {
                entry<SignIn> { SignInRoute(onBack = back) }
            }
        }
    )
}

private fun EntryProviderScope<NavKey>.registerCustomerEntries(
    stack: NavBackStack<NavKey>,
    accessState: State<AccessScope?>,
    cartCountState: State<Int>,
    onBack: () -> Unit,
    onSignIn: () -> Unit
) {
    val openProfile: () -> Unit = { openProfileRoute(stack) }
    val openCart: () -> Unit = { openCartRoute(stack, accessState.value, onSignIn) }
    val openOrders: () -> Unit = { openOrdersHistoryRoute(stack, accessState.value, onSignIn) }
    CatalogFeatureEntryImpl(
        catalog = {
            CatalogRoute(
                cartCount = cartCountState.value,
                onProduct = { id -> openProductRoute(stack, id) },
                onCart = openCart,
                onOrders = openOrders,
                onProfile = openProfile,
                onSignIn = onSignIn
            )
        },
        product = { product ->
            ProductRoute(product.productId, onBack = onBack, onSignIn = onSignIn)
        }
    ).register(this)
    CartFeatureEntryImpl(
        access = { accessState.value },
        denied = { SignInRoute(onBack = onBack) },
        cart = {
            CartTabRoute(
                cartCount = cartCountState.value,
                onOpenCatalog = { returnToCatalogRoot(stack) },
                onOpenOrders = openOrders,
                onOpenProfile = openProfile,
                onOpenCheckout = { fulfillment -> openCheckoutRoute(stack, accessState.value, fulfillment, onSignIn) }
            )
        },
        checkout = { key ->
            CheckoutRoute(
                initialFulfillment = key.fulfillment,
                onBack = onBack,
                onOpenProfile = openProfile,
                onOpenConfirmedOrder = { orderId -> openConfirmedOrderRoute(stack, accessState.value, orderId) }
            )
        }
    ).register(this)
    OrdersFeatureEntryImpl(
        access = { accessState.value },
        denied = { SignInRoute(onBack = onBack) },
        history = {
            val scope = accessState.value
            if (scope != null) {
                OrderHistoryTabRoute(
                    origin = scope,
                    cartCount = cartCountState.value,
                    onOpenCatalog = { returnToCatalogRoot(stack) },
                    onOpenCart = openCart,
                    onOpenProfile = openProfile,
                    onOpenOrder = { orderId -> openOrderDetailsRoute(stack, accessState.value, orderId) }
                )
            } else {
                SignInRoute(onBack = onBack)
            }
        },
        details = { key ->
            val scope = accessState.value
            if (scope != null) {
                OrderDetailsAppRoute(
                    origin = scope,
                    orderId = key.orderId,
                    onBack = onBack
                )
            } else {
                SignInRoute(onBack = onBack)
            }
        }
    ).register(this)
}

private fun EntryProviderScope<NavKey>.registerEmployeeEntries(
    stack: NavBackStack<NavKey>,
    accessState: State<AccessScope?>,
    onBack: () -> Unit,
    deniedProfile: @Composable () -> Unit
) {
    val openProfile: () -> Unit = { openProfileRoute(stack) }
    PickingFeatureEntryImpl(
        access = { accessState.value },
        denied = deniedProfile,
        queue = { key ->
            PickingQueueTabRoute(
                storeId = StoreId(key.storeId),
                onOpenTask = { storeId, orderId ->
                    openPickingTaskRoute(stack, accessState.value, storeId, orderId)
                },
                onOpenStock = { openStockInventoryRoute(stack, accessState.value) },
                onOpenProfile = openProfile
            )
        },
        task = { key ->
            PickingTaskAppRoute(
                storeId = StoreId(key.storeId),
                orderId = key.taskId,
                onBack = onBack
            )
        }
    ).register(this)
    StockFeatureEntryImpl(
        access = { accessState.value },
        denied = deniedProfile,
        inventory = { key ->
            StockTabRoute(
                storeId = StoreId(key.storeId),
                onOpenPosition = { storeId, variantId ->
                    openStockPositionRoute(stack, accessState.value, storeId, variantId)
                },
                onOpenQueue = { openPickingQueueRoute(stack, accessState.value) },
                onOpenProfile = openProfile
            )
        },
        position = { key ->
            StockPositionAppRoute(
                storeId = StoreId(key.storeId),
                variantId = key.variantId,
                onBack = onBack
            )
        }
    ).register(this)
}

@Composable
private fun ProfileEntry(
    role: UserRole?,
    mode: ThemeMode,
    isSigningOut: Boolean,
    showBack: Boolean,
    errorMessage: String?,
    onSelect: (ThemeMode) -> Unit,
    onBack: () -> Unit,
    onOpenSignIn: () -> Unit,
    onLogout: () -> Unit
) {
    AccountScreen(
        state = AccountUiState(
            themeMode = mode,
            session = role?.let { AccountProfile(displayName = "", role = it) },
            capabilities = AccountCapabilities(canOpenSignIn = role == null, canSignOut = role != null),
            isSigningOut = isSigningOut,
            showBack = showBack,
            errorMessage = errorMessage
        ),
        onIntent = { intent ->
            when (intent) {
                is AccountIntent.ThemeSelected -> onSelect(intent.mode)
                AccountIntent.Back -> onBack()
                AccountIntent.OpenSignIn -> onOpenSignIn()
                AccountIntent.SignOut -> onLogout()
                AccountIntent.OpenStoreChoice -> Unit
            }
        }
    )
}

@Preview(widthDp = 320, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(widthDp = 320, fontScale = 1.5f, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(widthDp = 840, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ThemePreview() {
    OneKlassTheme {
        AccountScreen(state = AccountUiState(themeMode = ThemeMode.SYSTEM), onIntent = {})
    }
}
