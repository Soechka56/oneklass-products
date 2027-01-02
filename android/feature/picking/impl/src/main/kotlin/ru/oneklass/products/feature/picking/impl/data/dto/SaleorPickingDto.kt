package ru.oneklass.products.feature.picking.impl.data.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
internal data class SaleorPickingMoneyDto(val amount: JsonElement? = null, val currency: String? = null)

@Serializable
internal data class SaleorPickingTaxedMoneyDto(val gross: SaleorPickingMoneyDto? = null)

@Serializable
internal data class SaleorPickingChannelDto(val slug: String? = null)

@Serializable
internal data class SaleorPickingMetadataItemDto(val key: String? = null, val value: String? = null)

@Serializable
internal data class SaleorPickingWarehouseDto(
    val id: String? = null,
    val name: String? = null,
    val slug: String? = null
)

@Serializable
internal data class SaleorPickingDeliveryMethodDto(
    @SerialName("__typename")
    val typeName: String? = null,
    val id: String? = null,
    val name: String? = null,
    val slug: String? = null
)

@Serializable
internal data class SaleorPickingAllocationDto(
    val quantity: Int? = null,
    val warehouse: SaleorPickingWarehouseDto? = null
)

@Serializable
internal data class SaleorPickingOrderLineDto(
    val id: String? = null,
    val productName: String? = null,
    val variantName: String? = null,
    val productSku: String? = null,
    val productVariantId: String? = null,
    val quantity: Int? = null,
    val quantityFulfilled: Int? = null,
    val quantityToFulfill: Int? = null,
    val allocations: List<SaleorPickingAllocationDto?>? = null
)

@Serializable
internal data class SaleorPickingFulfillmentDto(
    val id: String? = null,
    val status: String? = null,
    val trackingNumber: String? = null,
    val created: String? = null,
    val warehouse: SaleorPickingWarehouseDto? = null
)

@Serializable
internal data class SaleorPickingOrderDto(
    val id: String? = null,
    val number: String? = null,
    val status: String? = null,
    val created: String? = null,
    val isPaid: Boolean? = null,
    val paymentStatus: String? = null,
    val channel: SaleorPickingChannelDto? = null,
    val collectionPointName: String? = null,
    val shippingMethodName: String? = null,
    val deliveryMethod: SaleorPickingDeliveryMethodDto? = null,
    val metadata: List<SaleorPickingMetadataItemDto?>? = null,
    val total: SaleorPickingTaxedMoneyDto? = null,
    val lines: List<SaleorPickingOrderLineDto?>? = null,
    val fulfillments: List<SaleorPickingFulfillmentDto?>? = null
)

@Serializable
internal data class SaleorPickingPageInfoDto(val hasNextPage: Boolean? = null, val endCursor: String? = null)

@Serializable
internal data class SaleorPickingOrderEdgeDto(val cursor: String? = null, val node: SaleorPickingOrderDto? = null)

@Serializable
internal data class SaleorPickingOrderConnectionDto(
    val totalCount: Int? = null,
    val pageInfo: SaleorPickingPageInfoDto? = null,
    val edges: List<SaleorPickingOrderEdgeDto?>? = null
)

@Serializable
internal data class SaleorPickingQueueResponseDto(val orders: SaleorPickingOrderConnectionDto? = null)

@Serializable
internal data class SaleorPickingOrderDetailsResponseDto(val order: SaleorPickingOrderDto? = null)

@Serializable
internal data class SaleorPickingOrderErrorDto(
    val field: String? = null,
    val code: String? = null,
    val message: String? = null
)

@Serializable
internal data class SaleorPickingOrderFulfillPayloadDto(
    val fulfillments: List<SaleorPickingFulfillmentDto?>? = null,
    val order: SaleorPickingOrderDto? = null,
    val errors: List<SaleorPickingOrderErrorDto?>? = null
)

@Serializable
internal data class SaleorPickingOrderFulfillResponseDto(val orderFulfill: SaleorPickingOrderFulfillPayloadDto? = null)

@Serializable
internal data class SaleorPickingFulfillmentMutationPayloadDto(
    val fulfillment: SaleorPickingFulfillmentDto? = null,
    val order: SaleorPickingOrderDto? = null,
    val errors: List<SaleorPickingOrderErrorDto?>? = null
)

@Serializable
internal data class SaleorPickingFulfillmentApproveResponseDto(
    val orderFulfillmentApprove: SaleorPickingFulfillmentMutationPayloadDto? = null
)

@Serializable
internal data class SaleorPickingFulfillmentCancelResponseDto(
    val orderFulfillmentCancel: SaleorPickingFulfillmentMutationPayloadDto? = null
)

@Serializable
internal data class SaleorPickingFulfillmentUpdateTrackingResponseDto(
    val orderFulfillmentUpdateTracking: SaleorPickingFulfillmentMutationPayloadDto? = null
)
