package ru.oneklass.products

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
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
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.navigation.CartNavKey
import ru.oneklass.products.feature.cart.impl.navigation.CartFeatureEntryImpl
import ru.oneklass.products.feature.catalog.api.navigation.CatalogNavKey
import ru.oneklass.products.feature.catalog.impl.navigation.CatalogFeatureEntryImpl

internal enum class CustomerTab {
    CATALOG,
    CART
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
        // При смене пользователя старые экраны и их ViewModel не должны оставаться в истории.
        key(access?.generation, access?.role) {
            StoreNavigation(
                access = access,
                cartCount = cartCount,
                mode = mode,
                isSigningOut = signingOut,
                errorMessage = sessionError?.let { stringResource(mapSessionErrorMessageRes(it)) },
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
    onSelect: (ThemeMode) -> Unit,
    onLogout: () -> Unit
) {
    val role = access?.role
    val customerArea = role != UserRole.EMPLOYEE
    val stack = rememberNavBackStack(if (customerArea) CatalogNavKey.Root else Profile)
    val back: () -> Unit = { popBack(stack) }
    val openSignIn: () -> Unit = { openSignInRoute(stack, role) }
    // Navigation 3 кэширует NavEntry по ключу, поэтому динамические значения читаем через State внутри entry.
    val accessState = rememberUpdatedState(access)
    val cartCountState = rememberUpdatedState(cartCount)
    val modeState = rememberUpdatedState(mode)
    val signingOutState = rememberUpdatedState(isSigningOut)
    val errorState = rememberUpdatedState(errorMessage)

    NavDisplay(
        backStack = stack,
        onBack = back,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator()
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
            }
            entry<Profile> {
                ProfileEntry(
                    role = role,
                    mode = modeState.value,
                    isSigningOut = signingOutState.value,
                    showBack = customerArea,
                    errorMessage = errorState.value,
                    onSelect = onSelect,
                    onBack = back,
                    onOpenSignIn = openSignIn,
                    onLogout = onLogout
                )
            }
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
    CatalogFeatureEntryImpl(
        catalog = {
            CatalogRoute(
                cartCount = cartCountState.value,
                onProduct = { id -> openProductRoute(stack, id) },
                onCart = { openCartRoute(stack, accessState.value, onSignIn) },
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
                onOpenProfile = openProfile,
                onOpenCheckout = { fulfillment -> openCheckoutRoute(stack, accessState.value, fulfillment, onSignIn) }
            )
        },
        checkout = { key ->
            CheckoutRoute(
                initialFulfillment = key.fulfillment,
                onBack = onBack,
                onOpenProfile = openProfile
            )
        }
    ).register(this)
}

internal fun popBack(stack: NavBackStack<NavKey>) {
    if (stack.size > 1) stack.removeAt(stack.lastIndex)
}

internal fun openSignInRoute(stack: NavBackStack<NavKey>, role: UserRole?) {
    if (role == null && stack.last() != SignIn) stack.add(SignIn)
}

internal fun openProfileRoute(stack: NavBackStack<NavKey>) {
    if (stack.last() != Profile) stack.add(Profile)
}

internal fun openProductRoute(stack: NavBackStack<NavKey>, productId: String) {
    if (stack.last() == CatalogNavKey.Root) stack.add(CatalogNavKey.Product(productId))
}

internal fun returnToCatalogRoot(stack: NavBackStack<NavKey>) {
    while (stack.size > 1 && stack.last() != CatalogNavKey.Root) {
        stack.removeAt(stack.lastIndex)
    }
}

internal fun openCartRoute(stack: NavBackStack<NavKey>, access: AccessScope?, onSignIn: () -> Unit) {
    if (!CartNavKey.Root.canOpen(access)) {
        onSignIn()
        return
    }
    val existingIndex = stack.indexOf(CartNavKey.Root)
    if (existingIndex >= 0) {
        while (stack.lastIndex > existingIndex) stack.removeAt(stack.lastIndex)
    } else {
        stack.add(CartNavKey.Root)
    }
}

internal fun openCheckoutRoute(
    stack: NavBackStack<NavKey>,
    access: AccessScope?,
    fulfillment: FulfillmentType,
    onSignIn: () -> Unit
) {
    val key = CartNavKey.Checkout(fulfillment)
    if (!key.canOpen(access)) {
        onSignIn()
        return
    }
    if (stack.last() !is CartNavKey.Checkout) {
        stack.add(key)
    }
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
