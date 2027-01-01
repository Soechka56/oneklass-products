package ru.oneklass.products.core.network.session

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionCleanup
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.api.createSaleorAuthApi
import ru.oneklass.products.core.network.client.SaleorNetworkConfig
import ru.oneklass.products.core.network.client.TEST_ENDPOINT_URL
import ru.oneklass.products.core.network.client.createSaleorGraphQlClient
import ru.oneklass.products.core.network.client.jsonHeaders
import ru.oneklass.products.core.network.client.readJsonBody
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.core.network.model.SaleorAccessibleChannel
import ru.oneklass.products.core.network.model.SaleorAuthTokens
import ru.oneklass.products.core.network.model.SaleorLoginResult
import ru.oneklass.products.core.network.model.SaleorRefreshResult
import ru.oneklass.products.core.network.model.SaleorServerUser
import ru.oneklass.products.core.network.model.SaleorVerifyResult

class SessionStoreImplTest {

    @Test
    fun `when buyer logs in through Saleor API then state token holder and storage synchronize`() = runTest {
        val tokenHolder = SessionTokenHolder()
        val storage = InMemorySessionTokenStorage()
        var currentUserAuthHeader: String? = null

        val engine = MockEngine { request ->
            val body = request.readJsonBody()
            when (body["operationName"]?.jsonPrimitive?.content) {
                "SaleorTokenCreate" -> {
                    assertNull(request.headers[HttpHeaders.Authorization])
                    respond(content = buyerTokenCreateJson(), status = HttpStatusCode.OK, headers = jsonHeaders())
                }
                "SaleorCurrentUser" -> {
                    currentUserAuthHeader = request.headers[HttpHeaders.Authorization]
                    respond(content = buyerCurrentUserJson(), status = HttpStatusCode.OK, headers = jsonHeaders())
                }
                else -> error("Unexpected operation")
            }
        }

        createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine,
            tokenProvider = tokenHolder
        ).use { client ->
            val authApi = createSaleorAuthApi(client)
            val store = SessionStoreImpl(
                authApi = authApi,
                tokenHolder = tokenHolder,
                tokenStorage = storage
            )

            assertFalse(store.isPersistentStorageEnabled)
            assertEquals(SessionState.Unauthenticated, store.state.value)
            assertNull(store.access.value)

            val storeId = StoreId("default-channel")
            val scope = (
                store.login("buyer@example.test", "Pass!1234", preferredStoreId = storeId)
                    as SessionResult.Success
                ).value

            assertEquals(UserId("VXNlcjox"), scope.userId)
            assertEquals(UserRole.CUSTOMER, scope.role)
            assertEquals(storeId, scope.activeStoreId)
            assertEquals(scope, store.access.value)
            assertTrue(store.state.value is SessionState.Authenticated)
            assertEquals("access-buyer-1", tokenHolder.accessToken())
            assertEquals("access-buyer-1", storage.read()?.accessToken)

            assertTrue(authApi.currentUser() is SaleorResult.Success)
            assertEquals("Bearer access-buyer-1", currentUserAuthHeader)

            assertFalse(tokenHolder.toString().contains("access-buyer-1"))
            assertFalse(storage.read().toString().contains("access-buyer-1"))
            assertFalse(storage.read().toString().contains("refresh-buyer-1"))
        }
    }

    @Test
    fun `when staff logs in then employee role and allowed stores come strictly from server permissions`() = runTest {
        val staffUser = SaleorServerUser(
            userId = UserId("staff-1"),
            isStaff = true,
            isActive = true,
            permissions = setOf(SaleorServerUser.PERMISSION_MANAGE_ORDERS),
            accessibleChannels = listOf(
                SaleorAccessibleChannel("default-channel", "Default", "USD"),
                SaleorAccessibleChannel("channel-pln", "Poland", "PLN")
            ),
            permissionGroups = setOf("Store Pickers")
        )
        val authApi = StubSaleorAuthApi(
            onLogin = { _, _ ->
                SaleorResult.Success(SaleorLoginResult(SaleorAuthTokens("staff-tok", "staff-ref"), staffUser))
            }
        )
        val store = SessionStoreImpl(authApi = authApi, tokenHolder = SessionTokenHolder())

        val firstScope = (
            store.login(
                email = "staff@example.test",
                password = "Secret!",
                preferredStoreId = StoreId("unauthorized-store")
            ) as SessionResult.Success
            ).value

        assertEquals(UserRole.EMPLOYEE, firstScope.role)
        assertEquals(setOf(StoreId("default-channel"), StoreId("channel-pln")), firstScope.allowedStoreIds)
        assertNull("Unconfirmed store must not be selected for staff", firstScope.activeStoreId)

        val deniedSwitch = store.switchStore(StoreId("unauthorized-store"))
        assertEquals(SessionResult.Failure(SessionError.StoreNotAllowed(StoreId("unauthorized-store"))), deniedSwitch)
        assertEquals(firstScope, store.access.value)

        val allowedSwitch = (store.switchStore(StoreId("default-channel")) as SessionResult.Success).value
        assertEquals(StoreId("default-channel"), allowedSwitch.activeStoreId)
        assertTrue(allowedSwitch.generation > firstScope.generation)
        assertFalse(store.isCurrent(firstScope))
        assertTrue(store.isCurrent(allowedSwitch))

        val idempotentSwitch = (store.switchStore(StoreId("default-channel")) as SessionResult.Success).value
        assertEquals(allowedSwitch.generation, idempotentSwitch.generation)
    }

    @Test
    fun `when inactive user logs in then session remains unauthenticated without saving tokens`() = runTest {
        val inactive = SaleorServerUser(userId = UserId("inactive-1"), isStaff = true, isActive = false)
        val storage = InMemorySessionTokenStorage()
        val holder = SessionTokenHolder()
        val store = SessionStoreImpl(
            authApi = StubSaleorAuthApi(
                onLogin = { _, _ -> SaleorResult.Success(SaleorLoginResult(SaleorAuthTokens("bad-tok"), inactive)) }
            ),
            tokenHolder = holder,
            tokenStorage = storage
        )

        assertEquals(SessionResult.Failure(SessionError.InactiveAccount), store.login("a@b.test", "Pass1!"))
        assertEquals(SessionState.Unauthenticated, store.state.value)
        assertNull(holder.accessToken())
        assertNull(storage.read())
    }

    @Test
    fun `when same user logs in again or switches account then generation advances and caches clear`() = runTest {
        val buyerA = SaleorServerUser(userId = UserId("buyer-a"), isStaff = false, isActive = true)
        val buyerB = SaleorServerUser(userId = UserId("buyer-b"), isStaff = false, isActive = true)
        val cleanedScopes = mutableListOf<AccessScope?>()
        var nextUser = buyerA
        var tokenIndex = 0
        val store = SessionStoreImpl(
            authApi = StubSaleorAuthApi(
                onLogin = { _, _ ->
                    tokenIndex++
                    SaleorResult.Success(
                        SaleorLoginResult(SaleorAuthTokens("tok-$tokenIndex", "ref-$tokenIndex"), nextUser)
                    )
                }
            ),
            tokenHolder = SessionTokenHolder(),
            cleanups = listOf(SessionCleanup { cleanedScopes += it })
        )

        val scope1 = (store.login("a@b.test", "p", StoreId("s1")) as SessionResult.Success).value
        val scope2 = (store.login("a@b.test", "p", StoreId("s1")) as SessionResult.Success).value
        assertEquals(scope1.userId, scope2.userId)
        assertTrue(scope2.generation > scope1.generation)
        assertFalse(store.isCurrent(scope1))
        assertTrue(store.isCurrent(scope2))
        assertEquals(listOf<AccessScope?>(scope1), cleanedScopes)

        nextUser = buyerB
        val scope3 = (store.login("b@b.test", "p", StoreId("s2")) as SessionResult.Success).value
        assertEquals(UserId("buyer-b"), scope3.userId)
        assertTrue(scope3.generation > scope2.generation)
        assertEquals(listOf<AccessScope?>(scope1, scope2), cleanedScopes)

        assertEquals(SessionResult.Success(Unit), store.logout())
        assertEquals(SessionState.Unauthenticated, store.state.value)
        assertNull(store.access.value)
        assertEquals(listOf<AccessScope?>(scope1, scope2, scope3), cleanedScopes)
    }

    @Test
    fun `when logout happens during in-flight login or refresh then late response is discarded`() = runTest {
        val loginGate = CompletableDeferred<SaleorResult<SaleorLoginResult>>()
        val refreshGate = CompletableDeferred<SaleorResult<SaleorRefreshResult>>()
        val buyer = SaleorServerUser(userId = UserId("buyer-1"), isStaff = false, isActive = true)
        val holder = SessionTokenHolder()
        val storage = InMemorySessionTokenStorage()
        var loginCalls = 0

        val store = SessionStoreImpl(
            authApi = StubSaleorAuthApi(
                onLogin = { _, _ ->
                    loginCalls++
                    if (loginCalls == 1) {
                        loginGate.await()
                    } else {
                        SaleorResult.Success(SaleorLoginResult(SaleorAuthTokens("tok-1", "ref-1"), buyer))
                    }
                },
                onRefresh = { refreshGate.await() }
            ),
            tokenHolder = holder,
            tokenStorage = storage
        )

        val pendingLogin = async(start = CoroutineStart.UNDISPATCHED) { store.login("a@b.test", "p") }
        assertEquals(SessionResult.Success(Unit), store.logout())
        loginGate.complete(SaleorResult.Success(SaleorLoginResult(SaleorAuthTokens("stale-tok"), buyer)))
        assertEquals(SessionResult.Failure(SessionError.SessionChanged), pendingLogin.await())
        assertEquals(SessionState.Unauthenticated, store.state.value)
        assertNull(holder.accessToken())
        assertNull(storage.read())

        val activeScope = (store.login("a@b.test", "p") as SessionResult.Success).value
        assertEquals(activeScope, store.access.value)
        val pendingRefresh = async(start = CoroutineStart.UNDISPATCHED) { store.refreshAccessToken("tok-1") }
        assertEquals(SessionResult.Success(Unit), store.logout())
        refreshGate.complete(SaleorResult.Success(SaleorRefreshResult("late-refreshed-tok", buyer)))

        assertEquals(SessionResult.Failure(SessionError.SessionChanged), pendingRefresh.await())
        assertEquals(SessionState.Unauthenticated, store.state.value)
        assertNull(holder.accessToken())
        assertNull(storage.read())
    }

    @Test
    fun `when persistent storage holds tokens then restore verifies refreshes or preserves on network loss`() =
        runTest {
            val buyer = SaleorServerUser(userId = UserId("restored-1"), isStaff = false, isActive = true)
            val persistentStorage = FakePersistentTokenStorage(
                initial = StoredSessionTokens(
                    accessToken = "expired-tok",
                    refreshToken = "valid-ref",
                    activeStoreId = StoreId("store-a")
                )
            )
            var verifyResponse: SaleorResult<SaleorVerifyResult> =
                SaleorResult.Failure(SaleorNetworkError.NetworkUnavailable)
            var refreshResponse: SaleorResult<SaleorRefreshResult> =
                SaleorResult.Success(SaleorRefreshResult("new-tok", buyer))

            val holder = SessionTokenHolder()
            val store = SessionStoreImpl(
                authApi = StubSaleorAuthApi(
                    onVerify = { verifyResponse },
                    onRefresh = { refreshResponse }
                ),
                tokenHolder = holder,
                tokenStorage = persistentStorage
            )
            assertTrue(store.isPersistentStorageEnabled)

            val offline = store.restoreSession()
            assertEquals(SessionResult.Failure(SessionError.Network(SaleorNetworkError.NetworkUnavailable)), offline)
            assertEquals("expired-tok", persistentStorage.read()?.accessToken)

            verifyResponse = SaleorResult.Failure(SaleorNetworkError.Unauthorized("JWT_SIGNATURE_EXPIRED"))
            val restored = (store.restoreSession() as SessionResult.Success).value!!
            assertEquals(UserId("restored-1"), restored.userId)
            assertEquals(StoreId("store-a"), restored.activeStoreId)
            assertEquals("new-tok", holder.accessToken())
            assertEquals("new-tok", persistentStorage.read()?.accessToken)

            // При отзыве refresh-токена хранилище очищается, а сессия сбрасывается.
            refreshResponse = SaleorResult.Failure(SaleorNetworkError.Unauthorized("JWT_INVALID_TOKEN"))
            val revoked = store.refreshAccessToken("new-tok")
            assertEquals(SessionResult.Failure(SessionError.Unauthorized("JWT_INVALID_TOKEN")), revoked)
            assertEquals(SessionState.Unauthenticated, store.state.value)
            assertNull(holder.accessToken())
            assertNull(persistentStorage.read())
        }

    @Test
    fun `when server rejects refresh with transient error then session is preserved and cancellation propagates`() =
        runTest {
            val buyer = SaleorServerUser(userId = UserId("buyer-net"), isStaff = false, isActive = true)
            val holder = SessionTokenHolder()
            var refreshAction: suspend (String) -> SaleorResult<SaleorRefreshResult> = {
                SaleorResult.Failure(SaleorNetworkError.ServerError(503))
            }
            val store = SessionStoreImpl(
                authApi = StubSaleorAuthApi(
                    onLogin = { _, _ ->
                        SaleorResult.Success(SaleorLoginResult(SaleorAuthTokens("tok-1", "ref-1"), buyer))
                    },
                    onRefresh = { refreshAction(it) }
                ),
                tokenHolder = holder
            )

            val scope = (store.login("a@b.test", "p") as SessionResult.Success).value
            val serverError = store.refreshAccessToken("tok-1")
            assertEquals(SessionResult.Failure(SessionError.Network(SaleorNetworkError.ServerError(503))), serverError)
            assertEquals(scope, store.access.value)
            assertEquals("tok-1", holder.accessToken())

            refreshAction = { throw CancellationException("caller cancelled") }
            val cancelled = try {
                store.refreshAccessToken("tok-1")
                false
            } catch (_: CancellationException) {
                true
            }
            assertTrue(cancelled)
            assertEquals(scope, store.access.value)
        }

    @Test
    fun `when network fails during login then network error is returned without changing session`() = runTest {
        val engine = MockEngine { throw IOException("socket closed") }
        createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine
        ).use { client ->
            val store = SessionStoreImpl(
                authApi = createSaleorAuthApi(client),
                tokenHolder = SessionTokenHolder()
            )
            val result = store.login("buyer@example.test", "Pass!123")
            assertEquals(SessionResult.Failure(SessionError.Network(SaleorNetworkError.NetworkUnavailable)), result)
            assertEquals(SessionState.Unauthenticated, store.state.value)
        }
    }
}
