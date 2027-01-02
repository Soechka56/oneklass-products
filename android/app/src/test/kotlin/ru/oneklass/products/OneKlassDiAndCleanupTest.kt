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
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetCatalogProductsUseCase
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetProductDetailsUseCase
import ru.oneklass.products.feature.catalog.api.navigation.CatalogNavKey
import ru.oneklass.products.feature.catalog.impl.di.catalogDataModule
import ru.oneklass.products.feature.catalog.impl.di.catalogDomainModule
import ru.oneklass.products.feature.catalog.impl.di.catalogPresentationModule
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogBrowseViewModel
import ru.oneklass.products.feature.catalog.impl.presentation.product.ProductDetailsViewModel
import ru.oneklass.products.feature.orders.api.navigation.OrdersNavKey
import ru.oneklass.products.feature.picking.api.navigation.PickingNavKey
import ru.oneklass.products.feature.stock.api.navigation.StockNavKey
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
    fun `when app Koin modules load then session cart checkout and catalog bindings resolve cleanly`() {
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
                catalogPresentationModule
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
            val config = koin.get<SaleorNetworkConfig>()
            val client = koin.get<SaleorGraphQlClient>()
            val authApi = koin.get<SaleorAuthApi>()
            val tokenHolder = koin.get<SessionTokenHolder>()
            val tokenProvider = koin.get<SaleorTokenProvider>()
            val sessionStore = koin.get<SessionStore>()
            val sessionReader = koin.get<SessionReader>()
            val cartRepository = koin.get<CartRepository>()
            val cartReader = koin.get<CartReader>()
            val cartActions = koin.get<CartActions>()
            val setCartQuantity = koin.get<SetCartQuantityUseCase>()
            val clearCart = koin.get<ClearCartUseCase>()
            val checkoutRepository = koin.get<CheckoutRepository>()
            val catalogRepository = koin.get<CatalogRepository>()
            val productDetailsRepository = koin.get<ProductDetailsRepository>()
            val getCatalogProducts = koin.get<GetCatalogProductsUseCase>()
            val getProductDetails = koin.get<GetProductDetailsUseCase>()
            val analytics = koin.get<AnalyticsTracker>()
            val cleanups = koin.getAll<SessionCleanup>()

            assertTrue(config.endpointUrl.startsWith("https://"))
            assertSame(tokenHolder, tokenProvider)
            assertSame(sessionStore, sessionReader)
            assertSame(cartRepository, cartReader)
            assertSame(cartRepository, cartActions)
            assertNotNull(authApi)
            assertNotNull(setCartQuantity)
            assertNotNull(clearCart)
            assertNotNull(checkoutRepository)
            assertNotNull(catalogRepository)
            assertNotNull(productDetailsRepository)
            assertNotNull(getCatalogProducts)
            assertNotNull(getProductDetails)
            assertNotNull(analytics)
            assertEquals(1, cleanups.size)
            client.close()
        } finally {
            app.close()
        }
    }

    @Test
    fun `when ViewModels resolve from app Koin graph then session checkout and catalog models instantiate`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val trackedScreens = mutableListOf<String>()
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
            val koin = app.koin
            val sessionVm = registerInStore("session") { koin.get<AppSessionViewModel>() }
            val cartVm = registerInStore("cart") { koin.get<CartViewModel>() }
            val checkoutVm = registerInStore("checkout") { koin.get<CheckoutViewModel>() }
            val catalogVm = registerInStore("catalog") { koin.get<CatalogBrowseViewModel>() }
            val productVm = registerInStore("product") {
                koin.get<ProductDetailsViewModel> { parametersOf("UHJvZHVjdDox") }
            }

            assertNotNull(sessionVm)
            assertNotNull(cartVm)
            assertNotNull(checkoutVm)
            assertNotNull(catalogVm)
            assertNotNull(productVm)
            assertTrue("cart_basket" in trackedScreens)
            assertTrue("cart_checkout" in trackedScreens)
            assertTrue("catalog_browse" in trackedScreens)
            assertTrue("product_details" in trackedScreens)
        } finally {
            viewModelStore.clear()
            app.close()
        }
    }

    @Test
    fun `when user logs out or switches account then SessionCleanup clears cart and previous cache`() = runTest {
        val cacheStore = RecordingCatalogCacheStore()
        val checkoutIdStore = InMemoryCheckoutIdStore()
        val tokenStorage = InMemorySessionTokenStorage()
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
