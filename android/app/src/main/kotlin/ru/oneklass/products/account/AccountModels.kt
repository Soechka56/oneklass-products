package ru.oneklass.products.account

import androidx.compose.runtime.Immutable
import ru.oneklass.products.ThemeMode
import ru.oneklass.products.core.common.mvi.UiIntent
import ru.oneklass.products.core.common.mvi.UiState
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole

@Immutable
internal data class AccountProfile(val displayName: String, val role: UserRole, val email: String? = null)

@Immutable
internal data class AccountStoreSummary(
    val id: StoreId,
    val name: String,
    val address: String? = null,
    val hours: String? = null
)

@Immutable
internal data class AccountCapabilities(
    val canOpenSignIn: Boolean = false,
    val canChangeStore: Boolean = false,
    val canSignOut: Boolean = false
)

@Immutable
internal data class AccountUiState(
    val themeMode: ThemeMode,
    val session: AccountProfile? = null,
    val currentStore: AccountStoreSummary? = null,
    val capabilities: AccountCapabilities = AccountCapabilities(),
    val isSigningOut: Boolean = false,
    val showBack: Boolean = false,
    val errorMessage: String? = null
) : UiState

internal sealed interface AccountIntent : UiIntent {
    data class ThemeSelected(val mode: ThemeMode) : AccountIntent
    data object OpenSignIn : AccountIntent
    data object OpenStoreChoice : AccountIntent
    data object SignOut : AccountIntent
    data object Back : AccountIntent
}

@Immutable
internal data class SignInUiState(
    val email: String = "",
    val password: String = "",
    val isLoading: Boolean = false,
    val emailError: String? = null,
    val passwordError: String? = null,
    val generalError: String? = null,
    val canSubmit: Boolean = true,
    val showBack: Boolean = false
) : UiState {
    // Исключаем почту и пароль из текстового представления, чтобы не допустить утечки в логи.
    override fun toString(): String = "SignInUiState(" +
        "emailLength=${email.length}, " +
        "hasPassword=${password.isNotEmpty()}, " +
        "isLoading=$isLoading, " +
        "hasEmailError=${emailError != null}, " +
        "hasPasswordError=${passwordError != null}, " +
        "hasGeneralError=${generalError != null}, " +
        "canSubmit=$canSubmit, " +
        "showBack=$showBack" +
        ")"
}

internal sealed interface SignInIntent : UiIntent {
    data class EmailChanged(val value: String) : SignInIntent
    data class PasswordChanged(val value: String) : SignInIntent {
        override fun toString(): String = "PasswordChanged(length=${value.length})"
    }
    data object Submit : SignInIntent
    data object Back : SignInIntent
}

@Immutable
internal data class StoreOption(
    val id: StoreId,
    val name: String,
    val address: String? = null,
    val hours: String? = null
)

@Immutable
internal data class StoreChoiceUiState(
    val stores: List<StoreOption> = emptyList(),
    val selectedStoreId: StoreId? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
) : UiState

internal sealed interface StoreChoiceIntent : UiIntent {
    data class StoreSelected(val storeId: StoreId) : StoreChoiceIntent
    data object Dismiss : StoreChoiceIntent
    data object Retry : StoreChoiceIntent
}
