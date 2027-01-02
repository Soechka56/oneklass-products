package ru.oneklass.products

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test

class CatalogLaunchTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun guestStartsInCatalogAndKeepsSearchWhenReturningFromProfile() {
        val search = compose.onNode(hasSetTextAction())
        search.assertIsDisplayed().performTextInput("Apple")
        compose.onNodeWithContentDescription(label(R.string.account_header_profile)).performClick()
        compose.onNodeWithText(label(R.string.account_theme_section)).assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.account_header_back)).performClick()
        search.assertIsDisplayed().assertTextContains("Apple")
    }

    @Test
    fun guestCanReachSignInAndNavigateBackToCatalog() {
        compose.onNodeWithContentDescription(label(R.string.account_header_profile)).performClick()
        compose.onNodeWithText(label(R.string.account_sign_in_open_action)).performClick()
        compose.onNodeWithText(label(R.string.account_sign_in_title)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.account_sign_in_submit)).assertIsNotEnabled()
        repeat(2) {
            compose.onNodeWithContentDescription(label(R.string.account_header_back)).performClick()
        }
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
    }

    @Test
    fun guestTappingCartTabOpensSignInAndReturnsToCatalog() {
        compose.onNodeWithText(label(R.string.app_nav_cart)).assertIsDisplayed().performClick()
        compose.onNodeWithText(label(R.string.account_sign_in_title)).assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.account_header_back)).performClick()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
    }

    private fun label(id: Int) = compose.activity.getString(id)
}
