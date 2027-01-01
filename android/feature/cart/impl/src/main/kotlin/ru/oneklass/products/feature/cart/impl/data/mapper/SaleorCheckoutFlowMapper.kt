package ru.oneklass.products.feature.cart.impl.data.mapper

import java.math.BigDecimal
import java.util.Currency
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutCollectionPoint
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentGateway
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentReadiness
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutShippingRate
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutAddressDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutFlowDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutShopDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCollectionPointDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorMoneyDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorShippingMethodDto

internal object SaleorCheckoutFlowMapper {
    private const val CURRENCY_CODE_LENGTH: Int = 3

    fun mapFlowState(
        dto: SaleorCheckoutFlowDto,
        shopDto: SaleorCheckoutShopDto?,
        scope: CartScopeKey,
        previousSnapshot: CartSnapshot?,
        previousPaymentReadiness: CheckoutPaymentReadiness?,
        updatedAtEpochMs: Long
    ): Pair<String, CheckoutFlowState> {
        val mappedBase = SaleorCheckoutMapper.mapCheckout(
            dto = dto.toBaseCheckoutDto(),
            scope = scope,
            previousSnapshot = previousSnapshot,
            updatedAtEpochMs = updatedAtEpochMs
        )
        val collectionPoints = dto.availableCollectionPoints.orEmpty().mapNotNull(::mapCollectionPoint)
        val shippingRates = dto.shippingMethods.orEmpty().mapNotNull(::mapShippingRate)
        val selectedDeliveryId = dto.delivery?.shippingMethod?.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: dto.delivery?.id?.trim()?.takeIf { it.isNotEmpty() }
        val activeFulfillment = resolveActiveFulfillment(selectedDeliveryId, collectionPoints, shippingRates)
        val paymentReadiness = resolvePaymentReadiness(shopDto, previousPaymentReadiness)

        val state = CheckoutFlowState(
            scope = scope,
            snapshot = mappedBase.snapshot,
            isShippingRequired = dto.isShippingRequired != false,
            activeFulfillment = activeFulfillment,
            selectedDeliveryMethodId = selectedDeliveryId,
            collectionPoints = collectionPoints,
            shippingRates = shippingRates,
            shippingAddressSummary = formatAddress(dto.shippingAddress),
            customerNote = dto.customerNote?.trim()?.takeIf { it.isNotEmpty() },
            discountAmount = dto.discount?.let { parseMoneyOrNull(it, allowNegative = false) },
            // В Saleor 3.20+ totalBalance = (authorized + charged) - totalPrice и может быть отрицательным.
            totalBalance = dto.totalBalance?.let { parseMoneyOrNull(it, allowNegative = true) },
            authorizeStatus = dto.authorizeStatus?.trim()?.takeIf { it.isNotEmpty() },
            chargeStatus = dto.chargeStatus?.trim()?.takeIf { it.isNotEmpty() },
            paymentReadiness = paymentReadiness
        )
        return mappedBase.checkoutId to state
    }

    private fun resolveActiveFulfillment(
        selectedDeliveryId: String?,
        collectionPoints: List<CheckoutCollectionPoint>,
        shippingRates: List<CheckoutShippingRate>
    ): FulfillmentType = when {
        selectedDeliveryId != null && collectionPoints.any { it.id == selectedDeliveryId } -> FulfillmentType.PICKUP
        selectedDeliveryId != null && shippingRates.any { it.id == selectedDeliveryId } -> FulfillmentType.DELIVERY
        collectionPoints.isNotEmpty() -> FulfillmentType.PICKUP
        else -> FulfillmentType.DELIVERY
    }

    private fun resolvePaymentReadiness(
        shopDto: SaleorCheckoutShopDto?,
        previous: CheckoutPaymentReadiness?
    ): CheckoutPaymentReadiness = if (shopDto == null) {
        previous ?: CheckoutPaymentReadiness.Unavailable
    } else {
        val gateways = shopDto.availablePaymentGateways
            .orEmpty()
            .mapNotNull { item ->
                val id = item?.id?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                CheckoutPaymentGateway(id = id, name = item.name?.trim()?.ifEmpty { id } ?: id)
            }
        if (gateways.isEmpty()) CheckoutPaymentReadiness.Unavailable else CheckoutPaymentReadiness.Available(gateways)
    }

    private fun mapCollectionPoint(dto: SaleorCollectionPointDto?): CheckoutCollectionPoint? {
        val id = dto?.id?.trim()?.takeIf { it.isNotEmpty() }
        val name = dto?.name?.trim()?.takeIf { it.isNotEmpty() }
        return if (id == null || name == null) {
            null
        } else {
            CheckoutCollectionPoint(
                id = id,
                name = name,
                addressSummary = formatAddress(dto.address),
                isPrivate = dto.isPrivate == true,
                clickAndCollectOption = dto.clickAndCollectOption?.trim()?.takeIf { it.isNotEmpty() }
            )
        }
    }

    private fun mapShippingRate(dto: SaleorShippingMethodDto?): CheckoutShippingRate? {
        val id = dto?.id?.trim()?.takeIf { it.isNotEmpty() }
        val name = dto?.name?.trim()?.takeIf { it.isNotEmpty() }
        val price = dto?.price?.let { parseMoneyOrNull(it, allowNegative = false) }
        return if (id == null || name == null || price == null) {
            null
        } else {
            CheckoutShippingRate(
                id = id,
                name = name,
                price = price,
                minimumDeliveryDays = dto.minimumDeliveryDays,
                maximumDeliveryDays = dto.maximumDeliveryDays
            )
        }
    }

    private fun formatAddress(address: SaleorCheckoutAddressDto?): String? {
        val parts = listOfNotNull(
            address?.city?.trim()?.takeIf { it.isNotEmpty() },
            address?.streetAddress1?.trim()?.takeIf { it.isNotEmpty() },
            address?.streetAddress2?.trim()?.takeIf { it.isNotEmpty() }
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    private fun parseMoneyOrNull(dto: SaleorMoneyDto, allowNegative: Boolean): Money? {
        val rawCurrency = dto.currency?.trim()?.takeIf { it.isNotEmpty() }
        val rawAmount = parseDecimal(dto.amount, allowNegative)
        return if (rawCurrency == null || rawAmount == null) {
            null
        } else {
            val currency = parseCurrency(rawCurrency)
            val fractionDigits = runCatching {
                Currency.getInstance(currency.code).defaultFractionDigits
            }.getOrNull()
            val scale = if (fractionDigits != null && fractionDigits in 0..Money.MAX_SCALE) {
                fractionDigits
            } else {
                Money.DEFAULT_SCALE
            }
            try {
                Money.fromDecimalString(rawAmount = rawAmount, currency = currency, scale = scale)
            } catch (error: ArithmeticException) {
                invalidResponse("Saleor checkout money overflows Money", error)
            } catch (error: IllegalArgumentException) {
                invalidResponse("Saleor checkout money is invalid", error)
            }
        }
    }

    private fun parseDecimal(element: JsonElement?, allowNegative: Boolean): String? {
        if (element == null || element is JsonNull) return null
        val primitive = element as? JsonPrimitive
            ?: invalidResponse("Saleor money amount must be numeric")
        if (primitive.isString || primitive.booleanOrNull != null) {
            invalidResponse("Saleor money amount must be numeric literal")
        }
        val raw = primitive.content.trim()
        val parsed = try {
            BigDecimal(raw)
        } catch (error: NumberFormatException) {
            invalidResponse("Saleor money amount is not a finite decimal", error)
        }
        if (!allowNegative && parsed < BigDecimal.ZERO) {
            invalidResponse("Saleor checkout amount must be non-negative")
        }
        return raw
    }

    private fun parseCurrency(rawCurrency: String): CurrencyCode {
        if (rawCurrency.length != CURRENCY_CODE_LENGTH || rawCurrency.any { it !in 'A'..'Z' }) {
            invalidResponse("Invalid ISO-4217 currency code")
        }
        return CurrencyCode(rawCurrency)
    }

    private fun invalidResponse(message: String, cause: Throwable? = null): Nothing =
        throw CartOperationException(reason = CartErrorReason.INVALID_RESPONSE, message = message, cause = cause)
}
