package ru.oneklass.products

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.core.network.model.SaleorServerUser
import ru.oneklass.products.core.network.session.SessionError
import ru.oneklass.products.core.network.session.SessionResult
import ru.oneklass.products.core.network.session.SessionState
import ru.oneklass.products.core.network.session.SessionStore
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot
import ru.oneklass.products.feature.cart.api.domain.repository.CartQuantity
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository

@OptIn(ExperimentalCoroutinesApi::class)
class AppSessionViewModelTest {
    private val storeA = StoreId("default-channel")
    private val buyerA = AccessScope(
        userId = UserId("buyer-a"),
        role = UserRole.CUSTOMER,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration(1L)
    )
    private val buyerB = AccessScope(
        userId = UserId("buyer-b"),
        role = UserRole.CUSTOMER,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration(3L)
    )
    private val employee = AccessScope(
        userId = UserId("picker-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration(1L)
    )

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
    fun `when guest launches app then restore finishes without error and cart sync is skipped`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val session = FakeSessionStore(restoreHandler = { SessionResult.Success(null) })
        val cart = FakeCartRepository()

        val model = createViewModel(session, cart, dispatcher)
        assertTrue(model.isRestoring.value)

        advanceUntilIdle()

        assertEquals(1, session.restoreCalls)
        assertFalse(model.isRestoring.value)
        assertNull(model.access.value)
        assertNull(model.sessionError.value)
        assertEquals(0, cart.syncCalls)
    }

    @Test
    fun `when customer session restores with active store then access is emitted and cart sync runs`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val session = FakeSessionStore(
            restoreHandler = {
                setAuthenticated(buyerA)
                SessionResult.Success(buyerA)
            }
        )
        val cart = FakeCartRepository(currentAccess = { session.access.value })

        val model = createViewModel(session, cart, dispatcher)
        advanceUntilIdle()

        assertFalse(model.isRestoring.value)
        assertEquals(buyerA, model.access.value)
        assertNull(model.sessionError.value)
        assertEquals(1, cart.syncCalls)
        assertEquals(listOf(buyerA.userId), cart.syncedUsers)
    }

    @Test
    fun `when customer session restores without active store then cart sync is skipped`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val buyerWithoutStore = buyerA.copy(activeStoreId = null, allowedStoreIds = emptySet())
        val session = FakeSessionStore(
            restoreHandler = {
                setAuthenticated(buyerWithoutStore)
                SessionResult.Success(buyerWithoutStore)
            }
        )
        val cart = FakeCartRepository()

        val model = createViewModel(session, cart, dispatcher)
        advanceUntilIdle()

        assertFalse(model.isRestoring.value)
        assertEquals(buyerWithoutStore, model.access.value)
        assertEquals(0, cart.syncCalls)
    }

    @Test
    fun `when employee session restores then access is emitted and cart sync is not called`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val session = FakeSessionStore(
            restoreHandler = {
                setAuthenticated(employee)
                SessionResult.Success(employee)
            }
        )
        val cart = FakeCartRepository()

        val model = createViewModel(session, cart, dispatcher)
        advanceUntilIdle()

        assertFalse(model.isRestoring.value)
        assertEquals(employee, model.access.value)
        assertNull(model.sessionError.value)
        assertEquals(0, cart.syncCalls)
    }

    @Test
    fun `when logout runs concurrently then duplicate calls are ignored and flag resets`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val logoutGate = CompletableDeferred<Unit>()
        val session = FakeSessionStore(
            restoreHandler = {
                setAuthenticated(buyerA)
                SessionResult.Success(buyerA)
            },
            logoutHandler = {
                logoutGate.await()
                clearAuthenticated()
                SessionResult.Success(Unit)
            }
        )
        val cart = FakeCartRepository()

        val model = createViewModel(session, cart, dispatcher)
        advanceUntilIdle()
        assertFalse(model.isSigningOut.value)
        assertEquals(1, cart.syncCalls)

        model.logout()
        model.logout()
        model.logout()

        assertTrue(model.isSigningOut.value)
        runCurrent()
        assertEquals(1, session.logoutCalls)
        assertTrue(model.isSigningOut.value)

        logoutGate.complete(Unit)
        advanceUntilIdle()

        assertFalse(model.isSigningOut.value)
        assertNull(model.access.value)
        assertNull(model.sessionError.value)
        assertEquals(1, session.logoutCalls)
        assertEquals(1, cart.syncCalls)
    }

    @Test
    fun `when customer switches from buyer A to buyer B then generation advances and cart syncs again`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val session = FakeSessionStore(
            restoreHandler = {
                setAuthenticated(buyerA)
                SessionResult.Success(buyerA)
            }
        )
        val cart = FakeCartRepository(currentAccess = { session.access.value })

        val model = createViewModel(session, cart, dispatcher)
        advanceUntilIdle()
        assertEquals(listOf(buyerA.userId), cart.syncedUsers)

        model.logout()
        advanceUntilIdle()
        assertNull(model.access.value)
        assertEquals(listOf(buyerA.userId), cart.syncedUsers)

        session.setAuthenticated(buyerB)
        advanceUntilIdle()

        assertEquals(buyerB, model.access.value)
        assertTrue(buyerB.generation > buyerA.generation)
        assertEquals(listOf(buyerA.userId, buyerB.userId), cart.syncedUsers)
    }

    @Test
    fun `when restore or logout fails then error is exposed without blocking local cleanup and clears on login`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val restoreError = SessionError.Network(SaleorNetworkError.NetworkUnavailable)
            val logoutError = SessionError.Network(SaleorNetworkError.Timeout)
            val session = FakeSessionStore(
                restoreHandler = { SessionResult.Failure(restoreError) },
                logoutHandler = {
                    clearAuthenticated()
                    SessionResult.Failure(logoutError)
                }
            )
            val cart = FakeCartRepository()

            val model = createViewModel(session, cart, dispatcher)
            advanceUntilIdle()

            assertFalse(model.isRestoring.value)
            assertNull(model.access.value)
            assertEquals(restoreError, model.sessionError.value)
            assertEquals(0, cart.syncCalls)

            session.setAuthenticated(buyerA)
            advanceUntilIdle()
            assertNull(model.sessionError.value)
            assertEquals(1, cart.syncCalls)

            model.logout()
            advanceUntilIdle()
            assertFalse(model.isSigningOut.value)
            assertNull(model.access.value)
            assertEquals(logoutError, model.sessionError.value)
            assertEquals(1, cart.syncCalls)
        }

    @Test
    fun `when session generation or role changes then session ViewModelStore clears and isolates models`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val session = FakeSessionStore(restoreHandler = { SessionResult.Success(null) })
        val cart = FakeCartRepository()

        val model = createViewModel(session, cart, dispatcher)
        advanceUntilIdle()

        val guestStore = model.viewModelStoreFor(null, null)
        assertSame(guestStore, model.viewModelStoreFor(null, null))

        var clearedGuestVm = false
        val probeFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = object : ViewModel() {
                override fun onCleared() {
                    clearedGuestVm = true
                }
            } as T
        }
        ViewModelProvider(guestStore, probeFactory)["guest_probe", ViewModel::class.java]

        val buyerStore = model.viewModelStoreFor(buyerA.generation, buyerA.role)
        assertTrue(clearedGuestVm)
        assertNotSame(guestStore, buyerStore)
        assertSame(buyerStore, model.viewModelStoreFor(buyerA.generation, buyerA.role))

        val employeeStore = model.viewModelStoreFor(employee.generation, employee.role)
        assertNotSame(buyerStore, employeeStore)
    }

    private fun createViewModel(
        session: SessionStore,
        cart: CartRepository,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher
    ): AppSessionViewModel {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                AppSessionViewModel(session = session, cart = cart, ioDispatcher = dispatcher) as T
        }
        return ViewModelProvider(viewModelStore, factory)[AppSessionViewModel::class.java]
    }
}

private class FakeSessionStore(
    private val restoreHandler: suspend FakeSessionStore.() -> SessionResult<AccessScope?> = {
        SessionResult.Success(null)
    },
    private val logoutHandler: suspend FakeSessionStore.() -> SessionResult<Unit> = {
        clearAuthenticated()
        SessionResult.Success(Unit)
    }
) : SessionStore {
    private val mutableState = MutableStateFlow<SessionState>(SessionState.Unauthenticated)
    private val mutableAccess = MutableStateFlow<AccessScope?>(null)

    var restoreCalls: Int = 0
        private set
    var logoutCalls: Int = 0
        private set

    override val state: StateFlow<SessionState> = mutableState.asStateFlow()
    override val access: StateFlow<AccessScope?> = mutableAccess.asStateFlow()
    override val isPersistentStorageEnabled: Boolean = false

    fun setAuthenticated(scope: AccessScope) {
        val user = SaleorServerUser(
            userId = scope.userId,
            isStaff = scope.role == UserRole.EMPLOYEE,
            isActive = true
        )
        mutableState.value = SessionState.Authenticated(scope = scope, serverUser = user)
        mutableAccess.value = scope
    }

    fun clearAuthenticated() {
        mutableState.value = SessionState.Unauthenticated
        mutableAccess.value = null
    }

    override suspend fun login(
        email: String,
        password: String,
        preferredStoreId: StoreId?
    ): SessionResult<AccessScope> = SessionResult.Failure(SessionError.Unauthorized())

    override suspend fun restoreSession(): SessionResult<AccessScope?> {
        restoreCalls += 1
        return restoreHandler()
    }

    override suspend fun refreshAccessToken(failedAccessToken: String?): SessionResult<String> =
        SessionResult.Failure(SessionError.NoActiveSession)

    override suspend fun switchStore(storeId: StoreId): SessionResult<AccessScope> =
        SessionResult.Failure(SessionError.NoActiveSession)

    override suspend fun logout(revokeServerSessions: Boolean): SessionResult<Unit> {
        logoutCalls += 1
        return logoutHandler()
    }

    override suspend fun <T> executeWithTokenRefresh(operation: suspend () -> SaleorResult<T>): SaleorResult<T> =
        operation()
}

private class FakeCartRepository(private val currentAccess: () -> AccessScope? = { null }) : CartRepository {
    private val mutableCart = MutableStateFlow(CartSnapshot.EMPTY)

    var syncCalls: Int = 0
        private set
    val syncedUsers: MutableList<UserId> = mutableListOf()

    override val cart: StateFlow<CartSnapshot> = mutableCart.asStateFlow()

    override suspend fun sync(): Result<CartSnapshot> {
        syncCalls += 1
        currentAccess()?.userId?.let(syncedUsers::add)
        return Result.success(CartSnapshot.EMPTY)
    }

    override suspend fun clearLocalSession() {
        mutableCart.value = CartSnapshot.EMPTY
    }

    override suspend fun setQuantity(target: CartQuantity): Result<CartQuantity> = Result.success(target)
}
