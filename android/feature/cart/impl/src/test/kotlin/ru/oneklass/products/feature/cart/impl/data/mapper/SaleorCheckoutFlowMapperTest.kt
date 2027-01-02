package ru.oneklass.products.feature.cart.impl.data.mapper

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.feature.cart.api.domain.model.CartLineIssue
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentGateway
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentReadiness
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutAddressDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutChannelDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutDeliveryDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutFlowDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutLineDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutLineProblemDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutProductDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutShopDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutVariantDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCollectionPointDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCountryDisplayDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorDeliveryMethodDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorMoneyDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorPaymentGatewayDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorShippingMethodDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorTaxedMoneyDto

class SaleorCheckoutFlowMapperTest {
    private val scope = CartScopeKey(UserId("buyer-1"), StoreId("store-1"), "default-channel")
    private val usd = CurrencyCode("USD")

    @Test
    fun `when deliveryMethod is Warehouse and delivery has wrapper id then Warehouse id is selected`() {
        val dto = baseDto(
            delivery = SaleorCheckoutDeliveryDto(typeName = "Delivery", id = "RGVsaXZlcnk6OTk=", shippingMethod = null),
            deliveryMethod = SaleorDeliveryMethodDto(typeName = "Warehouse", id = "wh-1", name = "1K Central")
        )
        val shop = SaleorCheckoutShopDto(
            name = "Saleor",
            defaultCountry = SaleorCountryDisplayDto(code = "us"),
            availablePaymentGateways = emptyList()
        )

        val (checkoutId, state) = SaleorCheckoutFlowMapper.mapFlowState(
            dto = dto,
            shopDto = shop,
            scope = scope,
            previousSnapshot = null,
            previousPaymentReadiness = null,
            updatedAtEpochMs = 1_000L
        )

        assertEquals("chk-1", checkoutId)
        assertEquals("wh-1", state.selectedDeliveryMethodId)
        assertEquals(FulfillmentType.PICKUP, state.activeFulfillment)
        assertEquals("US", state.defaultCountryCode)
        assertEquals(CheckoutPaymentReadiness.Unavailable, state.paymentReadiness)
        assertEquals(Money.ofMinor(-398L, usd), state.totalBalance)
    }

    @Test
    fun `when delivery wrapper exists without shippingMethod or deliveryMethod then selection stays null`() {
        val dto = baseDto(
            delivery = SaleorCheckoutDeliveryDto(typeName = "Delivery", id = "RGVsaXZlcnk6MTAw", shippingMethod = null),
            deliveryMethod = null
        )

        val (_, state) = SaleorCheckoutFlowMapper.mapFlowState(
            dto = dto,
            shopDto = null,
            scope = scope,
            previousSnapshot = null,
            previousPaymentReadiness = CheckoutPaymentReadiness.Available(
                listOf(CheckoutPaymentGateway("mirumee.payments.dummy", "Dummy"))
            ),
            updatedAtEpochMs = 2_000L,
            previousDefaultCountryCode = "US"
        )

        assertNull(
            "Delivery wrapper id must never be treated as Warehouse or ShippingMethod id",
            state.selectedDeliveryMethodId
        )
        assertEquals(FulfillmentType.PICKUP, state.activeFulfillment)
        assertEquals("US", state.defaultCountryCode)
        assertTrue(state.paymentReadiness is CheckoutPaymentReadiness.Available)
    }

    @Test
    fun `when ShippingMethod is selected then delivery fulfillment and shipping rate id are resolved`() {
        val shipping = SaleorShippingMethodDto(
            id = "sm-courier",
            name = "Courier",
            price = SaleorMoneyDto(JsonPrimitive(3.00), "USD")
        )
        val dto = baseDto(
            delivery = SaleorCheckoutDeliveryDto(typeName = "Delivery", id = "del-2", shippingMethod = shipping),
            deliveryMethod = SaleorDeliveryMethodDto(typeName = "ShippingMethod", id = "sm-courier", name = "Courier")
        )
        val shop = SaleorCheckoutShopDto(
            name = "Saleor",
            defaultCountry = SaleorCountryDisplayDto(code = "US"),
            availablePaymentGateways = listOf(SaleorPaymentGatewayDto("gw-1", "Test Pay"))
        )

        val (_, state) = SaleorCheckoutFlowMapper.mapFlowState(
            dto = dto,
            shopDto = shop,
            scope = scope,
            previousSnapshot = null,
            previousPaymentReadiness = null,
            updatedAtEpochMs = 3_000L
        )

        assertEquals("sm-courier", state.selectedDeliveryMethodId)
        assertEquals(FulfillmentType.DELIVERY, state.activeFulfillment)
        assertEquals(
            CheckoutPaymentReadiness.Available(listOf(CheckoutPaymentGateway("gw-1", "Test Pay"))),
            state.paymentReadiness
        )
    }

    @Test
    fun `when collection points are empty and nothing selected then fulfillment defaults to delivery`() {
        val dto = baseDto(collectionPoints = emptyList())

        val (_, state) = SaleorCheckoutFlowMapper.mapFlowState(
            dto = dto,
            shopDto = null,
            scope = scope,
            previousSnapshot = null,
            previousPaymentReadiness = null,
            updatedAtEpochMs = 4_000L
        )

        assertEquals(FulfillmentType.DELIVERY, state.activeFulfillment)
        assertTrue(state.collectionPoints.isEmpty())
    }

    @Test
    fun `when line has insufficient stock problem and prior price then blocking review flags are populated`() {
        val dto = baseDto(
            lines = listOf(
                SaleorCheckoutLineDto(
                    id = "line-1",
                    quantity = 3,
                    unitPrice = SaleorTaxedMoneyDto(SaleorMoneyDto(JsonPrimitive(2.50), "USD")),
                    priorUnitPrice = SaleorMoneyDto(JsonPrimitive(1.99), "USD"),
                    totalPrice = SaleorTaxedMoneyDto(SaleorMoneyDto(JsonPrimitive(7.50), "USD")),
                    problems = listOf(
                        SaleorCheckoutLineProblemDto(
                            typeName = "CheckoutLineProblemInsufficientStock",
                            availableQuantity = 1
                        )
                    ),
                    variant = SaleorCheckoutVariantDto(
                        id = "var-1",
                        name = "1L",
                        quantityAvailable = 1,
                        product = SaleorCheckoutProductDto(id = "prod-1", name = "Apple Juice")
                    )
                )
            )
        )

        val (_, state) = SaleorCheckoutFlowMapper.mapFlowState(
            dto = dto,
            shopDto = null,
            scope = scope,
            previousSnapshot = null,
            previousPaymentReadiness = null,
            updatedAtEpochMs = 5_000L
        )

        assertTrue(state.requiresPriceReview)
        assertTrue(state.hasBlockingLineIssues)
        assertTrue(state.requiresCartReview)
        assertTrue(state.snapshot.lines.single().issues.any { it is CartLineIssue.InsufficientStock })
    }

    @Test
    fun `when fulfillmentAllowUnpaid is true with empty gateways then readiness is UnpaidAllowed`() {
        val dto = baseDto()
        val unpaidShop = SaleorCheckoutShopDto(
            name = "Saleor",
            defaultCountry = SaleorCountryDisplayDto(code = "US"),
            fulfillmentAllowUnpaid = true,
            availablePaymentGateways = emptyList()
        )
        val blockedShop = unpaidShop.copy(fulfillmentAllowUnpaid = false)
        val gatewayAndUnpaidShop = unpaidShop.copy(
            availablePaymentGateways = listOf(SaleorPaymentGatewayDto("gw-1", "Test Pay"))
        )

        val (_, unpaidState) = SaleorCheckoutFlowMapper.mapFlowState(
            dto = dto,
            shopDto = unpaidShop,
            scope = scope,
            previousSnapshot = null,
            previousPaymentReadiness = null,
            updatedAtEpochMs = 7_000L
        )
        val (_, blockedState) = SaleorCheckoutFlowMapper.mapFlowState(
            dto = dto,
            shopDto = blockedShop,
            scope = scope,
            previousSnapshot = null,
            previousPaymentReadiness = null,
            updatedAtEpochMs = 7_001L
        )
        val (_, gatewayState) = SaleorCheckoutFlowMapper.mapFlowState(
            dto = dto,
            shopDto = gatewayAndUnpaidShop,
            scope = scope,
            previousSnapshot = null,
            previousPaymentReadiness = null,
            updatedAtEpochMs = 7_002L
        )

        assertTrue(unpaidState.paymentReadiness is CheckoutPaymentReadiness.UnpaidAllowed)
        assertEquals(CheckoutPaymentReadiness.Unavailable, blockedState.paymentReadiness)
        assertEquals(
            CheckoutPaymentReadiness.Available(listOf(CheckoutPaymentGateway("gw-1", "Test Pay"))),
            gatewayState.paymentReadiness
        )
    }

    @Test
    fun `when discount is negative then mapper rejects invalid response`() {
        val dto = baseDto(discount = SaleorMoneyDto(JsonPrimitive(-1.00), "USD"))

        assertThrows(CartOperationException::class.java) {
            SaleorCheckoutFlowMapper.mapFlowState(
                dto = dto,
                shopDto = null,
                scope = scope,
                previousSnapshot = null,
                previousPaymentReadiness = null,
                updatedAtEpochMs = 6_000L
            )
        }
    }

    private fun baseDto(
        delivery: SaleorCheckoutDeliveryDto? = null,
        deliveryMethod: SaleorDeliveryMethodDto? = null,
        collectionPoints: List<SaleorCollectionPointDto> = listOf(
            SaleorCollectionPointDto(
                id = "wh-1",
                name = "1K Central",
                isPrivate = false,
                clickAndCollectOption = "LOCAL",
                address = SaleorCheckoutAddressDto(streetAddress1 = "Baumana 1", city = "Kazan")
            )
        ),
        discount: SaleorMoneyDto = SaleorMoneyDto(JsonPrimitive(0.00), "USD"),
        lines: List<SaleorCheckoutLineDto> = listOf(
            SaleorCheckoutLineDto(
                id = "line-1",
                quantity = 2,
                unitPrice = SaleorTaxedMoneyDto(SaleorMoneyDto(JsonPrimitive(1.99), "USD")),
                totalPrice = SaleorTaxedMoneyDto(SaleorMoneyDto(JsonPrimitive(3.98), "USD")),
                variant = SaleorCheckoutVariantDto(
                    id = "var-1",
                    name = "1L",
                    quantityAvailable = 20,
                    product = SaleorCheckoutProductDto(id = "prod-1", name = "Apple Juice")
                )
            )
        )
    ): SaleorCheckoutFlowDto = SaleorCheckoutFlowDto(
        id = "chk-1",
        channel = SaleorCheckoutChannelDto(slug = "default-channel"),
        quantity = lines.sumOf { it.quantity ?: 0 },
        updatedAt = "2027-01-01T12:00:00+00:00",
        isShippingRequired = true,
        discount = discount,
        totalBalance = SaleorMoneyDto(JsonPrimitive(-3.98), "USD"),
        subtotalPrice = SaleorTaxedMoneyDto(SaleorMoneyDto(JsonPrimitive(3.98), "USD")),
        shippingPrice = SaleorTaxedMoneyDto(SaleorMoneyDto(JsonPrimitive(0.00), "USD")),
        totalPrice = SaleorTaxedMoneyDto(SaleorMoneyDto(JsonPrimitive(3.98), "USD")),
        delivery = delivery,
        deliveryMethod = deliveryMethod,
        availableCollectionPoints = collectionPoints,
        shippingMethods = listOf(
            SaleorShippingMethodDto(
                id = "sm-courier",
                name = "Courier",
                price = SaleorMoneyDto(JsonPrimitive(3.00), "USD")
            )
        ),
        lines = lines
    )
}
