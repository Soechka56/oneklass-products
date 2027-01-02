package ru.oneklass.products.feature.picking.impl.data.mapper

import java.util.Locale
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillmentRecord
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingOrderDto

internal object SaleorPickingStatusMapper {
    private const val META_ORDER_STATUS: String = "oneklass_order_status"
    private const val META_STATUS_ALIAS: String = "oneklass_status"
    private const val META_PICKUP_READY: String = "oneklass_pickup_ready"
    private const val FULFILLMENT_WAITING_APPROVAL: String = "WAITING_FOR_APPROVAL"

    fun resolveFulfillmentType(dto: SaleorPickingOrderDto): FulfillmentType {
        val deliveryType = dto.deliveryMethod?.typeName?.trim()
        return when {
            deliveryType.equals("Warehouse", ignoreCase = true) -> FulfillmentType.PICKUP
            deliveryType.equals("ShippingMethod", ignoreCase = true) -> FulfillmentType.DELIVERY
            !dto.collectionPointName.isNullOrBlank() && dto.shippingMethodName.isNullOrBlank() -> FulfillmentType.PICKUP
            else -> FulfillmentType.DELIVERY
        }
    }

    /**
     * Правила маппинга совпадают с `feature:orders` для единого статуса заказа у покупателя и сотрудника.
     */
    fun resolveOrderStatus(
        dto: SaleorPickingOrderDto,
        fulfillmentType: FulfillmentType,
        fulfillments: List<PickingFulfillmentRecord>
    ): OrderStatus {
        val explicitMetaStatus = metadataValue(dto, META_ORDER_STATUS) ?: metadataValue(dto, META_STATUS_ALIAS)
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

    private fun resolveFulfilledStatus(dto: SaleorPickingOrderDto, fulfillmentType: FulfillmentType): OrderStatus {
        val pickupReady = metadataValue(dto, META_PICKUP_READY).equals("true", ignoreCase = true)
        return when {
            fulfillmentType == FulfillmentType.PICKUP && pickupReady -> OrderStatus.Ready
            fulfillmentType == FulfillmentType.PICKUP -> OrderStatus.Issued
            else -> OrderStatus.Delivered
        }
    }

    private fun metadataValue(dto: SaleorPickingOrderDto, key: String): String? = dto.metadata
        .orEmpty()
        .firstOrNull { it?.key?.trim().equals(key, ignoreCase = true) }
        ?.value
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}
