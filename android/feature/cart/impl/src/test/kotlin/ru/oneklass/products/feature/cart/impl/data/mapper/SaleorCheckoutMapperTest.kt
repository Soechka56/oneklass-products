package ru.oneklass.products.feature.cart.impl.data.mapper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.network.exception.SaleorMutationError
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartLineIssue
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.impl.data.cartTestJson
import ru.oneklass.products.feature.cart.impl.data.checkoutJson
import ru.oneklass.products.feature.cart.impl.data.checkoutLineJson
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutDto

class SaleorCheckoutMapperTest {
    private val scope = CartScopeKey(UserId("buyer-1"), StoreId("store-1"), "default-channel")

    @Test
    fun `when checkout contains price change and stock problems then issues and exact money map cleanly`() {
        val lineJson = checkoutLineJson(
            lineId = "line-1",
            variantId = "var-1",
            productId = "prod-1",
            quantity = 3,
            unitAmount = "2.49",
            totalAmount = "7.47",
            priorUnitAmount = "1.99",
            quantityAvailable = 2,
            problemsJson = """
                { "__typename": "CheckoutLineProblemInsufficientStock", "availableQuantity": 2 },
                { "__typename": "CheckoutLineProblemVariantNotAvailable" }
            """.trimIndent()
        )
        val dto = cartTestJson.decodeFromString(
            SaleorCheckoutDto.serializer(),
            checkoutJson(linesJson = lineJson, totalQuantity = 3, subtotalAmount = "7.47", totalAmount = "7.47")
        )

        val mapped = SaleorCheckoutMapper.mapCheckout(dto, scope, previousSnapshot = null, updatedAtEpochMs = 999L)
        val line = mapped.snapshot.lines.single()
        val usd = CurrencyCode("USD")

        assertEquals("Q2hlY2tvdXQ6MQ==", mapped.checkoutId)
        assertEquals(Money.ofMinor(249L, usd), line.unitPrice)
        assertEquals(Money.ofMinor(199L, usd), line.priorUnitPrice)
        assertEquals(Money.ofMinor(747L, usd), line.totalPrice)
        assertTrue(line.hasPriceChange)
        assertTrue(line.isUnavailable)
        assertTrue(line.issues.contains(CartLineIssue.InsufficientStock(2)))
        assertTrue(line.issues.contains(CartLineIssue.VariantUnavailable))
    }

    @Test
    fun `when line id collides with checkoutId or variantId then mapper rejects response`() {
        val collidingLine = checkoutLineJson(lineId = "Q2hlY2tvdXQ6MQ==", variantId = "var-1", productId = "prod-1")
        val dto = cartTestJson.decodeFromString(
            SaleorCheckoutDto.serializer(),
            checkoutJson(checkoutId = "Q2hlY2tvdXQ6MQ==", linesJson = collidingLine, totalQuantity = 1)
        )

        val error = try {
            SaleorCheckoutMapper.mapCheckout(dto, scope, previousSnapshot = null, updatedAtEpochMs = 1L)
            null
        } catch (ex: CartOperationException) {
            ex
        }

        assertEquals(CartErrorReason.INVALID_RESPONSE, error?.reason)
    }

    @Test
    fun `when mutation errors contain Saleor checkout codes then reasons map explicitly`() {
        val stockError = SaleorCheckoutMapper.mapNetworkError(
            SaleorNetworkError.MutationErrors(listOf(SaleorMutationError("quantity", "INSUFFICIENT_STOCK", "Low")))
        )
        val limitError = SaleorCheckoutMapper.mapNetworkError(
            SaleorNetworkError.MutationErrors(
                listOf(SaleorMutationError("quantity", "QUANTITY_GREATER_THAN_LIMIT", "Max 5"))
            )
        )
        val unavailableError = SaleorCheckoutMapper.mapNetworkError(
            SaleorNetworkError.MutationErrors(
                listOf(SaleorMutationError("variantId", "PRODUCT_UNAVAILABLE_FOR_PURCHASE", "Unavailable"))
            )
        )

        assertEquals(CartErrorReason.INSUFFICIENT_STOCK, stockError.reason)
        assertEquals(CartErrorReason.QUANTITY_LIMIT_EXCEEDED, limitError.reason)
        assertEquals(CartErrorReason.VARIANT_UNAVAILABLE, unavailableError.reason)
    }
}
