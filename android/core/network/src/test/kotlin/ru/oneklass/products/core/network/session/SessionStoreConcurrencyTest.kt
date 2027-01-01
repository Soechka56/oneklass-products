package ru.oneklass.products.core.network.session

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.core.network.model.SaleorAccessibleChannel
import ru.oneklass.products.core.network.model.SaleorAuthTokens
import ru.oneklass.products.core.network.model.SaleorLoginResult
import ru.oneklass.products.core.network.model.SaleorRefreshResult
import ru.oneklass.products.core.network.model.SaleorServerUser

class SessionStoreConcurrencyTest {

    @Test
    fun `when multiple callers refresh concurrently then only one tokenRefresh network request executes`() = runTest {
        val buyer = SaleorServerUser(userId = UserId("buyer-1"), isStaff = false, isActive = true)
        val refreshCalls = AtomicInteger(0)
        val gate = CompletableDeferred<SaleorResult<SaleorRefreshResult>>()
        val holder = SessionTokenHolder()

        val store = SessionStoreImpl(
            authApi = StubSaleorAuthApi(
                onLogin = { _, _ ->
                    SaleorResult.Success(SaleorLoginResult(SaleorAuthTokens("tok-1", "ref-1"), buyer))
                },
                onRefresh = { refreshToken ->
                    assertEquals("ref-1", refreshToken)
                    refreshCalls.incrementAndGet()
                    gate.await()
                }
            ),
            tokenHolder = holder
        )
        assertTrue(store.login("a@b.test", "Pass!1") is SessionResult.Success)

        val callers = List(5) {
            async(start = CoroutineStart.UNDISPATCHED) {
                store.refreshAccessToken(failedAccessToken = "tok-1")
            }
        }
        assertEquals(1, refreshCalls.get())

        gate.complete(SaleorResult.Success(SaleorRefreshResult("tok-2", buyer)))
        val results = callers.awaitAll()

        assertEquals(1, refreshCalls.get())
        results.forEach { result ->
            assertEquals(SessionResult.Success("tok-2"), result)
        }
        assertEquals("tok-2", holder.accessToken())
    }

    @Test
    fun `when concurrent unauthorized operations use executeWithTokenRefresh then refresh runs once and retries`() =
        runTest {
            val buyer = SaleorServerUser(userId = UserId("buyer-2"), isStaff = false, isActive = true)
            val refreshCalls = AtomicInteger(0)
            val gate = CompletableDeferred<SaleorResult<SaleorRefreshResult>>()
            val holder = SessionTokenHolder()

            val store = SessionStoreImpl(
                authApi = StubSaleorAuthApi(
                    onLogin = { _, _ ->
                        SaleorResult.Success(SaleorLoginResult(SaleorAuthTokens("expired-tok", "ref-2"), buyer))
                    },
                    onRefresh = {
                        refreshCalls.incrementAndGet()
                        gate.await()
                    }
                ),
                tokenHolder = holder
            )
            assertTrue(store.login("a@b.test", "Pass!1") is SessionResult.Success)

            val jobs = List(4) { index ->
                async(start = CoroutineStart.UNDISPATCHED) {
                    store.executeWithTokenRefresh {
                        if (holder.accessToken() == "fresh-tok") {
                            SaleorResult.Success("ok-$index")
                        } else {
                            SaleorResult.Failure(SaleorNetworkError.Unauthorized("ExpiredSignatureError"))
                        }
                    }
                }
            }
            assertEquals(1, refreshCalls.get())

            gate.complete(SaleorResult.Success(SaleorRefreshResult("fresh-tok", buyer)))
            val outcomes = jobs.awaitAll()

            assertEquals(1, refreshCalls.get())
            assertEquals(List(4) { SaleorResult.Success("ok-$it") }, outcomes)
        }

    @Test
    fun `when two logins overlap then earlier late login cannot overwrite newer account`() = runTest {
        val buyerA = SaleorServerUser(userId = UserId("buyer-a"), isStaff = false, isActive = true)
        val buyerB = SaleorServerUser(userId = UserId("buyer-b"), isStaff = false, isActive = true)
        val firstGate = CompletableDeferred<SaleorResult<SaleorLoginResult>>()
        val holder = SessionTokenHolder()

        val store = SessionStoreImpl(
            authApi = StubSaleorAuthApi(
                onLogin = { email, _ ->
                    if (email == "a@b.test") {
                        firstGate.await()
                    } else {
                        SaleorResult.Success(SaleorLoginResult(SaleorAuthTokens("tok-b", "ref-b"), buyerB))
                    }
                }
            ),
            tokenHolder = holder
        )

        val slowLoginA = async(start = CoroutineStart.UNDISPATCHED) { store.login("a@b.test", "p") }
        val fastLoginB = store.login("b@b.test", "p")
        assertEquals(UserId("buyer-b"), (fastLoginB as SessionResult.Success).value.userId)

        firstGate.complete(SaleorResult.Success(SaleorLoginResult(SaleorAuthTokens("tok-a", "ref-a"), buyerA)))
        assertEquals(SessionResult.Failure(SessionError.SessionChanged), slowLoginA.await())

        assertEquals(UserId("buyer-b"), store.access.value?.userId)
        assertEquals("tok-b", holder.accessToken())
    }

    @Test
    fun `when staff permissions narrow on refresh then revoked active store is dropped and generation increments`() =
        runTest {
            val initialStaff = SaleorServerUser(
                userId = UserId("staff-1"),
                isStaff = true,
                isActive = true,
                permissions = setOf(SaleorServerUser.PERMISSION_MANAGE_ORDERS),
                accessibleChannels = listOf(
                    SaleorAccessibleChannel("default-channel", "Default", "USD"),
                    SaleorAccessibleChannel("channel-pln", "PL", "PLN")
                )
            )
            val narrowedStaff = initialStaff.copy(
                accessibleChannels = listOf(SaleorAccessibleChannel("channel-pln", "PL", "PLN"))
            )
            val store = SessionStoreImpl(
                authApi = StubSaleorAuthApi(
                    onLogin = { _, _ ->
                        SaleorResult.Success(SaleorLoginResult(SaleorAuthTokens("t1", "r1"), initialStaff))
                    },
                    onRefresh = {
                        SaleorResult.Success(SaleorRefreshResult("t2", narrowedStaff))
                    }
                ),
                tokenHolder = SessionTokenHolder()
            )

            val initialScope = (
                store.login(
                    "staff@example.test",
                    "p",
                    preferredStoreId = StoreId("default-channel")
                ) as SessionResult.Success
                ).value
            assertEquals(StoreId("default-channel"), initialScope.activeStoreId)

            assertEquals(SessionResult.Success("t2"), store.refreshAccessToken("t1"))
            val updatedScope = store.access.value!!
            assertFalse(store.isCurrent(initialScope))
            assertTrue(updatedScope.generation > initialScope.generation)
            assertEquals(setOf(StoreId("channel-pln")), updatedScope.allowedStoreIds)
            assertEquals(StoreId("channel-pln"), updatedScope.activeStoreId)
        }
}
