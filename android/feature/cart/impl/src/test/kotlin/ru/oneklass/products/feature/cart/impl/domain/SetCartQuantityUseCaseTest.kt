package ru.oneklass.products.feature.cart.impl.domain

import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.CartQuantity

class SetCartQuantityUseCaseTest {
    private val store = StoreId("a")
    private val buyer = AccessScope(UserId("buyer"), UserRole.CUSTOMER, store, generation = SessionGeneration.INITIAL)
    private val session = object : SessionReader {
        override val access = MutableStateFlow<AccessScope?>(buyer)
    }
    private val target = CartQuantity("milk", 3)

    @Test
    fun `when the store confirms less then the confirmed quantity is returned`() = runTest {
        val update = SetCartQuantityUseCase(session) { request ->
            assertEquals(target, request)
            Result.success(request.copy(quantity = 1))
        }

        assertEquals(CartQuantity("milk", 1), update(buyer, target).getOrThrow())
    }

    @Test
    fun `when removing an item then send an absolute zero once`() = runTest {
        val calls = mutableListOf<CartQuantity>()
        val update = SetCartQuantityUseCase(session) {
            calls.add(it)
            Result.success(it)
        }
        val remove = target.copy(quantity = 0)

        assertEquals(remove, update(buyer, remove).getOrThrow())
        assertEquals(listOf(remove), calls)
    }

    @Test
    fun `when the store returns a different variant then reject the response`() = runTest {
        val update = SetCartQuantityUseCase(session) { Result.success(it.copy(variantId = "bread")) }

        assertTrue(update(buyer, target).exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun `when no store is selected or an employee acts then the basket is untouched`() = runTest {
        val update = SetCartQuantityUseCase(session) { error("Unexpected cart write") }
        val noStore = buyer.copy(activeStoreId = null)
        session.access.value = noStore
        assertTrue(update(noStore, target).exceptionOrNull() is IllegalStateException)

        val staff = buyer.switchAccount(UserId("staff"), UserRole.EMPLOYEE, store, setOf(store))
        session.access.value = staff
        assertTrue(update(staff, target).exceptionOrNull() is SecurityException)
    }

    @Test
    fun `when a store changes before confirmation then the receipt is discarded`() = runTest {
        val update = SetCartQuantityUseCase(session) {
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
        val update = SetCartQuantityUseCase(session) {
            calls++
            Result.failure(error)
        }

        assertSame(error, update(buyer, target).exceptionOrNull())
        assertEquals(1, calls)
    }
}
