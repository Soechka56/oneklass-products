package ru.oneklass.products.feature.orders.impl.data.mapper

import java.util.Locale
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyState
import ru.oneklass.products.feature.orders.api.domain.model.OrderFulfillmentInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentState
import ru.oneklass.products.feature.orders.api.domain.model.OrderPickupReadiness
import ru.oneklass.products.feature.orders.impl.data.dto.SaleorOrderDto

internal object SaleorOrderStatusMapper {
    private const val META_DOMAIN_STATUS: String = "oneklass_order_status"
    private const val META_PICKUP_READY: String = "oneklass_pickup_ready"
    private const val FULFILLMENT_WAITING_APPROVAL: String = "WAITING_FOR_APPROVAL"

    fun resolveFulfillmentType(dto: SaleorOrderDto): FulfillmentType {
        val deliveryType = dto.deliveryMethod?.typeName?.trim()
        return when {
            deliveryType.equals("Warehouse", ignoreCase = true) -> FulfillmentType.PICKUP
            deliveryType.equals("ShippingMethod", ignoreCase = true) -> FulfillmentType.DELIVERY
            !dto.collectionPointName.isNullOrBlank() && dto.shippingMethodName.isNullOrBlank() -> FulfillmentType.PICKUP
            else -> FulfillmentType.DELIVERY
        }
    }

    /**
     * Сопоставляет серверный статус Saleor и подтверждённые отгрузки с доменным [OrderStatus].
     * Оплата (`isPaid`/`paymentStatus`) намеренно не влияет на статус сборки и готовность к выдаче.
     */
    fun resolveOrderStatus(
        dto: SaleorOrderDto,
        fulfillmentType: FulfillmentType,
        fulfillments: List<OrderFulfillmentInfo>
    ): OrderStatus {
        val explicitMetaStatus = metadataValue(dto, META_DOMAIN_STATUS)
        if (explicitMetaStatus != null) {
            return OrderStatus.fromCanonicalCode(explicitMetaStatus)
        }

        val normalizedStatus = dto.status?.trim().orEmpty().uppercase(Locale.ROOT)
        val hasPendingApproval = fulfillments.any {
            it.status.equals(FULFILLMENT_WAITING_APPROVAL, ignoreCase = true)
        }
        return when {
            normalizedStatus == "CANCELED" || normalizedStatus == "EXPIRED" -> OrderStatus.Cancelled
            hasPendingApproval -> OrderStatus.NeedsReview
            normalizedStatus == "UNCONFIRMED" || normalizedStatus == "UNFULFILLED" -> OrderStatus.Placed
            normalizedStatus == "PARTIALLY_FULFILLED" -> OrderStatus.Picking
            normalizedStatus == "FULFILLED" -> resolveFulfilledStatus(dto, fulfillmentType)
            else -> OrderStatus.Unknown(dto.status?.trim().orEmpty())
        }
    }

    fun resolvePaymentState(dto: SaleorOrderDto): OrderPaymentState {
        val raw = dto.paymentStatus?.trim().orEmpty().uppercase(Locale.ROOT)
        return when (raw) {
            "NOT_CHARGED" -> resolveUnchargedFallback(dto)
            "PENDING" -> OrderPaymentState.PENDING
            "PARTIALLY_CHARGED" -> OrderPaymentState.PARTIALLY_PAID
            "FULLY_CHARGED" -> OrderPaymentState.PAID
            "PARTIALLY_REFUNDED" -> OrderPaymentState.PARTIALLY_REFUNDED
            "FULLY_REFUNDED" -> OrderPaymentState.REFUNDED
            "REFUSED" -> OrderPaymentState.REFUSED
            "CANCELLED", "CANCELED" -> OrderPaymentState.CANCELLED
            "" -> resolveChargeStatusFallback(dto)
            else -> OrderPaymentState.UNKNOWN
        }
    }

    fun resolveAssemblyInfo(
        status: OrderStatus,
        totalOrderedQuantity: Int,
        totalFulfilledQuantity: Int,
        fulfillments: List<OrderFulfillmentInfo>
    ): OrderAssemblyInfo {
        val assemblyState = when (status) {
            OrderStatus.Placed -> OrderAssemblyState.NOT_STARTED
            OrderStatus.Picking -> OrderAssemblyState.IN_PROGRESS
            OrderStatus.NeedsReview -> OrderAssemblyState.AWAITING_REVIEW
            OrderStatus.Ready,
            OrderStatus.Issued,
            OrderStatus.InDelivery,
            OrderStatus.Delivered -> OrderAssemblyState.COMPLETED
            OrderStatus.Cancelled -> OrderAssemblyState.CANCELLED
            is OrderStatus.Unknown -> OrderAssemblyState.UNKNOWN
        }
        return OrderAssemblyInfo(
            state = assemblyState,
            totalOrderedQuantity = totalOrderedQuantity,
            totalFulfilledQuantity = totalFulfilledQuantity,
            fulfillments = fulfillments
        )
    }

    fun resolvePickupReadiness(status: OrderStatus, fulfillmentType: FulfillmentType): OrderPickupReadiness =
        if (fulfillmentType != FulfillmentType.PICKUP) {
            OrderPickupReadiness.NOT_APPLICABLE
        } else {
            when (status) {
                OrderStatus.Placed,
                OrderStatus.Picking,
                OrderStatus.NeedsReview,
                OrderStatus.Cancelled -> OrderPickupReadiness.NOT_READY
                OrderStatus.Ready -> OrderPickupReadiness.READY_FOR_PICKUP
                OrderStatus.Issued -> OrderPickupReadiness.ISSUED
                OrderStatus.InDelivery,
                OrderStatus.Delivered,
                is OrderStatus.Unknown -> OrderPickupReadiness.UNKNOWN
            }
        }

    private fun resolveFulfilledStatus(dto: SaleorOrderDto, fulfillmentType: FulfillmentType): OrderStatus {
        val explicitPickupReady = metadataValue(dto, META_PICKUP_READY).equals("true", ignoreCase = true)
        return when {
            fulfillmentType == FulfillmentType.PICKUP && explicitPickupReady -> OrderStatus.Ready
            fulfillmentType == FulfillmentType.PICKUP -> OrderStatus.Issued
            else -> OrderStatus.Delivered
        }
    }

    private fun resolveUnchargedFallback(dto: SaleorOrderDto): OrderPaymentState =
        if (dto.chargeStatus.equals("FULL", ignoreCase = true) || dto.isPaid == true) {
            OrderPaymentState.PAID
        } else {
            OrderPaymentState.UNPAID
        }

    private fun resolveChargeStatusFallback(dto: SaleorOrderDto): OrderPaymentState =
        when (dto.chargeStatus?.trim().orEmpty().uppercase(Locale.ROOT)) {
            "FULL", "OVERCHARGED" -> OrderPaymentState.PAID
            "PARTIAL" -> OrderPaymentState.PARTIALLY_PAID
            "NONE" -> if (dto.isPaid == true) OrderPaymentState.PAID else OrderPaymentState.UNPAID
            else -> if (dto.isPaid == true) OrderPaymentState.PAID else OrderPaymentState.UNKNOWN
        }

    private fun metadataValue(dto: SaleorOrderDto, key: String): String? = dto.metadata
        .orEmpty()
        .firstOrNull { it?.key?.trim().equals(key, ignoreCase = true) }
        ?.value
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}
