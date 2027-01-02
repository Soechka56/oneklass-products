package ru.oneklass.products

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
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
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.catalog.api.navigation.CatalogNavKey
import ru.oneklass.products.feature.catalog.impl.navigation.CatalogFeatureEntryImpl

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
    if (restoring) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else {
        // При смене пользователя старые экраны и их ViewModel не должны оставаться в истории.
        key(access?.generation, access?.role) {
            StoreNavigation(
                role = access?.role,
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
    role: UserRole?,
    mode: ThemeMode,
    isSigningOut: Boolean,
    errorMessage: String?,
    onSelect: (ThemeMode) -> Unit,
    onLogout: () -> Unit
) {
    val customerArea = role != UserRole.EMPLOYEE
    val stack = rememberNavBackStack(if (customerArea) CatalogNavKey.Root else Profile)
    val back: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    val openSignIn: () -> Unit = { if (role == null && stack.last() != SignIn) stack.add(SignIn) }

    NavDisplay(
        backStack = stack,
        onBack = back,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator()
        ),
        entryProvider = entryProvider {
            if (customerArea) {
                CatalogFeatureEntryImpl(
                    catalog = {
                        CatalogRoute(
                            onProduct = { id ->
                                if (stack.last() == CatalogNavKey.Root) stack.add(CatalogNavKey.Product(id))
                            },
                            onProfile = { if (stack.last() == CatalogNavKey.Root) stack.add(Profile) },
                            onSignIn = openSignIn
                        )
                    },
                    product = { product ->
                        ProductRoute(product.productId, onBack = back, onSignIn = openSignIn)
                    }
                ).register(this)
            }
            entry<Profile> {
                ProfileEntry(
                    role = role,
                    mode = mode,
                    isSigningOut = isSigningOut,
                    showBack = customerArea,
                    errorMessage = errorMessage,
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
