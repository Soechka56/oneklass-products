package ru.oneklass.products

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.core.context.unloadKoinModules
import org.koin.core.module.Module
import org.koin.dsl.module
import ru.oneklass.products.core.database.store.CatalogCacheStore
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.di.networkModule
import ru.oneklass.products.core.network.di.sessionModule
import ru.oneklass.products.core.network.session.SessionStore
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository
import ru.oneklass.products.feature.cart.impl.R as CartR
import ru.oneklass.products.feature.cart.impl.di.cartDataModule
import ru.oneklass.products.feature.cart.impl.di.checkoutDataModule
import ru.oneklass.products.feature.catalog.impl.di.catalogDataModule
import ru.oneklass.products.feature.orders.impl.di.ordersDataModule
import ru.oneklass.products.feature.picking.impl.di.pickingDataModule
import ru.oneklass.products.feature.stock.impl.di.stockDataModule

@OptIn(ExperimentalTestApi::class)
class BuyerCartCheckoutFlowTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var server: FakeSaleorBuyerServer
    private lateinit var overrideModule: Module
    private var scenario: ActivityScenario<MainActivity>? = null

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setUp() {
        server = FakeSaleorBuyerServer()
        overrideModule = module {
            single<SaleorGraphQlClient> { server }
        }
        unloadKoinModules(NETWORK_DEPENDENT_MODULES)
        loadKoinModules(NETWORK_DEPENDENT_MODULES + overrideModule)
        runBlocking {
            val koin = GlobalContext.get()
            koin.get<SessionStore>().logout()
            koin.get<CartRepository>().clearLocalSession()
            koin.get<CatalogCacheStore>().clearAll()
        }
    }

    @After
    fun tearDown() {
        scenario?.close()
        scenario = null
        runBlocking {
            val koin = GlobalContext.get()
            koin.get<SessionStore>().logout()
            koin.get<CartRepository>().clearLocalSession()
            koin.get<CatalogCacheStore>().clearAll()
        }
        // Восстанавливаем боевой SaleorGraphQlClient и сбрасываем кэш singleton-репозиториев для остальных тестов.
        unloadKoinModules(NETWORK_DEPENDENT_MODULES + overrideModule)
        loadKoinModules(NETWORK_DEPENDENT_MODULES)
    }

    @Test
    fun buyerCanSignInAddTwoPacksEditCartChoosePickupAndDeliveryAndSignOut() {
        scenario = ActivityScenario.launch(MainActivity::class.java)

        signInFromCartTab()
        addTwoPacksInCatalog()
        verifyAndEditCartThenOpenCheckout()
        verifyPickupAndDeliveryCheckout()
        returnToCartAndSignOut()
    }

    private fun signInFromCartTab() {
        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorBuyerServer.PRODUCT_NAME), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(R.string.app_nav_cart)).assertIsDisplayed().performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.account_sign_in_title)), WAIT_TIMEOUT_MS)

        compose.onNodeWithText(str(R.string.account_sign_in_email_label))
            .performTextInput(FakeSaleorBuyerServer.BUYER_EMAIL)
        compose.onNodeWithText(str(R.string.account_sign_in_password_label))
            .performTextInput(FakeSaleorBuyerServer.BUYER_PASSWORD)
        compose.onNodeWithText(str(R.string.account_sign_in_submit)).performClick()

        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorBuyerServer.PRODUCT_NAME), WAIT_TIMEOUT_MS)
    }

    private fun addTwoPacksInCatalog() {
        compose.waitUntilAtLeastOneExists(hasText(str(DesignR.string.ds_quantity_add)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(DesignR.string.ds_quantity_add)).performClick()

        compose.waitUntilAtLeastOneExists(hasContentDescription(str(DesignR.string.ds_quantity_more)), WAIT_TIMEOUT_MS)
        compose.onNodeWithContentDescription(str(DesignR.string.ds_quantity_more)).performClick()

        compose.waitUntil(WAIT_TIMEOUT_MS) {
            compose.onAllNodesWithText(context.getString(DesignR.string.ds_quantity_units, 2))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("2", useUnmergedTree = true).assertIsDisplayed()
    }

    private fun verifyAndEditCartThenOpenCheckout() {
        compose.onNodeWithText(str(R.string.app_nav_cart)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(CartR.string.basket_dock_cta)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(FakeSaleorBuyerServer.PRODUCT_NAME).assertIsDisplayed()
        compose.waitUntilAtLeastOneExists(hasText(TOTAL_TWO_PACKS, substring = true), WAIT_TIMEOUT_MS)

        // Уменьшаем 2 -> 1 и возвращаем 1 -> 2, сверяя серверную сумму.
        compose.onNodeWithContentDescription(str(DesignR.string.ds_quantity_less)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(TOTAL_ONE_PACK, substring = true), WAIT_TIMEOUT_MS)

        compose.onNodeWithContentDescription(str(DesignR.string.ds_quantity_more)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(TOTAL_TWO_PACKS, substring = true), WAIT_TIMEOUT_MS)

        compose.onNodeWithText(str(CartR.string.basket_dock_cta)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(CartR.string.checkout_title)), WAIT_TIMEOUT_MS)
    }

    private fun verifyPickupAndDeliveryCheckout() {
        // Выбор реальной точки самовывоза.
        compose.waitUntilAtLeastOneExists(hasText(str(CartR.string.checkout_pickup_choose)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(CartR.string.checkout_pickup_choose)).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorBuyerServer.WAREHOUSE_NAME), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(FakeSaleorBuyerServer.WAREHOUSE_NAME).performClick()
        compose.onNode(
            hasText(str(CartR.string.checkout_pickup_sheet_confirm)) and hasAnyAncestor(isDialog())
        ).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(CartR.string.checkout_pickup_change)), WAIT_TIMEOUT_MS)

        // Переключение на доставку, ввод адреса и выбор серверного тарифа с пересчётом итога.
        compose.onNodeWithText(str(CartR.string.checkout_fulfillment_delivery)).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(CartR.string.checkout_delivery_address_label)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(CartR.string.checkout_delivery_address_label))
            .performScrollTo()
            .performTextInput("123 Main St, New York, 10001")

        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorBuyerServer.SHIPPING_RATE_NAME), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(FakeSaleorBuyerServer.SHIPPING_RATE_NAME).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText(TOTAL_WITH_DELIVERY, substring = true), WAIT_TIMEOUT_MS)

        // Вкладка остаётся на доставке, оплата честно недоступна, checkoutComplete не вызывается.
        compose.onNodeWithText(str(CartR.string.checkout_delivery_title)).assertIsDisplayed()
        compose.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasText(str(CartR.string.checkout_payment_unavailable_title)))
        compose.onNodeWithText(str(CartR.string.checkout_payment_unavailable_title)).assertIsDisplayed()
        compose.onAllNodesWithText(str(CartR.string.checkout_dock_submit)).onFirst().assertIsNotEnabled()
        assertEquals(0, server.checkoutCompleteCalls)
    }

    private fun returnToCartAndSignOut() {
        compose.onNodeWithContentDescription(str(R.string.account_header_back)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(CartR.string.basket_dock_cta)), WAIT_TIMEOUT_MS)

        compose.onNodeWithContentDescription(str(R.string.account_header_profile)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.account_sign_out_action)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(R.string.account_sign_out_action)).performClick()

        // После выхода возвращаемся в гостевой каталог, и корзина предыдущего покупателя недоступна.
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.app_nav_cart)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(R.string.app_nav_cart)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.account_sign_in_title)), WAIT_TIMEOUT_MS)
    }

    private fun str(resId: Int): String = context.getString(resId)

    companion object {
        private const val WAIT_TIMEOUT_MS: Long = 10_000L
        private const val TOTAL_ONE_PACK: String = "1,99\u00A0USD"
        private const val TOTAL_TWO_PACKS: String = "3,98\u00A0USD"
        private const val TOTAL_WITH_DELIVERY: String = "8,98\u00A0USD"
        private val NETWORK_DEPENDENT_MODULES = listOf(
            applicationModule,
            networkModule,
            sessionModule,
            cartDataModule,
            checkoutDataModule,
            catalogDataModule,
            ordersDataModule,
            pickingDataModule,
            stockDataModule
        )
    }
}
