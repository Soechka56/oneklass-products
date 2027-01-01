package ru.oneklass.products.account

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
                SignInIntent.Back -> onBack()
                is SignInIntent.EmailChanged -> form = form.copy(email = intent.value, generalError = null)
                is SignInIntent.PasswordChanged -> form = form.copy(password = intent.value, generalError = null)
                SignInIntent.Submit -> if (!form.isLoading) {
                    form = form.copy(isLoading = true, generalError = null)
                    val submitted = form
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            session.login(
                                email = submitted.email.trim(),
                                password = submitted.password,
                                preferredStoreId = StoreId(CatalogBrowseViewModel.DEFAULT_CHANNEL_SLUG)
                            )
                        }
                        val error = (result as? SessionResult.Failure)?.error
                        form = form.copy(
                            password = "",
                            isLoading = false,
                            generalError = error?.let { context.getString(it.messageResource()) }
                        )
                    }
                }
            }
        }
    )
}

private fun SessionError.messageResource(): Int = when (this) {
    is SessionError.InvalidCredentials, is SessionError.Unauthorized -> R.string.sign_in_invalid
    is SessionError.Network -> R.string.sign_in_network
    else -> R.string.sign_in_unavailable
}
