package ru.oneklass.products.feature.cart.api.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId

class CheckoutModelsTest {
    private val usd = CurrencyCode("USD")
    private val scope = CartScopeKey(UserId("buyer-1"), StoreId("store-1"), "default-channel")

    @Test
    fun `when line has stock or availability issues then flow state flags blocking review`() {
        val cleanLine = sampleLine()
        val unavailableLine = sampleLine(issues = listOf(CartLineIssue.VariantUnavailable))
        val unknownStockLine = sampleLine(issues = listOf(CartLineIssue.InsufficientStock(availableQuantity = null)))
        val shortStockLine = sampleLine(
            quantity = 3,
            issues = listOf(CartLineIssue.InsufficientStock(availableQuantity = 2))
        )
        val sufficientStockIssueLine = sampleLine(
            quantity = 2,
            quantityAvailable = 5,
            issues = listOf(CartLineIssue.InsufficientStock(availableQuantity = 5))
        )
        val adjustedLine = sampleLine(
            quantity = 2,
            issues = listOf(CartLineIssue.QuantityAdjusted(requestedQuantity = 4, confirmedQuantity = 2))
        )
        val variantStockBelowQtyLine = sampleLine(quantity = 3, quantityAvailable = 1)
        val priceChangedLine = sampleLine(
            priorUnitPrice = Money.ofMinor(150L, usd),
            issues = listOf(CartLineIssue.PriceChanged(Money.ofMinor(150L, usd), Money.ofMinor(199L, usd)))
        )

        assertFalse(flowWith(cleanLine).hasBlockingLineIssues)
        assertFalse(flowWith(cleanLine).requiresCartReview)

        assertTrue(flowWith(unavailableLine).hasBlockingLineIssues)
        assertTrue(flowWith(unknownStockLine).hasBlockingLineIssues)
        assertTrue(flowWith(shortStockLine).hasBlockingLineIssues)
        assertFalse(flowWith(sufficientStockIssueLine).hasBlockingLineIssues)
        assertTrue(flowWith(adjustedLine).hasBlockingLineIssues)
        assertTrue(flowWith(variantStockBelowQtyLine).hasBlockingLineIssues)

        val priceFlow = flowWith(priceChangedLine)
        assertFalse(priceFlow.hasBlockingLineIssues)
        assertTrue(priceFlow.requiresPriceReview)
        assertTrue(priceFlow.requiresCartReview)
    }

    @Test
    fun `when creating checkout models with invalid arguments then invariants fail fast`() {
        assertThrows(IllegalArgumentException::class.java) {
            CheckoutAddressInput(streetAddress1 = " ", city = "Kazan", postalCode = "420000", countryCode = "RU")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CheckoutAddressInput(streetAddress1 = "Lenina 1", city = "Kazan", postalCode = "420000", countryCode = "ru")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CheckoutPaymentReadiness.Available(emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            CheckoutConfirmationPreparation.Blocked(emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            CheckoutCompletionOutcome.Confirmed(orderId = " ", orderNumber = "1001")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CheckoutCompletionOutcome.Confirmed(orderId = "T3JkZXI6MQ==", orderNumber = " ")
        }
        assertNull(CheckoutPaymentReadiness.UnpaidAllowed().label)
        assertEquals("Без оплаты", CheckoutPaymentReadiness.UnpaidAllowed("Без оплаты").label)
    }

    private fun sampleLine(
        quantity: Int = 2,
        quantityAvailable: Int? = 10,
        priorUnitPrice: Money? = null,
        issues: List<CartLineIssue> = emptyList()
    ): CartLine = CartLine(
        lineId = "line-1",
        productId = "prod-1",
        variantId = "var-1",
        productName = "Apple Juice",
        variantName = "1L",
        quantity = quantity,
        unitPrice = Money.ofMinor(199L, usd),
        priorUnitPrice = priorUnitPrice,
        totalPrice = Money.ofMinor(199L * quantity, usd),
        quantityAvailable = quantityAvailable,
        issues = issues
    )

    private fun flowWith(line: CartLine): CheckoutFlowState = CheckoutFlowState(
        scope = scope,
        snapshot = CartSnapshot(
            scope = scope,
            lines = listOf(line),
            totalQuantity = line.quantity,
            subtotalPrice = line.totalPrice,
            totalPrice = line.totalPrice,
            hasActiveCheckout = true
        ),
        isShippingRequired = true,
        activeFulfillment = FulfillmentType.PICKUP
    )
}
