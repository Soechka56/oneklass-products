package ru.oneklass.products.feature.cart.impl.data.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class SaleorCheckoutAddressDto(
    val streetAddress1: String? = null,
    val streetAddress2: String? = null,
    val city: String? = null,
    val postalCode: String? = null
)

@Serializable
internal data class SaleorCollectionPointDto(
    val id: String? = null,
    val name: String? = null,
    val isPrivate: Boolean? = null,
    val clickAndCollectOption: String? = null,
    val address: SaleorCheckoutAddressDto? = null
)

@Serializable
internal data class SaleorShippingMethodDto(
    val id: String? = null,
    val name: String? = null,
    val price: SaleorMoneyDto? = null,
    val minimumDeliveryDays: Int? = null,
    val maximumDeliveryDays: Int? = null
)

@Serializable
internal data class SaleorCheckoutDeliveryDto(
    @SerialName("__typename")
    val typeName: String? = null,
    val id: String? = null,
    val shippingMethod: SaleorShippingMethodDto? = null
)

@Serializable
internal data class SaleorDeliveryMethodDto(
    @SerialName("__typename")
    val typeName: String? = null,
    val id: String? = null,
    val name: String? = null
)

@Serializable
internal data class SaleorCountryDisplayDto(val code: String? = null)

@Serializable
internal data class SaleorPaymentGatewayDto(val id: String? = null, val name: String? = null)

@Serializable
internal data class SaleorCheckoutShopDto(
    val name: String? = null,
    val defaultCountry: SaleorCountryDisplayDto? = null,
    val fulfillmentAllowUnpaid: Boolean? = null,
    val availablePaymentGateways: List<SaleorPaymentGatewayDto?>? = null
)

@Serializable
internal data class SaleorCheckoutFlowDto(
    val id: String? = null,
    val channel: SaleorCheckoutChannelDto? = null,
    val quantity: Int? = null,
    val updatedAt: String? = null,
    val isShippingRequired: Boolean? = null,
    val customerNote: String? = null,
    val authorizeStatus: String? = null,
    val chargeStatus: String? = null,
    val discount: SaleorMoneyDto? = null,
    val totalBalance: SaleorMoneyDto? = null,
    val subtotalPrice: SaleorTaxedMoneyDto? = null,
    val shippingPrice: SaleorTaxedMoneyDto? = null,
    val totalPrice: SaleorTaxedMoneyDto? = null,
    val shippingAddress: SaleorCheckoutAddressDto? = null,
    val delivery: SaleorCheckoutDeliveryDto? = null,
    val deliveryMethod: SaleorDeliveryMethodDto? = null,
    val availableCollectionPoints: List<SaleorCollectionPointDto?>? = null,
    val shippingMethods: List<SaleorShippingMethodDto?>? = null,
    val lines: List<SaleorCheckoutLineDto?>? = null
) {
    fun toBaseCheckoutDto(): SaleorCheckoutDto = SaleorCheckoutDto(
        id = id,
        channel = channel,
        quantity = quantity,
        updatedAt = updatedAt,
        subtotalPrice = subtotalPrice,
        shippingPrice = shippingPrice,
        totalPrice = totalPrice,
        lines = lines
    )
}

@Serializable
internal data class SaleorCheckoutFlowPayloadDto(
    val checkout: SaleorCheckoutFlowDto? = null,
    val errors: List<SaleorCheckoutErrorDto> = emptyList()
)

@Serializable
internal data class SaleorGetCheckoutFlowResponseDto(
    val checkout: SaleorCheckoutFlowDto? = null,
    val shop: SaleorCheckoutShopDto? = null
)

@Serializable
internal data class SaleorShippingAddressUpdateResponseDto(
    val checkoutShippingAddressUpdate: SaleorCheckoutFlowPayloadDto? = null,
    val shop: SaleorCheckoutShopDto? = null
)

@Serializable
internal data class SaleorDeliveryMethodUpdateResponseDto(
    val checkoutDeliveryMethodUpdate: SaleorCheckoutFlowPayloadDto? = null,
    val shop: SaleorCheckoutShopDto? = null
)

@Serializable
internal data class SaleorCustomerNoteUpdateResponseDto(
    val checkoutCustomerNoteUpdate: SaleorCheckoutFlowPayloadDto? = null,
    val shop: SaleorCheckoutShopDto? = null
)

@Serializable
internal data class SaleorOrderRecoveryNodeDto(
    val id: String? = null,
    val number: String? = null,
    val status: String? = null,
    val checkoutId: String? = null
)

@Serializable
internal data class SaleorOrderRecoveryEdgeDto(val node: SaleorOrderRecoveryNodeDto? = null)

@Serializable
internal data class SaleorOrderRecoveryConnectionDto(val edges: List<SaleorOrderRecoveryEdgeDto?>? = null)

@Serializable
internal data class SaleorOrderRecoveryMeDto(
    val id: String? = null,
    val orders: SaleorOrderRecoveryConnectionDto? = null
)

@Serializable
internal data class SaleorCompletedOrderDto(
    val id: String? = null,
    val number: String? = null,
    val status: String? = null,
    val checkoutId: String? = null
)

@Serializable
internal data class SaleorCheckoutCompletePayloadDto(
    val order: SaleorCompletedOrderDto? = null,
    val confirmationNeeded: Boolean? = null,
    val confirmationData: String? = null,
    val errors: List<SaleorCheckoutErrorDto> = emptyList()
)

@Serializable
internal data class SaleorCheckoutCompleteResponseDto(val checkoutComplete: SaleorCheckoutCompletePayloadDto? = null)

@Serializable
internal data class SaleorVerifyCheckoutOrderResponseDto(val me: SaleorOrderRecoveryMeDto? = null)
