package ru.oneklass.products

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.session.SessionStore
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository

internal class AppSessionViewModel(private val session: SessionStore, private val cart: CartRepository) : ViewModel() {
    private val restoring = MutableStateFlow(true)
    val isRestoring = restoring.asStateFlow()
    val access = session.access

    init {
        viewModelScope.launch(Dispatchers.IO) {
            if (access.value == null) session.restoreSession()
            restoring.value = false
            access.collectLatest { scope ->
                if (scope?.role == UserRole.CUSTOMER && scope.activeStoreId != null) {
                    cart.sync()
                }
            }
        }
    }

    fun logout() {
        viewModelScope.launch(Dispatchers.IO) { session.logout() }
    }
}
