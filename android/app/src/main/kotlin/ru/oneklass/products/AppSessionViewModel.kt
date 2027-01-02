package ru.oneklass.products

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.session.SessionError
import ru.oneklass.products.core.network.session.SessionResult
import ru.oneklass.products.core.network.session.SessionStore
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository

internal class AppSessionViewModel(
    private val session: SessionStore,
    private val cart: CartRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {
    private val restoring = MutableStateFlow(true)
    private val signingOut = MutableStateFlow(false)
    private val mutableError = MutableStateFlow<SessionError?>(null)
    private var activeStoreKey: Pair<SessionGeneration?, UserRole?>? = null
    private var activeViewModelStore: ViewModelStore = ViewModelStore()

    val isRestoring: StateFlow<Boolean> = restoring.asStateFlow()
    val isSigningOut: StateFlow<Boolean> = signingOut.asStateFlow()
    val sessionError: StateFlow<SessionError?> = mutableError.asStateFlow()
    val access: StateFlow<AccessScope?> = session.access
    val cartSnapshot: StateFlow<CartSnapshot> = cart.cart

    init {
        viewModelScope.launch(ioDispatcher) {
            if (access.value == null) {
                when (val result = session.restoreSession()) {
                    is SessionResult.Success -> mutableError.value = null
                    is SessionResult.Failure -> mutableError.value = result.error
                }
            }
            restoring.value = false
            access.collectLatest { scope ->
                if (scope != null) {
                    mutableError.value = null
                }
                if (scope?.role == UserRole.CUSTOMER && scope.activeStoreId != null) {
                    cart.sync()
                }
            }
        }
    }

    fun logout() {
        if (!signingOut.compareAndSet(expect = false, update = true)) return
        mutableError.value = null
        viewModelScope.launch(ioDispatcher) {
            try {
                // Ошибка серверного отзыва не блокирует локальную очистку, уже выполненную в SessionStore.
                when (val result = session.logout()) {
                    is SessionResult.Success -> mutableError.value = null
                    is SessionResult.Failure -> mutableError.value = result.error
                }
            } finally {
                signingOut.value = false
            }
        }
    }

    /**
     * Изолирует ViewModel экранов по `(generation, role)`: сохраняет их при повороте экрана в рамках
     * одной сессии, но полностью очищает при входе, выходе или смене аккаунта.
     */
    fun viewModelStoreFor(generation: SessionGeneration?, role: UserRole?): ViewModelStore {
        val targetKey = generation to role
        if (activeStoreKey != targetKey) {
            activeViewModelStore.clear()
            activeViewModelStore = ViewModelStore()
            activeStoreKey = targetKey
        }
        return activeViewModelStore
    }

    override fun onCleared() {
        activeViewModelStore.clear()
        super.onCleared()
    }
}

@StringRes
internal fun mapSessionErrorMessageRes(error: SessionError): Int = when (error) {
    SessionError.InactiveAccount -> R.string.sign_in_inactive
    is SessionError.Unauthorized,
    SessionError.NoRefreshToken -> R.string.account_session_expired
    is SessionError.Network -> R.string.sign_in_network
    is SessionError.Forbidden,
    is SessionError.StoreNotAllowed -> R.string.sign_in_unavailable
    is SessionError.InvalidCredentials,
    SessionError.NoActiveSession,
    SessionError.SessionChanged -> R.string.account_session_error
}
