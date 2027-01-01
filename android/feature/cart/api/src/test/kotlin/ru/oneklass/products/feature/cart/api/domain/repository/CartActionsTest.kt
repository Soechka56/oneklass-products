package ru.oneklass.products.feature.cart.api.domain.repository

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CartActionsTest {
    @Test
    fun `when the store confirms fewer items then the response preserves the actual quantity`() = runTest {
        val requested = CartQuantity("milk-1l", 3)
        val actions = CartActions { target -> Result.success(target.copy(quantity = 2)) }

        val confirmed = actions.setQuantity(requested).getOrThrow()

        assertEquals(CartQuantity("milk-1l", 2), confirmed)
        assertEquals(3, requested.quantity)
    }

    @Test
    fun `when setting quantity then zero is valid but negative quantities and missing variants are rejected`() {
        val remove = CartQuantity("a", 0)

        assertEquals(0, remove.quantity)
        assertThrows(IllegalArgumentException::class.java) { remove.copy(quantity = -1) }
        assertThrows(IllegalArgumentException::class.java) { remove.copy(variantId = " ") }
    }
}
