package ru.oneklass.products.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.ThemeMode
import ru.oneklass.products.core.designsystem.layout.WindowLayout
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole

class AccountStateRulesTest {
    private val storeA = StoreId("store-a")
    private val storeB = StoreId("store-b")
    private val sampleStores = listOf(
        StoreOption(id = storeA, name = "Магазин А"),
        StoreOption(id = storeB, name = "Магазин Б")
    )

    @Test
    fun `when account presentation is resolved then matrix covers guest authenticated and layout boundaries`() {
        for (case in guestPresentationCases() + authenticatedPresentationCases()) {
            assertEquals(case.name, case.expected, resolveAccountPresentation(case.state, case.layout))
        }
    }

    private fun guestPresentationCases(): List<PresentationCase> = listOf(
        PresentationCase(
            name = "unauthenticated without capabilities hides profile store sign-in and sign-out",
            state = AccountUiState(themeMode = ThemeMode.SYSTEM),
            layout = WindowLayout.Compact,
            expected = AccountPresentation(
                showProfilePanel = false,
                showStorePanel = false,
                showStoreAction = false,
                showSignInAction = false,
                showSignOutAction = false,
                useTwoColumnLayout = false
            )
        ),
        PresentationCase(
            name = "wide unauthenticated without capabilities keeps single column",
            state = AccountUiState(themeMode = ThemeMode.DARK),
            layout = WindowLayout.Wide,
            expected = AccountPresentation(
                showProfilePanel = false,
                showStorePanel = false,
                showStoreAction = false,
                showSignInAction = false,
                showSignOutAction = false,
                useTwoColumnLayout = false
            )
        ),
        PresentationCase(
            name = "guest with sign-in capability shows sign-in only",
            state = AccountUiState(
                themeMode = ThemeMode.LIGHT,
                capabilities = AccountCapabilities(canOpenSignIn = true, canSignOut = true)
            ),
            layout = WindowLayout.Wide,
            expected = AccountPresentation(
                showProfilePanel = false,
                showStorePanel = false,
                showStoreAction = false,
                showSignInAction = true,
                showSignOutAction = false,
                useTwoColumnLayout = true
            )
        )
    )

    private fun authenticatedPresentationCases(): List<PresentationCase> {
        val profile = AccountProfile(displayName = "Анна", role = UserRole.CUSTOMER)
        val store = AccountStoreSummary(id = storeA, name = "Магазин А")
        return listOf(
            PresentationCase(
                name = "authenticated without capabilities hides actions and sign-out",
                state = AccountUiState(
                    themeMode = ThemeMode.SYSTEM,
                    session = profile
                ),
                layout = WindowLayout.Compact,
                expected = AccountPresentation(
                    showProfilePanel = true,
                    showStorePanel = false,
                    showStoreAction = false,
                    showSignInAction = false,
                    showSignOutAction = false,
                    useTwoColumnLayout = false
                )
            ),
            PresentationCase(
                name = "authenticated with store and capabilities shows two columns on wide layout",
                state = AccountUiState(
                    themeMode = ThemeMode.SYSTEM,
                    session = profile,
                    currentStore = store,
                    capabilities = AccountCapabilities(
                        canOpenSignIn = true,
                        canChangeStore = true,
                        canSignOut = true
                    )
                ),
                layout = WindowLayout.Wide,
                expected = AccountPresentation(
                    showProfilePanel = true,
                    showStorePanel = true,
                    showStoreAction = true,
                    showSignInAction = false,
                    showSignOutAction = true,
                    useTwoColumnLayout = true
                )
            ),
            PresentationCase(
                name = "authenticated employee without store still sees picker when allowed",
                state = AccountUiState(
                    themeMode = ThemeMode.DARK,
                    session = profile.copy(role = UserRole.EMPLOYEE),
                    capabilities = AccountCapabilities(canChangeStore = true, canSignOut = true)
                ),
                layout = WindowLayout.Compact,
                expected = AccountPresentation(
                    showProfilePanel = true,
                    showStorePanel = true,
                    showStoreAction = true,
                    showSignInAction = false,
                    showSignOutAction = true,
                    useTwoColumnLayout = false
                )
            )
        )
    }

    @Test
    fun `when sign-in submit is checked then loading or disabled state blocks submission`() {
        val cases = listOf(
            SignInUiState(canSubmit = true, isLoading = false) to true,
            SignInUiState(canSubmit = true, isLoading = true) to false,
            SignInUiState(canSubmit = false, isLoading = false) to false,
            SignInUiState(canSubmit = false, isLoading = true) to false
        )

        for ((state, expected) in cases) {
            assertEquals("state=$state", expected, canSubmitSignIn(state))
        }
    }

    @Test
    fun `when sign-in state and intent are formatted then email and password are never exposed`() {
        val secret = "SuperSecret#123"
        val email = "private.user@example.invalid"
        val state = SignInUiState(email = email, password = secret, isLoading = true)
        val intent = SignInIntent.PasswordChanged(secret)

        assertFalse(state.toString().contains(secret))
        assertFalse(state.toString().contains(email))
        assertFalse(intent.toString().contains(secret))
        assertTrue(state.toString().contains("hasPassword=true"))
        assertTrue(intent.toString().contains("length=${secret.length}"))
    }

    @Test
    fun `when store sheet state is evaluated then loading error empty and list follow priority`() {
        val cases = listOf(
            StoreChoiceUiState(
                stores = sampleStores,
                isLoading = true,
                errorMessage = "Ошибка"
            ) to StoreSheetBodyState.Loading,
            StoreChoiceUiState(
                stores = sampleStores,
                isLoading = false,
                errorMessage = "Сбой загрузки"
            ) to StoreSheetBodyState.Error,
            StoreChoiceUiState(
                stores = emptyList(),
                isLoading = false,
                errorMessage = "   "
            ) to StoreSheetBodyState.Empty,
            StoreChoiceUiState(
                stores = sampleStores,
                selectedStoreId = storeA
            ) to StoreSheetBodyState.List
        )

        for ((state, expected) in cases) {
            assertEquals("state=$state", expected, resolveStoreSheetBodyState(state))
        }
    }

    @Test
    fun `when store selection is confirmed then only valid changes emit store selected intent`() {
        val listState = StoreChoiceUiState(stores = sampleStores, selectedStoreId = storeA)
        val loadingState = listState.copy(isLoading = true)
        val errorState = listState.copy(errorMessage = "Ошибка")
        val missingStore = StoreId("store-missing")

        assertEquals(StoreChoiceIntent.StoreSelected(storeB), resolveStoreConfirmIntent(listState, storeB))
        assertEquals(StoreChoiceIntent.Dismiss, resolveStoreConfirmIntent(listState, storeA))
        assertNull(resolveStoreConfirmIntent(listState, null))
        assertNull(resolveStoreConfirmIntent(listState, missingStore))
        assertNull(resolveStoreConfirmIntent(loadingState, storeB))
        assertNull(resolveStoreConfirmIntent(errorState, storeB))
        assertNull(resolveStoreConfirmIntent(StoreChoiceUiState(), storeA))
    }

    @Test
    fun `when optional text is normalized then blank values become null and text is trimmed`() {
        assertNull(nonBlankOrNull(null))
        assertNull(nonBlankOrNull(""))
        assertNull(nonBlankOrNull("   \t\n "))
        assertEquals("Адрес точки", nonBlankOrNull("  Адрес точки  "))
    }
}

private data class PresentationCase(
    val name: String,
    val state: AccountUiState,
    val layout: WindowLayout,
    val expected: AccountPresentation
)
