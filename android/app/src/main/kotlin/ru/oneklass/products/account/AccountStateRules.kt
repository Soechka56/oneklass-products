package ru.oneklass.products.account

import ru.oneklass.products.core.designsystem.layout.WindowLayout
import ru.oneklass.products.core.model.StoreId

internal data class AccountPresentation(
    val showProfilePanel: Boolean,
    val showStorePanel: Boolean,
    val showStoreAction: Boolean,
    val showSignInAction: Boolean,
    val showSignOutAction: Boolean,
    val useTwoColumnLayout: Boolean
)

internal enum class StoreSheetBodyState {
    Loading,
    Error,
    Empty,
    List
}

internal fun resolveAccountPresentation(state: AccountUiState, layout: WindowLayout): AccountPresentation {
    val isAuthenticated = state.session != null
    val showStore = state.currentStore != null || (isAuthenticated && state.capabilities.canChangeStore)
    val showStoreAction = showStore && state.capabilities.canChangeStore
    val showSignIn = !isAuthenticated && state.capabilities.canOpenSignIn
    val showSignOut = isAuthenticated && state.capabilities.canSignOut
    val hasPrimaryColumn = isAuthenticated || showStore || showSignIn || showSignOut
    return AccountPresentation(
        showProfilePanel = isAuthenticated,
        showStorePanel = showStore,
        showStoreAction = showStoreAction,
        showSignInAction = showSignIn,
        showSignOutAction = showSignOut,
        useTwoColumnLayout = layout == WindowLayout.Wide && hasPrimaryColumn
    )
}

internal fun canSubmitSignIn(state: SignInUiState): Boolean = state.canSubmit && !state.isLoading

internal fun resolveStoreSheetBodyState(state: StoreChoiceUiState): StoreSheetBodyState = when {
    state.isLoading -> StoreSheetBodyState.Loading
    !state.errorMessage.isNullOrBlank() -> StoreSheetBodyState.Error
    state.stores.isEmpty() -> StoreSheetBodyState.Empty
    else -> StoreSheetBodyState.List
}

internal fun canConfirmStoreChoice(state: StoreChoiceUiState, pendingStoreId: StoreId?): Boolean =
    resolveStoreSheetBodyState(state) == StoreSheetBodyState.List &&
        pendingStoreId != null &&
        state.stores.any { it.id == pendingStoreId }

internal fun resolveStoreConfirmIntent(state: StoreChoiceUiState, pendingStoreId: StoreId?): StoreChoiceIntent? {
    if (!canConfirmStoreChoice(state, pendingStoreId) || pendingStoreId == null) return null
    return if (pendingStoreId == state.selectedStoreId) {
        StoreChoiceIntent.Dismiss
    } else {
        StoreChoiceIntent.StoreSelected(pendingStoreId)
    }
}

internal fun nonBlankOrNull(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }
