package ru.oneklass.products.feature.cart.impl.domain.usecase

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.repository.CartQuantity

class SetCartQuantityUseCaseTest {
    private val store = StoreId("a")
    private val buyer = AccessScope(UserId("buyer"), UserRole.CUSTOMER, store, generation = SessionGeneration.INITIAL)
    private val session = object : SessionReader {
        override val access = MutableStateFlow<AccessScope?>(buyer)
    }
    private val target = CartQuantity("milk", 3)

    @Test
    fun `when the store confirms less then the confirmed quantity is returned`() = runTest {
        val update = SetCartQuantityUseCaseImpl(session) { request ->
            assertEquals(target, request)
            Result.success(request.copy(quantity = 1))
        }

        assertEquals(CartQuantity("milk", 1), update(buyer, target).getOrThrow())
    }

    @Test
    fun `when removing an item then send an absolute zero once`() = runTest {
        val calls = mutableListOf<CartQuantity>()
        val update = SetCartQuantityUseCaseImpl(session) {
            calls.add(it)
            Result.success(it)
        }
        val remove = target.copy(quantity = 0)

        assertEquals(remove, update(buyer, remove).getOrThrow())
        assertEquals(listOf(remove), calls)
    }

    @Test
    fun `when the store returns a different variant then reject the response`() = runTest {
        val update = SetCartQuantityUseCaseImpl(session) { Result.success(it.copy(variantId = "bread")) }

        assertTrue(update(buyer, target).exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun `when no store is selected or an employee acts then the basket is untouched`() = runTest {
        val update = SetCartQuantityUseCaseImpl(session) { error("Unexpected cart write") }
        val noStore = buyer.copy(activeStoreId = null)
        session.access.value = noStore
        assertTrue(update(noStore, target).exceptionOrNull() is IllegalStateException)

        val staff = buyer.switchAccount(UserId("staff"), UserRole.EMPLOYEE, store, setOf(store))
        session.access.value = staff
        assertTrue(update(staff, target).exceptionOrNull() is SecurityException)
    }

    @Test
    fun `when a store changes before confirmation then the receipt is discarded`() = runTest {
        val update = SetCartQuantityUseCaseImpl(session) {
            session.access.value = buyer.switchStore(StoreId("other"))
            Result.success(it)
        }

        val pending = async { update(buyer, target) }
        pending.join()

        assertTrue(pending.isCancelled)
    }

    @Test
    fun `when the write outcome is unknown then there is no implicit retry`() = runTest {
        var calls = 0
        val error = IOException()
        val update = SetCartQuantityUseCaseImpl(session) {
            calls++
            Result.failure(error)
        }

        assertSame(error, update(buyer, target).exceptionOrNull())
        assertEquals(1, calls)
    }

    @Test
    fun `when taps overlap then only one write for the variant is sent until confirmation`() = runTest {
        val release = CompletableDeferred<Unit>()
        val sent = mutableListOf<CartQuantity>()
        val update = SetCartQuantityUseCaseImpl(session) {
            sent.add(it)
            release.await()
            Result.success(it)
        }
        val first = async(start = CoroutineStart.UNDISPATCHED) { update(buyer, target) }
        val remove = target.copy(quantity = 0)

        assertTrue(update(buyer.copy(), target).exceptionOrNull() is CartUpdateInProgress)
        assertTrue(update(buyer, remove).exceptionOrNull() is CartUpdateInProgress)
        assertEquals(listOf(target), sent)
        release.complete(Unit)
        assertEquals(target, first.await().getOrThrow())

        assertEquals(remove, update(buyer, remove).getOrThrow())
        assertEquals(listOf(target, remove), sent)
    }

    @Test
    fun `when one variant is pending then another variant can finish independently`() = runTest {
        val other = CartQuantity("bread", 1)
        val update = SetCartQuantityUseCaseImpl(session) {
            if (it == target) awaitCancellation()
            Result.success(it)
        }
        val first = async(start = CoroutineStart.UNDISPATCHED) { update(buyer, target) }

        assertEquals(other, update(buyer, other).getOrThrow())
        first.cancelAndJoin()
    }

    @Test
    fun `when the previous session still has an outstanding write then a fresh session can act`() = runTest {
        var count = 0
        val update = SetCartQuantityUseCaseImpl(session) {
            count++
            if (count == 1) awaitCancellation()
            Result.success(it)
        }
        val old = async(start = CoroutineStart.UNDISPATCHED) { update(buyer, target) }
        val fresh = buyer.switchAccount(buyer.userId, buyer.role, store)
        session.access.value = fresh

        assertEquals(target, update(fresh, target).getOrThrow())
        old.cancelAndJoin()
        assertEquals(2, count)
    }

    @Test
    fun `when a write is cancelled or fails then the next explicit action is permitted`() = runTest {
        var calls = 0
        val failed = IOException()
        val update = SetCartQuantityUseCaseImpl(session) {
            when (++calls) {
                1 -> awaitCancellation()
                2 -> Result.failure(failed)
                else -> Result.success(it)
            }
        }
        val first = async(start = CoroutineStart.UNDISPATCHED) { update(buyer, target) }
        first.cancelAndJoin()

        assertSame(failed, update(buyer, target).exceptionOrNull())
        assertEquals(target, update(buyer, target).getOrThrow())
        assertEquals(3, calls)
    }
}
