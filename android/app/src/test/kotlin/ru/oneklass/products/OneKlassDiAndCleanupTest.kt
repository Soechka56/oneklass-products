package ru.oneklass.products

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import ru.oneklass.products.account.SignInUiState
import ru.oneklass.products.account.mapSignInErrorMessageRes
import ru.oneklass.products.account.prepareSignInSubmission
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.session.SessionCleanup
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.database.di.databaseModule
import ru.oneklass.products.core.database.model.CachedCatalogPage
import ru.oneklass.products.core.database.model.CachedCatalogSnapshot
import ru.oneklass.products.core.database.model.CatalogCacheAccount
import ru.oneklass.products.core.database.model.CatalogCacheScope
import ru.oneklass.products.core.database.store.CatalogCacheStore
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.api.SaleorAuthApi
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.client.SaleorNetworkConfig
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.core.network.client.SaleorTokenProvider
import ru.oneklass.products.core.network.di.networkModule
import ru.oneklass.products.core.network.di.sessionModule
import ru.oneklass.products.core.network.exception.SaleorMutationError
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.core.network.model.SaleorAuthTokens
import ru.oneklass.products.core.network.model.SaleorLoginResult
import ru.oneklass.products.core.network.model.SaleorRefreshResult
import ru.oneklass.products.core.network.model.SaleorServerUser
import ru.oneklass.products.core.network.model.SaleorVerifyResult
import ru.oneklass.products.core.network.session.InMemorySessionTokenStorage
import ru.oneklass.products.core.network.session.SessionError
import ru.oneklass.products.core.network.session.SessionResult
import ru.oneklass.products.core.network.session.SessionStore
import ru.oneklass.products.core.network.session.SessionTokenHolder
import ru.oneklass.products.core.network.session.SessionTokenStorage
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.repository.CartActions
import ru.oneklass.products.feature.cart.api.domain.repository.CartReader
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutRepository
import ru.oneklass.products.feature.cart.api.domain.usecase.ClearCartUseCase
import ru.oneklass.products.feature.cart.api.domain.usecase.SetCartQuantityUseCase
import ru.oneklass.products.feature.cart.api.navigation.CartNavKey
import ru.oneklass.products.feature.cart.impl.data.repository.CheckoutIdStore
import ru.oneklass.products.feature.cart.impl.data.repository.InMemoryCheckoutIdStore
import ru.oneklass.products.feature.cart.impl.di.cartDataModule
import ru.oneklass.products.feature.cart.impl.di.cartDomainModule
import ru.oneklass.products.feature.cart.impl.di.cartPresentationModule
import ru.oneklass.products.feature.cart.impl.di.checkoutDataModule
import ru.oneklass.products.feature.cart.impl.presentation.basket.CartViewModel
import ru.oneklass.products.feature.cart.impl.presentation.checkout.CheckoutViewModel
import ru.oneklass.products.feature.catalog.api.domain.repository.CatalogRepository
import ru.oneklass.products.feature.catalog.api.domain.repository.ProductDetailsRepository
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetCatalogCategoriesUseCase
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetCatalogProductsUseCase
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetProductDetailsUseCase
import ru.oneklass.products.feature.catalog.api.navigation.CatalogNavKey
import ru.oneklass.products.feature.catalog.impl.di.catalogDataModule
import ru.oneklass.products.feature.catalog.impl.di.catalogDomainModule
import ru.oneklass.products.feature.catalog.impl.di.catalogPresentationModule
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogBrowseViewModel
import ru.oneklass.products.feature.catalog.impl.presentation.product.ProductDetailsViewModel
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage
import ru.oneklass.products.feature.orders.api.domain.repository.OrderReader
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.api.domain.usecase.GetCustomerOrderDetailsUseCase
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderHistoryPageUseCase
import ru.oneklass.products.feature.orders.api.navigation.OrdersNavKey
import ru.oneklass.products.feature.orders.impl.di.ordersDataModule
import ru.oneklass.products.feature.orders.impl.di.ordersDomainModule
import ru.oneklass.products.feature.orders.impl.di.ordersPresentationModule
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingQueueUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingTaskDetailsUseCase
import ru.oneklass.products.feature.picking.api.navigation.PickingNavKey
import ru.oneklass.products.feature.picking.impl.di.pickingDataModule
import ru.oneklass.products.feature.picking.impl.di.pickingDomainModule
import ru.oneklass.products.feature.picking.impl.di.pickingPresentationModule
import ru.oneklass.products.feature.picking.impl.presentation.assembly.PickingQueueViewModel
import ru.oneklass.products.feature.picking.impl.presentation.assembly.PickingTaskViewModel
import ru.oneklass.products.feature.stock.api.domain.model.StockInventoryPage
import ru.oneklass.products.feature.stock.api.domain.model.StockPosition
import ru.oneklass.products.feature.stock.api.domain.repository.StockRepository
import ru.oneklass.products.feature.stock.api.domain.usecase.GetStockPositionUseCase
import ru.oneklass.products.feature.stock.api.domain.usecase.GetStoreStockUseCase
import ru.oneklass.products.feature.stock.api.navigation.StockNavKey
import ru.oneklass.products.feature.stock.impl.di.stockDataModule
import ru.oneklass.products.feature.stock.impl.di.stockDomainModule
import ru.oneklass.products.feature.stock.impl.di.stockPresentationModule
import ru.oneklass.products.navigation.SessionNavigation

@OptIn(ExperimentalCoroutinesApi::class)
class OneKlassDiAndCleanupTest {
    private val defaultStore = StoreId("default-channel")
    private val secondaryStore = StoreId("channel-pln")
    private lateinit var viewModelStore: ViewModelStore

    @Before
    fun setUp() {
        viewModelStore = ViewModelStore()
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun `when app Koin modules load then all five feature bindings resolve cleanly`() {
        val registeredModules = appKoinModules()
        assertEquals(
            listOf(
                applicationModule,
                networkModule,
                databaseModule,
                sessionModule,
                cartDataModule,
                cartDomainModule,
                cartPresentationModule,
                checkoutDataModule,
                catalogDataModule,
                catalogDomainModule,
                catalogPresentationModule,
                ordersDataModule,
                ordersDomainModule,
                ordersPresentationModule,
                pickingDataModule,
                pickingDomainModule,
                pickingPresentationModule,
                stockDataModule,
                stockDomainModule,
                stockPresentationModule
            ),
            registeredModules
        )

        val app = koinApplication {
            modules(
                registeredModules + module {
                    single<CatalogCacheStore> { RecordingCatalogCacheStore() }
                    single<SessionTokenStorage> { InMemorySessionTokenStorage() }
                    single<CheckoutIdStore> { InMemoryCheckoutIdStore() }
                }
            )
        }
        try {
            val koin = app.koin
            val client = koin.get<SaleorGraphQlClient>()
            assertCoreAndCustomerBindings(koin)
            assertOrdersPickingStockBindings(koin)
            client.close()
        } finally {
            app.close()
        }
    }

    private fun assertCoreAndCustomerBindings(koin: org.koin.core.Koin) {
        val config = koin.get<SaleorNetworkConfig>()
        val tokenHolder = koin.get<SessionTokenHolder>()
        val tokenProvider = koin.get<SaleorTokenProvider>()
        val sessionStore = koin.get<SessionStore>()
        val sessionReader = koin.get<SessionReader>()
        val cartRepository = koin.get<CartRepository>()

        assertTrue(config.endpointUrl.startsWith("https://"))
        assertSame(tokenHolder, tokenProvider)
        assertSame(sessionStore, sessionReader)
        assertSame(cartRepository, koin.get<CartReader>())
        assertSame(cartRepository, koin.get<CartActions>())
        assertNotNull(koin.get<SaleorAuthApi>())
        assertNotNull(koin.get<SetCartQuantityUseCase>())
        assertNotNull(koin.get<ClearCartUseCase>())
        assertNotNull(koin.get<CheckoutRepository>())
        assertNotNull(koin.get<CatalogRepository>())
        assertNotNull(koin.get<ProductDetailsRepository>())
        assertNotNull(koin.get<GetCatalogProductsUseCase>())
        assertNotNull(koin.get<GetCatalogCategoriesUseCase>())
        assertNotNull(koin.get<GetProductDetailsUseCase>())
        assertNotNull(koin.get<AnalyticsTracker>())
    }

    private fun assertOrdersPickingStockBindings(koin: org.koin.core.Koin) {
        val orderRepository = koin.get<OrderRepository>()
        assertSame(orderRepository, koin.get<OrderReader>())
        assertNotNull(koin.get<GetOrderHistoryPageUseCase>())
        assertNotNull(koin.get<GetCustomerOrderDetailsUseCase>())
        assertNotNull(koin.get<PickingRepository>())
        assertNotNull(koin.get<GetPickingQueueUseCase>())
        assertNotNull(koin.get<GetPickingTaskDetailsUseCase>())
        assertNotNull(koin.get<StockRepository>())
        assertNotNull(koin.get<GetStoreStockUseCase>())
        assertNotNull(koin.get<GetStockPositionUseCase>())
        assertEquals(2, koin.getAll<SessionCleanup>().size)
    }

    @Test
    fun `when ViewModels resolve from app Koin graph then all five features instantiate`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val trackedScreens = mutableListOf<String>()
        val buyerScope = AccessScope(
            userId = UserId("buyer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = defaultStore,
            allowedStoreIds = setOf(defaultStore),
            generation = SessionGeneration.INITIAL
        )
        val app = koinApplication {
            modules(
                appKoinModules() + module {
                    single<SaleorGraphQlClient> { OfflineSaleorGraphQlClient }
                    single<CatalogCacheStore> { RecordingCatalogCacheStore() }
                    single<SessionTokenStorage> { InMemorySessionTokenStorage() }
                    single<CheckoutIdStore> { InMemoryCheckoutIdStore() }
                    single<AnalyticsTracker> { AnalyticsTracker { trackedScreens += it.value } }
                }
            )
        }
        try {
            val models = instantiateAllFeatureViewModels(app.koin, buyerScope)
            assertEquals(11, models.size)
            assertTrue("cart_basket" in trackedScreens)
            assertTrue("cart_checkout" in trackedScreens)
            assertTrue("catalog_browse" in trackedScreens)
            assertTrue("product_details" in trackedScreens)
            assertTrue("customer_order_history" in trackedScreens)
            assertTrue("customer_order_details" in trackedScreens)
            assertTrue("picking_queue" in trackedScreens)
            assertTrue("picking_task" in trackedScreens)
            assertTrue("stock_inventory" in trackedScreens)
        } finally {
            viewModelStore.clear()
            app.close()
        }
    }

    private fun instantiateAllFeatureViewModels(koin: org.koin.core.Koin, buyerScope: AccessScope): List<ViewModel> =
        listOf(
            registerInStore("session") { koin.get<AppSessionViewModel>() },
            registerInStore("cart") { koin.get<CartViewModel>() },
            registerInStore("checkout") { koin.get<CheckoutViewModel>() },
            registerInStore("catalog") { koin.get<CatalogBrowseViewModel>() },
            registerInStore("product") { koin.get<ProductDetailsViewModel> { parametersOf("UHJvZHVjdDox") } },
            registerInStore("order_history") {
                resolveInternalViewModel(
                    koin = koin,
                    className = "ru.oneklass.products.feature.orders.impl.presentation.customerorders." +
                        "CustomerOrderHistoryViewModel",
                    params = { parametersOf(buyerScope) }
                )
            },
            registerInStore("order_details") {
                resolveInternalViewModel(
                    koin = koin,
                    className = "ru.oneklass.products.feature.orders.impl.presentation.customerorders." +
                        "CustomerOrderDetailsViewModel",
                    params = { parametersOf(buyerScope, "T3JkZXI6MQ==", true) }
                )
            },
            registerInStore("picking_queue") { koin.get<PickingQueueViewModel> { parametersOf(defaultStore) } },
            registerInStore("picking_task") {
                koin.get<PickingTaskViewModel> { parametersOf(defaultStore, "T3JkZXI6MQ==") }
            },
            registerInStore("stock_inventory") {
                resolveInternalViewModel(
                    koin = koin,
                    className = "ru.oneklass.products.feature.stock.impl.presentation.inventory." +
                        "StockInventoryViewModel",
                    params = { parametersOf(defaultStore) }
                )
            },
            registerInStore("stock_details") {
                resolveInternalViewModel(
                    koin = koin,
                    className = "ru.oneklass.products.feature.stock.impl.presentation.inventory." +
                        "StockInventoryViewModel",
                    params = { parametersOf(defaultStore, "VmFyaWFudDox") }
                )
            }
        )

    @Test
    fun `when user logs out or switches account then SessionCleanup clears all five feature caches`() = runTest {
        val cacheStore = RecordingCatalogCacheStore()
        val checkoutIdStore = InMemoryCheckoutIdStore()
        val tokenStorage = InMemorySessionTokenStorage()
        val ordersSpy = RecordingOrderRepository()
        val pickingSpy = RecordingPickingRepository()
        val stockSpy = RecordingStockRepository()
        val buyerA = SaleorServerUser(userId = UserId("buyer-a"), isStaff = false, isActive = true)
        val buyerB = SaleorServerUser(userId = UserId("buyer-b"), isStaff = false, isActive = true)
        val authApi = StubSaleorAuthApi(
            usersByEmail = mapOf(
                "a@example.invalid" to buyerA,
                "b@example.invalid" to buyerB
            )
        )
        val app = koinApplication {
            modules(
                appKoinModules() + module {
                    single<SaleorGraphQlClient> { OfflineSaleorGraphQlClient }
                    single<SaleorAuthApi> { authApi }
                    single<CatalogCacheStore> { cacheStore }
                    single<SessionTokenStorage> { tokenStorage }
                    single<CheckoutIdStore> { checkoutIdStore }
                    single<OrderRepository> { ordersSpy }
                    single<PickingRepository> { pickingSpy }
                    single<StockRepository> { stockSpy }
                }
            )
        }
        try {
            val sessionStore = app.koin.get<SessionStore>()
            val scopeKeyA = CartScopeKey(buyerA.userId, defaultStore, defaultStore.value)

            val loginA = sessionStore.login("a@example.invalid", "pass-a", preferredStoreId = defaultStore)
            assertTrue(loginA is SessionResult.Success)
            checkoutIdStore.write(scopeKeyA, "Q2hlY2tvdXQ6YQ==")

            val logoutResult = sessionStore.logout()
            assertTrue(logoutResult is SessionResult.Success)
            assertNull(sessionStore.access.value)
            assertNull(checkoutIdStore.read(scopeKeyA))
            assertEquals(listOf(CatalogCacheAccount.Authenticated(buyerA.userId)), cacheStore.clearedAccounts)
            assertTrue(ordersSpy.clearCalls >= 1)
            assertTrue(pickingSpy.clearCalls >= 1)
            assertTrue(stockSpy.clearCalls >= 1)

            val ordersAfterLogout = ordersSpy.clearCalls
            val pickingAfterLogout = pickingSpy.clearCalls
            val stockAfterLogout = stockSpy.clearCalls

            val reloginA = sessionStore.login("a@example.invalid", "pass-a", preferredStoreId = defaultStore)
            val scopeA = (reloginA as SessionResult.Success).value
            checkoutIdStore.write(scopeKeyA, "Q2hlY2tvdXQ6YTI=")

            val switchToB = sessionStore.login("b@example.invalid", "pass-b", preferredStoreId = defaultStore)
            val scopeB = (switchToB as SessionResult.Success).value
            assertTrue(scopeB.generation > scopeA.generation)
            assertEquals(buyerB.userId, scopeB.userId)
            assertNull(checkoutIdStore.read(scopeKeyA))
            assertEquals(
                listOf(
                    CatalogCacheAccount.Authenticated(buyerA.userId),
                    CatalogCacheAccount.Authenticated(buyerA.userId)
                ),
                cacheStore.clearedAccounts
            )
            assertTrue(ordersSpy.clearCalls > ordersAfterLogout)
            assertTrue(pickingSpy.clearCalls > pickingAfterLogout)
            assertTrue(stockSpy.clearCalls > stockAfterLogout)
        } finally {
            app.close()
        }
    }

    @Test
    fun `when guest logs out then SessionCleanup clears local cart without clearing authenticated catalog caches`() =
        runTest {
            val cacheStore = RecordingCatalogCacheStore()
            val checkoutIdStore = InMemoryCheckoutIdStore()
            val guestScopeKey = CartScopeKey(UserId("stale-buyer"), defaultStore, defaultStore.value)
            checkoutIdStore.write(guestScopeKey, "Q2hlY2tvdXQ6c3RhbGU=")

            val app = koinApplication {
                modules(
                    appKoinModules() + module {
                        single<SaleorGraphQlClient> { OfflineSaleorGraphQlClient }
                        single<CatalogCacheStore> { cacheStore }
                        single<SessionTokenStorage> { InMemorySessionTokenStorage() }
                        single<CheckoutIdStore> { checkoutIdStore }
                    }
                )
            }
            try {
                val sessionStore = app.koin.get<SessionStore>()

                val logoutResult = sessionStore.logout()

                assertTrue(logoutResult is SessionResult.Success)
                assertNull(checkoutIdStore.read(guestScopeKey))
                assertTrue(cacheStore.clearedAccounts.isEmpty())
            } finally {
                app.close()
            }
        }

    @Test
    fun `when sign-in and session errors occur then SessionError maps cleanly and submit clears password`() {
        val invalidError = SessionError.InvalidCredentials(
            listOf(SaleorMutationError(field = "email", code = "INVALID_CREDENTIALS", safeMessage = "Invalid"))
        )
        val inactiveMutationError = SessionError.InvalidCredentials(
            listOf(SaleorMutationError(field = "email", code = "INACTIVE", safeMessage = "Inactive"))
        )
        val unconfirmedMutationError = SessionError.InvalidCredentials(
            listOf(SaleorMutationError(field = "email", code = "ACCOUNT_NOT_CONFIRMED", safeMessage = "Unconfirmed"))
        )
        val networkError = SessionError.Network(SaleorNetworkError.NetworkUnavailable)

        assertEquals(R.string.sign_in_invalid, mapSignInErrorMessageRes(invalidError))
        assertEquals(R.string.sign_in_inactive, mapSignInErrorMessageRes(inactiveMutationError))
        assertEquals(R.string.sign_in_inactive, mapSignInErrorMessageRes(unconfirmedMutationError))
        assertEquals(R.string.sign_in_inactive, mapSignInErrorMessageRes(SessionError.InactiveAccount))
        assertEquals(R.string.sign_in_invalid, mapSignInErrorMessageRes(SessionError.Unauthorized("JWT_INVALID")))
        assertEquals(R.string.sign_in_unavailable, mapSignInErrorMessageRes(SessionError.Forbidden("DENIED")))
        assertEquals(R.string.sign_in_unavailable, mapSignInErrorMessageRes(SessionError.StoreNotAllowed(defaultStore)))
        assertEquals(R.string.sign_in_session_changed, mapSignInErrorMessageRes(SessionError.NoActiveSession))
        assertEquals(R.string.sign_in_session_changed, mapSignInErrorMessageRes(SessionError.NoRefreshToken))
        assertEquals(R.string.sign_in_session_changed, mapSignInErrorMessageRes(SessionError.SessionChanged))
        assertEquals(R.string.sign_in_network, mapSignInErrorMessageRes(networkError))

        assertEquals(R.string.sign_in_inactive, mapSessionErrorMessageRes(SessionError.InactiveAccount))
        assertEquals(R.string.account_session_expired, mapSessionErrorMessageRes(SessionError.Unauthorized()))
        assertEquals(R.string.account_session_expired, mapSessionErrorMessageRes(SessionError.NoRefreshToken))
        assertEquals(R.string.sign_in_network, mapSessionErrorMessageRes(networkError))
        assertEquals(R.string.sign_in_unavailable, mapSessionErrorMessageRes(SessionError.Forbidden()))
        assertEquals(
            R.string.sign_in_unavailable,
            mapSessionErrorMessageRes(SessionError.StoreNotAllowed(defaultStore))
        )
        assertEquals(R.string.account_session_error, mapSessionErrorMessageRes(invalidError))
        assertEquals(R.string.account_session_error, mapSessionErrorMessageRes(SessionError.NoActiveSession))
        assertEquals(R.string.account_session_error, mapSessionErrorMessageRes(SessionError.SessionChanged))

        assertNull(prepareSignInSubmission(SignInUiState(email = "  ", password = "secret")))
        assertNull(prepareSignInSubmission(SignInUiState(email = "buyer@example.invalid", password = "")))
        assertNull(
            prepareSignInSubmission(
                SignInUiState(email = "buyer@example.invalid", password = "secret", isLoading = true)
            )
        )

        val secretPassword = "VerySecretPassword!99"
        val email = "buyer@example.invalid"
        val prepared = prepareSignInSubmission(
            SignInUiState(email = "  $email  ", password = secretPassword, generalError = "old", showBack = true)
        )
        assertNotNull(prepared)
        val submission = checkNotNull(prepared)
        assertEquals(email, submission.email)
        assertEquals(secretPassword, submission.password)
        assertEquals("", submission.loadingState.password)
        assertTrue(submission.loadingState.isLoading)
        assertNull(submission.loadingState.generalError)
        assertFalse(submission.toString().contains(secretPassword))
        assertFalse(submission.toString().contains(email))
        assertFalse(submission.loadingState.toString().contains(secretPassword))
    }

    @Test
    fun `when role boundaries are checked then guest customer and employee cannot open or restore foreign stacks`() {
        val buyer = AccessScope(
            userId = UserId("buyer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = defaultStore,
            allowedStoreIds = setOf(defaultStore),
            generation = SessionGeneration.INITIAL
        )
        val employee = buyer.switchAccount(
            userId = UserId("picker-1"),
            role = UserRole.EMPLOYEE,
            activeStoreId = defaultStore,
            allowedStoreIds = setOf(defaultStore)
        )
        val anotherBuyer = employee.switchAccount(
            userId = UserId("buyer-2"),
            role = UserRole.CUSTOMER,
            activeStoreId = defaultStore,
            allowedStoreIds = setOf(defaultStore)
        )

        val nav = SessionNavigation(null)
        assertTrue(nav.backStack.isEmpty())
        assertFalse(nav.open(buyer, PickingNavKey.Queue(defaultStore.value)))
        assertFalse(nav.open(employee, PickingNavKey.Queue(defaultStore.value)))

        nav.bind(buyer)
        assertEquals(listOf(CatalogNavKey.Root), nav.backStack)
        assertFalse(nav.open(buyer, PickingNavKey.Queue(defaultStore.value)))
        assertFalse(nav.open(buyer, StockNavKey.Inventory(defaultStore.value)))
        assertTrue(nav.open(buyer, CartNavKey.Root))
        val buyerSavedStack = nav.backStack.toList()

        nav.bind(employee)
        assertEquals(listOf(PickingNavKey.Queue(defaultStore.value)), nav.backStack)
        assertFalse(nav.open(employee, CatalogNavKey.Root))
        assertFalse(nav.open(employee, CartNavKey.Root))
        assertFalse(nav.open(employee, OrdersNavKey.History))
        assertFalse(nav.open(employee, PickingNavKey.Queue(secondaryStore.value)))
        assertFalse(nav.restore(buyer, buyerSavedStack))
        assertEquals(listOf(PickingNavKey.Queue(defaultStore.value)), nav.backStack)

        nav.bind(anotherBuyer)
        assertFalse(nav.restore(buyer, buyerSavedStack))
        assertEquals(listOf(CatalogNavKey.Root), nav.backStack)
    }

    private inline fun <reified T : ViewModel> registerInStore(key: String, crossinline create: () -> T): T {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = create() as VM
        }
        return ViewModelProvider(viewModelStore, factory)[key, T::class.java]
    }

    private fun resolveInternalViewModel(
        koin: org.koin.core.Koin,
        className: String,
        params: () -> org.koin.core.parameter.ParametersHolder
    ): ViewModel = koin.get(clazz = Class.forName(className).kotlin, parameters = params)
}

private object OfflineSaleorGraphQlClient : SaleorGraphQlClient {
    override suspend fun <T> execute(operation: SaleorOperation<T>): SaleorResult<T> =
        SaleorResult.Failure(SaleorNetworkError.NetworkUnavailable)

    override fun close() = Unit
}

private class RecordingCatalogCacheStore : CatalogCacheStore {
    val clearedAccounts: MutableList<CatalogCacheAccount> = mutableListOf()

    override suspend fun replaceFirstPage(scope: CatalogCacheScope, page: CachedCatalogPage) = Unit

    override suspend fun upsertPage(scope: CatalogCacheScope, page: CachedCatalogPage) = Unit

    override suspend fun readSnapshot(scope: CatalogCacheScope): CachedCatalogSnapshot? = null

    override suspend fun clearAccount(account: CatalogCacheAccount) {
        clearedAccounts += account
    }

    override suspend fun clearScope(scope: CatalogCacheScope) = Unit

    override suspend fun clearAll() = Unit
}

private class StubSaleorAuthApi(private val usersByEmail: Map<String, SaleorServerUser>) : SaleorAuthApi {
    private var tokenCounter: Int = 0

    override suspend fun login(email: String, password: String): SaleorResult<SaleorLoginResult> {
        val user = usersByEmail[email] ?: return SaleorResult.Failure(SaleorNetworkError.Unauthorized("INVALID"))
        tokenCounter += 1
        return SaleorResult.Success(
            SaleorLoginResult(
                tokens = SaleorAuthTokens(
                    accessToken = "access-token-$tokenCounter",
                    refreshToken = "refresh-token-$tokenCounter"
                ),
                user = user
            )
        )
    }

    override suspend fun currentUser(): SaleorResult<SaleorServerUser> =
        SaleorResult.Failure(SaleorNetworkError.Unauthorized())

    override suspend fun verifyToken(token: String): SaleorResult<SaleorVerifyResult> =
        SaleorResult.Success(SaleorVerifyResult(isValid = false, user = null))

    override suspend fun refreshToken(refreshToken: String): SaleorResult<SaleorRefreshResult> =
        SaleorResult.Failure(SaleorNetworkError.Unauthorized())

    override suspend fun logoutAllSessions(): SaleorResult<Unit> = SaleorResult.Success(Unit)
}

private class RecordingOrderRepository : OrderRepository {
    var clearCalls: Int = 0
        private set

    override suspend fun history(): Result<List<OrderSummary>> = Result.success(emptyList())

    override suspend fun historyPage(first: Int, afterCursor: String?): Result<OrderHistoryPage> =
        Result.failure(UnsupportedOperationException())

    override suspend fun order(orderId: String): Result<OrderSummary> = Result.failure(UnsupportedOperationException())

    override suspend fun orderDetails(orderId: String): Result<CustomerOrderDetails> =
        Result.failure(UnsupportedOperationException())

    override suspend fun clearCache() {
        clearCalls += 1
    }
}

private class RecordingPickingRepository : PickingRepository {
    var clearCalls: Int = 0
        private set

    override suspend fun loadQueue(storeId: StoreId, afterCursor: String?): Result<PickingQueuePage> =
        Result.failure(UnsupportedOperationException())

    override suspend fun loadOrderDetails(storeId: StoreId, orderId: String): Result<PickingOrderDetails> =
        Result.failure(UnsupportedOperationException())

    override suspend fun clearLocalSession() {
        clearCalls += 1
    }
}

private class RecordingStockRepository : StockRepository {
    var clearCalls: Int = 0
        private set

    override suspend fun loadInventory(
        storeId: StoreId,
        query: String?,
        afterCursor: String?
    ): Result<StockInventoryPage> = Result.failure(UnsupportedOperationException())

    override suspend fun loadPosition(storeId: StoreId, variantId: String): Result<StockPosition> =
        Result.failure(UnsupportedOperationException())

    override suspend fun clearLocalSession() {
        clearCalls += 1
    }
}
