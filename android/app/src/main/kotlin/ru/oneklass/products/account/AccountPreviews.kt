package ru.oneklass.products.account

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.ThemeMode
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole

private fun sampleCustomerAccountState(themeMode: ThemeMode = ThemeMode.SYSTEM) = AccountUiState(
    themeMode = themeMode,
    session = AccountProfile(
        displayName = "Анна Петрова",
        email = "customer@example.invalid",
        role = UserRole.CUSTOMER
    ),
    currentStore = AccountStoreSummary(
        id = StoreId("store-sample-1"),
        name = "Пример магазина №1",
        address = "Пример адреса",
        hours = "08:00–22:00"
    ),
    capabilities = AccountCapabilities(
        canChangeStore = true,
        canSignOut = true
    ),
    showBack = true
)

@Preview(name = "Account Guest Light 320dp", widthDp = 320)
@Composable
private fun AccountGuestLightPreview() {
    OneKlassTheme(dark = false) {
        AccountScreen(state = AccountUiState(themeMode = ThemeMode.SYSTEM), onIntent = {})
    }
}

@Preview(name = "Account Guest Dark 320dp", widthDp = 320, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AccountGuestDarkPreview() {
    OneKlassTheme(dark = true) {
        AccountScreen(state = AccountUiState(themeMode = ThemeMode.DARK), onIntent = {})
    }
}

@Preview(name = "Account Guest 320dp 1.5x", widthDp = 320, fontScale = 1.5f)
@Composable
private fun AccountGuestLargeFontPreview() {
    OneKlassTheme(dark = false) {
        AccountScreen(
            state = AccountUiState(
                themeMode = ThemeMode.LIGHT,
                capabilities = AccountCapabilities(canOpenSignIn = true)
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Account Authenticated Light 390dp", widthDp = 390)
@Composable
private fun AccountAuthenticatedLightPreview() {
    OneKlassTheme(dark = false) {
        AccountScreen(state = sampleCustomerAccountState(ThemeMode.LIGHT), onIntent = {})
    }
}

@Preview(
    name = "Account Employee Dark 390dp",
    widthDp = 390,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun AccountEmployeeDarkPreview() {
    OneKlassTheme(dark = true) {
        AccountScreen(
            state = AccountUiState(
                themeMode = ThemeMode.DARK,
                session = AccountProfile(
                    displayName = "Иван Смирнов",
                    role = UserRole.EMPLOYEE
                ),
                currentStore = AccountStoreSummary(
                    id = StoreId("store-sample-2"),
                    name = "Пример магазина №2"
                ),
                capabilities = AccountCapabilities(canChangeStore = true, canSignOut = true),
                showBack = true
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Account Compact 599dp", widthDp = 599)
@Composable
private fun AccountCompactBoundaryPreview() {
    OneKlassTheme(dark = false) {
        AccountScreen(state = sampleCustomerAccountState(ThemeMode.SYSTEM), onIntent = {})
    }
}

@Preview(name = "Account Wide 600dp", widthDp = 600)
@Composable
private fun AccountWideBoundaryPreview() {
    OneKlassTheme(dark = false) {
        AccountScreen(state = sampleCustomerAccountState(ThemeMode.SYSTEM), onIntent = {})
    }
}

@Preview(name = "Account Long Text 320dp 1.5x", widthDp = 320, fontScale = 1.5f)
@Composable
private fun AccountLongTextPreview() {
    OneKlassTheme(dark = false) {
        AccountScreen(
            state = AccountUiState(
                themeMode = ThemeMode.SYSTEM,
                session = AccountProfile(
                    displayName = "Александра Константиновна Воронцова-Дашкова",
                    email = "very.long.customer.email.address@example.invalid",
                    role = UserRole.EMPLOYEE
                ),
                currentStore = AccountStoreSummary(
                    id = StoreId("store-sample-long"),
                    name = "Очень длинное демонстрационное название магазина для проверки переноса",
                    address = "Пример длинного адреса без привязки к реальной улице и дому",
                    hours = "Ежедневно с восьми утра до одиннадцати вечера"
                ),
                capabilities = AccountCapabilities(canChangeStore = true, canSignOut = true),
                errorMessage = "Не удалось завершить операцию. Повторите попытку позже.",
                showBack = true
            ),
            onIntent = {}
        )
    }
}
