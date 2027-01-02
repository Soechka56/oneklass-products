package ru.oneklass.products.account

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import ru.oneklass.products.R
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.network.session.SessionError
import ru.oneklass.products.core.network.session.SessionResult
import ru.oneklass.products.core.network.session.SessionStore
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogBrowseViewModel

private const val SALEOR_CODE_INACTIVE = "INACTIVE"
private const val SALEOR_CODE_ACCOUNT_NOT_CONFIRMED = "ACCOUNT_NOT_CONFIRMED"

internal data class PreparedSignInSubmission(val email: String, val password: String, val loadingState: SignInUiState) {
    override fun toString(): String = "PreparedSignInSubmission(" +
        "emailLength=${email.length}, " +
        "passwordLength=${password.length}, " +
        "loadingState=$loadingState" +
        ")"
}

@Composable
internal fun SignInRoute(onBack: () -> Unit) {
    val session = koinInject<SessionStore>()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Пароль существует только в форме. Он не должен попадать в saved state навигации.
    var form by remember { mutableStateOf(SignInUiState(showBack = true)) }
    SignInScreen(
        state = form.copy(canSubmit = form.email.isNotBlank() && form.password.isNotEmpty()),
        onIntent = { intent ->
            when (intent) {
                SignInIntent.Back -> {
                    form = form.copy(password = "")
                    onBack()
                }
                is SignInIntent.EmailChanged -> form = form.copy(email = intent.value, generalError = null)
                is SignInIntent.PasswordChanged -> form = form.copy(password = intent.value, generalError = null)
                SignInIntent.Submit -> {
                    val prepared = prepareSignInSubmission(form)
                    if (prepared != null) {
                        form = prepared.loadingState
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                session.login(
                                    email = prepared.email,
                                    password = prepared.password,
                                    preferredStoreId = StoreId(CatalogBrowseViewModel.DEFAULT_CHANNEL_SLUG)
                                )
                            }
                            val error = (result as? SessionResult.Failure)?.error
                            form = form.copy(
                                password = "",
                                isLoading = false,
                                generalError = error?.let { context.getString(mapSignInErrorMessageRes(it)) }
                            )
                        }
                    }
                }
            }
        }
    )
}

internal fun prepareSignInSubmission(state: SignInUiState): PreparedSignInSubmission? {
    val normalizedState = state.copy(canSubmit = state.email.isNotBlank() && state.password.isNotEmpty())
    if (!canSubmitSignIn(normalizedState)) return null
    val trimmedEmail = normalizedState.email.trim()
    val rawPassword = normalizedState.password
    return PreparedSignInSubmission(
        email = trimmedEmail,
        password = rawPassword,
        loadingState = normalizedState.copy(
            password = "",
            isLoading = true,
            generalError = null
        )
    )
}

@StringRes
internal fun mapSignInErrorMessageRes(error: SessionError): Int = when (error) {
    SessionError.InactiveAccount -> R.string.sign_in_inactive
    is SessionError.InvalidCredentials -> {
        val isInactiveMutation = error.mutationErrors.any { mutationError ->
            mutationError.code.equals(SALEOR_CODE_INACTIVE, ignoreCase = true) ||
                mutationError.code.equals(SALEOR_CODE_ACCOUNT_NOT_CONFIRMED, ignoreCase = true)
        }
        if (isInactiveMutation) R.string.sign_in_inactive else R.string.sign_in_invalid
    }
    is SessionError.Unauthorized -> R.string.sign_in_invalid
    is SessionError.Forbidden,
    is SessionError.StoreNotAllowed -> R.string.sign_in_unavailable
    SessionError.NoActiveSession,
    SessionError.NoRefreshToken,
    SessionError.SessionChanged -> R.string.sign_in_session_changed
    is SessionError.Network -> R.string.sign_in_network
}
