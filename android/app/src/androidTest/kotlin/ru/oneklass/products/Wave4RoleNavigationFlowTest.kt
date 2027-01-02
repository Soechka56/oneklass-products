package ru.oneklass.products

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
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
import ru.oneklass.products.feature.catalog.impl.R as CatalogR
import ru.oneklass.products.feature.catalog.impl.di.catalogDataModule
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.impl.R as OrdersR
import ru.oneklass.products.feature.orders.impl.di.ordersDataModule
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.impl.R as PickingR
import ru.oneklass.products.feature.picking.impl.di.pickingDataModule
import ru.oneklass.products.feature.stock.api.domain.repository.StockRepository
import ru.oneklass.products.feature.stock.impl.R as StockR
import ru.oneklass.products.feature.stock.impl.di.stockDataModule

@OptIn(ExperimentalTestApi::class)
class Wave4RoleNavigationFlowTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var server: FakeSaleorWave4Server
    private lateinit var overrideModule: Module
    private var scenario: ActivityScenario<MainActivity>? = null

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setUp() {
        server = FakeSaleorWave4Server()
        overrideModule = module {
            single<SaleorGraphQlClient> { server }
        }
        unloadKoinModules(NETWORK_DEPENDENT_MODULES)
        loadKoinModules(NETWORK_DEPENDENT_MODULES + overrideModule)
        clearSessionAndCaches()
    }

    @After
    fun tearDown() {
        scenario?.close()
        scenario = null
        clearSessionAndCaches()
        // Восстанавливаем боевые Koin-модули и сбрасываем кэш singleton-репозиториев для остальных тестов.
        unloadKoinModules(NETWORK_DEPENDENT_MODULES + overrideModule)
        loadKoinModules(NETWORK_DEPENDENT_MODULES)
    }

    @Test
    fun buyerEndToEndNavigationPreservesCatalogStateAndIsolatesLogout() {
        scenario = ActivityScenario.launch(MainActivity::class.java)

        browseFilterAndOpenMultiVariantPdp()
        signInAsBuyerAndInspectOrders()
        verifyCartCheckoutAndBuyerLogoutIsolation()
    }

    @Test
    fun employeeEndToEndNavigationAndLogoutBackIsolation() {
        scenario = ActivityScenario.launch(MainActivity::class.java)

        // Вход сотрудника через реальный экран входа в профиле (без переключателей ролей).
        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorWave4Server.COFFEE_NAME), WAIT_TIMEOUT_MS)
        compose.onNodeWithContentDescription(str(R.string.account_header_profile)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.account_sign_in_open_action)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(R.string.account_sign_in_open_action)).performClick()
        submitCredentials(FakeSaleorWave4Server.EMPLOYEE_EMAIL, FakeSaleorWave4Server.EMPLOYEE_PASSWORD)

        // Стартовый экран сотрудника — Очередь сборки; покупательских вкладок нет.
        compose.waitUntilAtLeastOneExists(hasText(str(PickingR.string.assembly_queue_title)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(R.string.app_nav_queue)).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.app_nav_stock)).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.app_nav_catalog)).assertDoesNotExist()
        compose.onNodeWithText(str(R.string.app_nav_orders)).assertDoesNotExist()

        // Очередь -> Карточка задания сборки -> Назад.
        val orderTitle = context.getString(
            PickingR.string.assembly_queue_order_title,
            FakeSaleorWave4Server.ORDER_NUMBER
        )
        compose.waitUntilAtLeastOneExists(hasText(orderTitle), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(PickingR.string.assembly_queue_action_open)).performClick()

        val taskTitle = context.getString(PickingR.string.assembly_task_title, FakeSaleorWave4Server.ORDER_NUMBER)
        compose.waitUntilAtLeastOneExists(hasText(taskTitle), WAIT_TIMEOUT_MS)
        compose.onNodeWithContentDescription(str(PickingR.string.assembly_task_back)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(PickingR.string.assembly_queue_title)), WAIT_TIMEOUT_MS)

        // Переключение на вкладку Остатки -> Карточка позиции -> Назад.
        compose.onNodeWithText(str(R.string.app_nav_stock)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(StockR.string.inventory_screen_title)), WAIT_TIMEOUT_MS)
        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorWave4Server.COFFEE_NAME), WAIT_TIMEOUT_MS)
        val openPositionCd = context.getString(
            StockR.string.inventory_position_open_cd,
            FakeSaleorWave4Server.COFFEE_NAME
        )
        compose.onNodeWithContentDescription(openPositionCd).performClick()

        compose.waitUntilAtLeastOneExists(hasText(str(StockR.string.inventory_details_title)), WAIT_TIMEOUT_MS)
        compose.waitUntilAtLeastOneExists(hasText(str(StockR.string.inventory_details_metrics_title)), WAIT_TIMEOUT_MS)
        compose.onNodeWithContentDescription(str(StockR.string.inventory_back_cd)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(StockR.string.inventory_screen_title)), WAIT_TIMEOUT_MS)

        // Профиль -> Выход -> возврат в гостевой каталог без возврата на служебные экраны.
        compose.onNodeWithContentDescription(str(R.string.account_header_profile)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.account_sign_out_action)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(R.string.account_sign_out_action)).performClick()

        compose.waitUntilAtLeastOneExists(hasText(str(R.string.app_nav_catalog)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(R.string.app_nav_queue)).assertDoesNotExist()
        compose.onNodeWithText(str(R.string.app_nav_stock)).assertDoesNotExist()
        compose.onNodeWithText(str(PickingR.string.assembly_queue_title)).assertDoesNotExist()

        // Открытие профиля и возврат назад возвращают только в гостевой каталог.
        compose.onNodeWithContentDescription(str(R.string.account_header_profile)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.account_sign_in_open_action)), WAIT_TIMEOUT_MS)
        compose.onNodeWithContentDescription(str(R.string.account_header_back)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.app_nav_catalog)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(R.string.app_nav_queue)).assertDoesNotExist()
    }

    @Test
    fun catalogSearchAndCategorySurviveActivityRecreation() {
        scenario = ActivityScenario.launch(MainActivity::class.java)

        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorWave4Server.CAT_DRINKS_NAME), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(FakeSaleorWave4Server.CAT_DRINKS_NAME).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Arabica")
        compose.waitUntil(WAIT_TIMEOUT_MS) {
            compose.onAllNodesWithText(FakeSaleorWave4Server.BREAD_NAME).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText(FakeSaleorWave4Server.COFFEE_NAME).assertIsDisplayed()

        // Пересоздаём Activity (поворот / пересоздание экрана) и проверяем сохранённые поиск и категорию.
        scenario!!.recreate()

        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorWave4Server.COFFEE_NAME), WAIT_TIMEOUT_MS)
        compose.onNode(hasSetTextAction()).assertTextContains("Arabica")
        compose.onNodeWithText(FakeSaleorWave4Server.CAT_DRINKS_NAME).assertIsSelected()
        compose.onNodeWithText(FakeSaleorWave4Server.BREAD_NAME).assertDoesNotExist()
    }

    private fun browseFilterAndOpenMultiVariantPdp() {
        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorWave4Server.COFFEE_NAME), WAIT_TIMEOUT_MS)
        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorWave4Server.CAT_DRINKS_NAME), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(FakeSaleorWave4Server.BREAD_NAME).assertIsDisplayed()

        // Поиск + выбор категории фильтруют список.
        compose.onNodeWithText(FakeSaleorWave4Server.CAT_DRINKS_NAME).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Arabica")
        compose.waitUntil(WAIT_TIMEOUT_MS) {
            compose.onAllNodesWithText(FakeSaleorWave4Server.BREAD_NAME).fetchSemanticsNodes().isEmpty()
        }

        // Переход на мультивариантный PDP и явный выбор варианта.
        compose.onNodeWithText(FakeSaleorWave4Server.COFFEE_NAME).performClick()
        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorWave4Server.COFFEE_VARIANT_LARGE), WAIT_TIMEOUT_MS)
        compose.onNode(hasText(FakeSaleorWave4Server.COFFEE_VARIANT_LARGE)).performClick()
        compose.waitUntil(WAIT_TIMEOUT_MS) {
            compose.onAllNodes(
                hasText(FakeSaleorWave4Server.COFFEE_VARIANT_LARGE) and isSelected()
            ).fetchSemanticsNodes().isNotEmpty()
        }

        // Возврат назад сохраняет поисковый запрос и выбранную категорию.
        compose.onNodeWithContentDescription(str(CatalogR.string.product_back_description)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorWave4Server.COFFEE_NAME), WAIT_TIMEOUT_MS)
        compose.onNode(hasSetTextAction()).assertTextContains("Arabica")
        compose.onNodeWithText(FakeSaleorWave4Server.CAT_DRINKS_NAME).assertIsSelected()
        compose.onNodeWithText(FakeSaleorWave4Server.BREAD_NAME).assertDoesNotExist()

        // Сброс поиска и категории возвращает все товары.
        compose.onNodeWithContentDescription(str(CatalogR.string.browse_search_clear_cd)).performClick()
        compose.onNodeWithText(str(CatalogR.string.browse_category_all)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorWave4Server.BREAD_NAME), WAIT_TIMEOUT_MS)
    }

    private fun signInAsBuyerAndInspectOrders() {
        // Гостевой переход на вкладку Заказы открывает экран входа.
        compose.onNodeWithText(str(R.string.app_nav_orders)).assertIsDisplayed().performClick()
        submitCredentials(FakeSaleorWave4Server.BUYER_EMAIL, FakeSaleorWave4Server.BUYER_PASSWORD)

        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorWave4Server.BREAD_NAME), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(R.string.app_nav_orders)).performClick()

        val orderTitle = context.getString(
            OrdersR.string.customerorders_order_number,
            FakeSaleorWave4Server.ORDER_NUMBER
        )
        compose.waitUntilAtLeastOneExists(hasText(str(OrdersR.string.customerorders_history_title)), WAIT_TIMEOUT_MS)
        compose.waitUntilAtLeastOneExists(hasText(orderTitle), WAIT_TIMEOUT_MS)

        // История заказов -> Карточка заказа -> Назад.
        compose.onNodeWithText(orderTitle).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(OrdersR.string.customerorders_contents_title)), WAIT_TIMEOUT_MS)
        val orderLineTitle = "${FakeSaleorWave4Server.COFFEE_NAME} · ${FakeSaleorWave4Server.COFFEE_VARIANT_SMALL}"
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(orderLineTitle, substring = true))
        compose.onNodeWithText(orderLineTitle, substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription(str(OrdersR.string.customerorders_back)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(OrdersR.string.customerorders_history_title)), WAIT_TIMEOUT_MS)
    }

    private fun verifyCartCheckoutAndBuyerLogoutIsolation() {
        compose.onNodeWithText(str(R.string.app_nav_catalog)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(DesignR.string.ds_quantity_add)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(DesignR.string.ds_quantity_add)).performClick()

        compose.onNodeWithText(str(R.string.app_nav_cart)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(CartR.string.basket_dock_cta)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(CartR.string.basket_dock_cta)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(CartR.string.checkout_title)), WAIT_TIMEOUT_MS)

        // Назад в корзину -> Профиль -> Выход.
        compose.onNodeWithContentDescription(str(R.string.account_header_back)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(CartR.string.basket_dock_cta)), WAIT_TIMEOUT_MS)
        compose.onNodeWithContentDescription(str(R.string.account_header_profile)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.account_sign_out_action)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(R.string.account_sign_out_action)).performClick()

        // После выхода возвращаемся в гостевой каталог; Корзина и Заказы ведут на вход, не к данным покупателя.
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.app_nav_cart)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(R.string.app_nav_cart)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.account_sign_in_title)), WAIT_TIMEOUT_MS)
        compose.onNodeWithContentDescription(str(R.string.account_header_back)).performClick()

        compose.waitUntilAtLeastOneExists(hasText(str(R.string.app_nav_orders)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(R.string.app_nav_orders)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.account_sign_in_title)), WAIT_TIMEOUT_MS)
        compose.onNodeWithContentDescription(str(R.string.account_header_back)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(FakeSaleorWave4Server.COFFEE_NAME), WAIT_TIMEOUT_MS)
    }

    private fun submitCredentials(email: String, password: String) {
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.account_sign_in_title)), WAIT_TIMEOUT_MS)
        compose.onNodeWithText(str(R.string.account_sign_in_email_label)).performTextInput(email)
        compose.onNodeWithText(str(R.string.account_sign_in_password_label)).performTextInput(password)
        compose.onNodeWithText(str(R.string.account_sign_in_submit)).performClick()
    }

    private fun clearSessionAndCaches() {
        runBlocking {
            val koin = GlobalContext.get()
            koin.get<SessionStore>().logout()
            koin.get<CartRepository>().clearLocalSession()
            koin.get<CatalogCacheStore>().clearAll()
            koin.get<OrderRepository>().clearCache()
            koin.get<PickingRepository>().clearLocalSession()
            koin.get<StockRepository>().clearLocalSession()
        }
    }

    private fun str(resId: Int): String = context.getString(resId)

    companion object {
        private const val WAIT_TIMEOUT_MS: Long = 10_000L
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
