package ru.oneklass.products.feature.cart.api.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId

class CartModelsTest {

    @Test
    fun `when cart snapshot holds lines then catalog quantity lookups and distinct id invariants hold`() {
        val usd = CurrencyCode("USD")
        val line = CartLine(
            lineId = "line-1",
            productId = "prod-1",
            variantId = "var-1",
            productName = "Apple Juice",
            variantName = "1L",
            quantity = 2,
            unitPrice = Money.ofMinor(199L, usd),
            priorUnitPrice = Money.ofMinor(179L, usd),
            totalPrice = Money.ofMinor(398L, usd),
            issues = listOf(
                CartLineIssue.PriceChanged(
                    previousUnitPrice = Money.ofMinor(179L, usd),
                    currentUnitPrice = Money.ofMinor(199L, usd)
                )
            )
        )
        val snapshot = CartSnapshot(
            scope = CartScopeKey(UserId("buyer-1"), StoreId("store-1"), "default-channel"),
            lines = listOf(line),
            totalQuantity = 2,
            totalPrice = Money.ofMinor(398L, usd),
            hasActiveCheckout = true
        )

        assertEquals(2, snapshot.quantityOf("var-1"))
        assertEquals(0, snapshot.quantityOf("missing"))
        assertEquals(mapOf("var-1" to 2), snapshot.quantitiesByVariantId)
        assertTrue(line.hasPriceChange)
        assertFalse(line.isUnavailable)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `when lineId collides with variantId then CartLine rejects construction`() {
        val usd = CurrencyCode("USD")
        CartLine(
            lineId = "same-id",
            productId = "prod-1",
            variantId = "same-id",
            productName = "Apple Juice",
            variantName = "1L",
            quantity = 1,
            unitPrice = Money.ofMinor(199L, usd),
            totalPrice = Money.ofMinor(199L, usd)
        )
    }
}
