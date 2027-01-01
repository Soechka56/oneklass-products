package ru.oneklass.products.core.common.session

import java.io.IOException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole

class CustomerRequestTest {
    private val customer = AccessScope(
        UserId("buyer"),
        UserRole.CUSTOMER,
        StoreId("a"),
        generation = SessionGeneration.INITIAL
    )
    private val session = object : SessionReader {
        override val access = MutableStateFlow<AccessScope?>(customer)
    }

    @Test
    fun `when the scope is unchanged then the result and transport error are preserved`() = runTest {
        val error = IOException()
        val value = session.runForCustomer(customer.copy()) { Result.success("ok") }
        val failure = session.runForCustomer<String>(customer) { Result.failure(error) }

        assertEquals("ok", value.getOrThrow())
        assertSame(error, failure.exceptionOrNull())
    }

    @Test
    fun `when an action is queued before sign out or a role change then no request starts`() = runTest {
        val employee = customer.switchAccount(UserId("employee"), UserRole.EMPLOYEE, null)
        session.access.value = null
        val loggedOut = session.runForCustomer<Unit>(customer) { error("Logged out") }
        session.access.value = employee
        val stale = session.runForCustomer<Unit>(customer) { error("Stale action") }
        val denied = session.runForCustomer<Unit>(employee) { error("Employee") }

        for (result in listOf(loggedOut, stale, denied)) {
            assertTrue(result.exceptionOrNull() is SecurityException)
        }
    }

    @Test
    fun `when buyer signs back in while awaiting success then previous data is discarded`() = runTest {
        val reply = CompletableDeferred<String>()
        val pending = async(start = CoroutineStart.UNDISPATCHED) {
            session.runForCustomer(customer) { Result.success(reply.await()) }
        }

        session.access.value = null
        session.access.value = customer.switchAccount(customer.userId, customer.role, customer.activeStoreId)
        reply.complete("old")
        pending.join()

        assertTrue(pending.isCancelled)
    }

    @Test
    fun `when buyer changes stores and returns then an old failure cannot reach the new screen`() = runTest {
        val pending = async {
            session.runForCustomer<Unit>(customer) {
                session.access.value = customer.switchStore(StoreId("b")).switchStore(StoreId("a"))
                Result.failure(IOException())
            }
        }
        pending.join()

        assertTrue(pending.isCancelled)
    }

    @Test
    fun `when a collaborator returns cancellation as a failure then its cause escapes`() = runTest {
        val cause = CancellationException("left")
        val pending = async { session.runForCustomer<Unit>(customer) { Result.failure(cause) } }
        var completion: Throwable? = null
        pending.invokeOnCompletion { completion = it }
        pending.join()

        assertSame(cause, completion)
    }

    @Test
    fun `when a cancelled caller still executes then the request is skipped`() = runTest {
        var started = false
        val pending = async {
            cancel()
            session.runForCustomer(customer) {
                started = true
                Result.success(Unit)
            }
        }
        pending.join()

        assertTrue(pending.isCancelled)
        assertFalse(started)
    }
}
