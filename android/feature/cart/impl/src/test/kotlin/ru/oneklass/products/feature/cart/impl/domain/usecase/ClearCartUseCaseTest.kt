package ru.oneklass.products.feature.cart.impl.domain.usecase

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot
import ru.oneklass.products.feature.cart.api.domain.repository.CartQuantity
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository

class ClearCartUseCaseTest {
    private val store = StoreId("store-a")
    private val buyer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )
    private val session = object : SessionReader {
        override val access = MutableStateFlow<AccessScope?>(buyer)
    }

    private fun fakeRepo(onClear: suspend () -> Result<CartSnapshot>): CartRepository = object : CartRepository {
        private val flow = MutableStateFlow(CartSnapshot.EMPTY)
        override val cart: StateFlow<CartSnapshot> = flow.asStateFlow()

        override suspend fun sync(): Result<CartSnapshot> = Result.success(flow.value)

        override suspend fun setQuantity(target: CartQuantity): Result<CartQuantity> = Result.success(target)

        override suspend fun clearCart(): Result<CartSnapshot> = onClear()

        override suspend fun clearLocalSession() {
            flow.value = CartSnapshot.EMPTY
        }
    }

    @Test
    fun `when customer clears cart then repository clearCart result is returned`() = runTest {
        val emptySnapshot = CartSnapshot.EMPTY.copy(scope = CartScopeKey(buyer.userId, store, "default-channel"))
        val clearCart = ClearCartUseCaseImpl(session, fakeRepo { Result.success(emptySnapshot) })

        val result = clearCart(buyer).getOrThrow()

        assertEquals(emptySnapshot, result)
    }

    @Test
    fun `when no store is selected or employee acts then cart is not cleared`() = runTest {
        val clearCart = ClearCartUseCaseImpl(session, fakeRepo { error("Unexpected clearCart call") })

        val noStore = buyer.copy(activeStoreId = null)
        session.access.value = noStore
        assertTrue(clearCart(noStore).exceptionOrNull() is IllegalStateException)

        val staff = buyer.switchAccount(UserId("staff"), UserRole.EMPLOYEE, store, setOf(store))
        session.access.value = staff
        assertTrue(clearCart(staff).exceptionOrNull() is SecurityException)
    }

    @Test
    fun `when session changes before clear completes then stale confirmation is discarded`() = runTest {
        val clearCart = ClearCartUseCaseImpl(
            session = session,
            cart = fakeRepo {
                session.access.value = buyer.switchStore(StoreId("store-b"))
                Result.success(CartSnapshot.EMPTY)
            }
        )

        val pending = async { clearCart(buyer) }
        pending.join()

        assertTrue(pending.isCancelled)
    }

    @Test
    fun `when clear taps overlap then duplicate clear is rejected until completion while fresh session can act`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            var calls = 0
            val clearCart = ClearCartUseCaseImpl(
                session = session,
                cart = fakeRepo {
                    calls++
                    if (calls == 1) gate.await()
                    Result.success(CartSnapshot.EMPTY)
                }
            )

            val first = async(start = CoroutineStart.UNDISPATCHED) { clearCart(buyer) }
            assertTrue(clearCart(buyer.copy()).exceptionOrNull() is CartUpdateInProgress)
            assertEquals(1, calls)

            val fresh = buyer.switchAccount(buyer.userId, buyer.role, store, setOf(store))
            session.access.value = fresh
            assertEquals(CartSnapshot.EMPTY, clearCart(fresh).getOrThrow())
            assertEquals(2, calls)

            gate.complete(Unit)
            first.cancelAndJoin()
        }

    @Test
    fun `when clear fails or cancels then no implicit retry runs and next explicit clear is allowed`() = runTest {
        var calls = 0
        val failure = IOException("offline")
        val clearCart = ClearCartUseCaseImpl(
            session = session,
            cart = fakeRepo {
                when (++calls) {
                    1 -> awaitCancellation()
                    2 -> Result.failure(failure)
                    else -> Result.success(CartSnapshot.EMPTY)
                }
            }
        )

        val first = async(start = CoroutineStart.UNDISPATCHED) { clearCart(buyer) }
        first.cancelAndJoin()

        assertSame(failure, clearCart(buyer).exceptionOrNull())
        assertEquals(2, calls)
        assertEquals(CartSnapshot.EMPTY, clearCart(buyer).getOrThrow())
        assertEquals(3, calls)
    }
}
