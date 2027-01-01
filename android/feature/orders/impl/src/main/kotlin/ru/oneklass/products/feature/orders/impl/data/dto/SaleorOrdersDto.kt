package ru.oneklass.products.feature.orders.impl.data.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
internal data class SaleorOrderMoneyDto(val amount: JsonElement? = null, val currency: String? = null)

@Serializable
internal data class SaleorOrderTaxedMoneyDto(val gross: SaleorOrderMoneyDto? = null)

@Serializable
internal data class SaleorOrderChannelDto(val slug: String? = null)

@Serializable
internal data class SaleorOrderUserDto(val id: String? = null)

@Serializable
internal data class SaleorOrderMetadataItemDto(val key: String? = null, val value: String? = null)

@Serializable
internal data class SaleorOrderAddressDto(
    val streetAddress1: String? = null,
    val streetAddress2: String? = null,
    val city: String? = null,
    val postalCode: String? = null
)

@Serializable
internal data class SaleorOrderDeliveryMethodDto(
    @SerialName("__typename")
    val typeName: String? = null,
    val id: String? = null,
    val name: String? = null,
    val slug: String? = null
)

@Serializable
internal data class SaleorOrderThumbnailDto(val url: String? = null)

@Serializable
internal data class SaleorOrderLineDto(
    val id: String? = null,
    val productName: String? = null,
    val variantName: String? = null,
    val productVariantId: String? = null,
    val quantity: Int? = null,
    val quantityFulfilled: Int? = null,
    val thumbnail: SaleorOrderThumbnailDto? = null,
    val unitPrice: SaleorOrderTaxedMoneyDto? = null,
    val undiscountedUnitPrice: SaleorOrderTaxedMoneyDto? = null,
    val totalPrice: SaleorOrderTaxedMoneyDto? = null,
    val undiscountedTotalPrice: SaleorOrderTaxedMoneyDto? = null
)

@Serializable
internal data class SaleorOrderWarehouseDto(val id: String? = null, val name: String? = null, val slug: String? = null)

@Serializable
internal data class SaleorOrderFulfillmentDto(
    val id: String? = null,
    val status: String? = null,
    val trackingNumber: String? = null,
    val created: String? = null,
    val warehouse: SaleorOrderWarehouseDto? = null
)

@Serializable
internal data class SaleorOrderDto(
    val id: String? = null,
    val number: String? = null,
    val created: String? = null,
    val updatedAt: String? = null,
    val status: String? = null,
    val statusDisplay: String? = null,
    val isPaid: Boolean? = null,
    val paymentStatus: String? = null,
    val chargeStatus: String? = null,
    val authorizeStatus: String? = null,
    val channel: SaleorOrderChannelDto? = null,
    val user: SaleorOrderUserDto? = null,
    val deliveryMethod: SaleorOrderDeliveryMethodDto? = null,
    val collectionPointName: String? = null,
    val shippingMethodName: String? = null,
    val shippingAddress: SaleorOrderAddressDto? = null,
    val subtotal: SaleorOrderTaxedMoneyDto? = null,
    val shippingPrice: SaleorOrderTaxedMoneyDto? = null,
    val undiscountedTotal: SaleorOrderTaxedMoneyDto? = null,
    val total: SaleorOrderTaxedMoneyDto? = null,
    val totalAuthorized: SaleorOrderMoneyDto? = null,
    val totalCharged: SaleorOrderMoneyDto? = null,
    val totalBalance: SaleorOrderMoneyDto? = null,
    val voucherCode: String? = null,
    val customerNote: String? = null,
    val metadata: List<SaleorOrderMetadataItemDto?>? = null,
    val lines: List<SaleorOrderLineDto?>? = null,
    val fulfillments: List<SaleorOrderFulfillmentDto?>? = null
)

@Serializable
internal data class SaleorOrdersPageInfoDto(val hasNextPage: Boolean? = null, val endCursor: String? = null)

@Serializable
internal data class SaleorOrderEdgeDto(val cursor: String? = null, val node: SaleorOrderDto? = null)

@Serializable
internal data class SaleorOrderConnectionDto(
    val totalCount: Int? = null,
    val pageInfo: SaleorOrdersPageInfoDto? = null,
    val edges: List<SaleorOrderEdgeDto?>? = null
)

@Serializable
internal data class SaleorCurrentUserOrdersDto(val id: String? = null, val orders: SaleorOrderConnectionDto? = null)

@Serializable
internal data class SaleorOrdersHistoryResponseDto(val me: SaleorCurrentUserOrdersDto? = null)

@Serializable
internal data class SaleorOrderDetailsResponseDto(val order: SaleorOrderDto? = null)
