package ru.oneklass.products.core.common.session

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole

class SessionCleanupTest {

    @Test
    fun `when session cleanups run then every cleaner receives previous scope in order`() = runTest {
        val previous = AccessScope(
            userId = UserId("buyer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = StoreId("store-1"),
            allowedStoreIds = setOf(StoreId("store-1")),
            generation = SessionGeneration(2L)
        )
        val invoked = mutableListOf<Pair<String, AccessScope?>>()

        runAllSessionCleanups(
            cleaners = listOf(
                SessionCleanup { scope -> invoked += "catalog" to scope },
                SessionCleanup { scope -> invoked += "cart" to scope }
            ),
            previousScope = previous
        )

        assertEquals(listOf("catalog" to previous, "cart" to previous), invoked)
    }

    @Test
    fun `when coroutine is cancelled before cleanups then cancellation propagates`() = runTest {
        val cancelledJob = Job().apply { cancel(CancellationException("cancelled")) }
        var called = false

        val caughtCancellation = try {
            withContext(cancelledJob) {
                runAllSessionCleanups(
                    cleaners = listOf(SessionCleanup { called = true }),
                    previousScope = null
                )
            }
            false
        } catch (_: CancellationException) {
            true
        }

        assertTrue(caughtCancellation)
        assertEquals(false, called)
    }
}
