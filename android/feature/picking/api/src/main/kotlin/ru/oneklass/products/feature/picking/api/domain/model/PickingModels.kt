package ru.oneklass.products.feature.picking.api.domain.model

import java.io.IOException
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.StoreId

/**
 * Уровень серверной изоляции прав сотрудника в Saleor.
 * Права `PermissionGroup` и `accessibleChannels` ограничивают доступ только по каналу (`Channel`),
 * а не по физическому складу (`Warehouse`).
 */
enum class PickingIsolationScope {
    CHANNEL_ONLY
}

/** Явная матрица операций сборки, подтверждённых и неподдерживаемых сервером Saleor. */
data class PickingServerCapabilities(
    val serverIsolationScope: PickingIsolationScope = PickingIsolationScope.CHANNEL_ONLY,
    val isServerWarehouseIsolationEnforced: Boolean = false,
    val canReadOrderQueue: Boolean = true,
    val canReadOrderDetails: Boolean = true,
    val canFulfillOrder: Boolean = true,
    val canApproveFulfillment: Boolean = true,
    val canCancelFulfillment: Boolean = true,
    val canUpdateTracking: Boolean = true,
    val canClaimTaskAtomically: Boolean = false,
    val canScanBarcodePerPack: Boolean = false,
    val canTrackBatchesAndExpiry: Boolean = false,
    val canRecordShortageReview: Boolean = false,
    val canVerifyPickupCode: Boolean = false,
    val canDispatchPartnerCourier: Boolean = false
) {
    companion object {
        /** Подтверждённый профиль возможностей живой схемы Saleor 3.20+. */
        val SALEOR_DEFAULT: PickingServerCapabilities = PickingServerCapabilities()
    }
}

/** Сведения о складе Saleor, связанные с заказом, аллокацией или отгрузкой. */
data class PickingWarehouseRef(val warehouseId: String, val name: String, val slug: String? = null) {
    init {
        require(warehouseId.isNotBlank()) { "warehouseId must not be blank" }
        require(name.isNotBlank()) { "Warehouse name must not be blank" }
    }
}

/** Аллокация строки заказа на конкретный склад в Saleor. */
data class PickingLineAllocation(val warehouse: PickingWarehouseRef, val quantity: Int) {
    init {
        require(quantity >= 0) { "Allocation quantity must be non-negative: $quantity" }
    }
}

/** Серверная запись отгрузки заказа (`Saleor Fulfillment`). */
data class PickingFulfillmentRecord(
    val fulfillmentId: String,
    val status: String,
    val trackingNumber: String? = null,
    val createdAtIso: String? = null,
    val warehouse: PickingWarehouseRef? = null
) {
    init {
        require(fulfillmentId.isNotBlank()) { "fulfillmentId must not be blank" }
    }
}

/** Распределение количества отгружаемой строки по конкретному складу для `orderFulfill`. */
data class PickingFulfillLineStock(val warehouseId: String, val quantity: Int) {
    init {
        require(warehouseId.isNotBlank()) { "warehouseId must not be blank" }
        require(quantity > 0) { "Fulfill quantity must be positive: $quantity" }
    }
}

/** Позиция запроса серверной отгрузки Saleor (`OrderFulfillLineInput`). */
data class PickingFulfillLineRequest(val orderLineId: String, val stocks: List<PickingFulfillLineStock>) {
    init {
        require(orderLineId.isNotBlank()) { "orderLineId must not be blank" }
        require(stocks.isNotEmpty()) { "Fulfill line stocks must not be empty" }
    }
}

/** Запрос подтверждения отгрузки заказа в Saleor (`orderFulfill`). */
data class PickingFulfillRequest(
    val orderId: String,
    val lines: List<PickingFulfillLineRequest>,
    val notifyCustomer: Boolean = true,
    val allowStockToBeExceeded: Boolean = false,
    val trackingNumber: String? = null
) {
    init {
        require(orderId.isNotBlank()) { "orderId must not be blank" }
        require(lines.isNotEmpty()) { "Fulfill lines must not be empty" }
    }
}

/** Сводка заказа в очереди сборки сотрудника (использует тот же серверный `Order.id`, что и покупатель). */
data class PickingOrderSummary(
    val orderId: String,
    val orderNumber: String,
    val storeId: StoreId,
    val channelSlug: String,
    val status: OrderStatus,
    val fulfillmentType: FulfillmentType,
    val createdAtIso: String,
    val isPaid: Boolean,
    val paymentStatus: String? = null,
    val total: Money,
    val lineCount: Int? = null,
    val collectionPointName: String? = null,
    val shippingMethodName: String? = null,
    val warehouse: PickingWarehouseRef? = null,
    val fulfillments: List<PickingFulfillmentRecord> = emptyList(),
    val serverIsolationScope: PickingIsolationScope = PickingIsolationScope.CHANNEL_ONLY,
    val isServerWarehouseIsolationEnforced: Boolean = false
) {
    init {
        require(orderId.isNotBlank()) { "orderId must not be blank" }
        require(orderNumber.isNotBlank()) { "orderNumber must not be blank" }
        require(channelSlug.isNotBlank()) { "channelSlug must not be blank" }
        require(createdAtIso.isNotBlank()) { "createdAtIso must not be blank" }
        require(lineCount == null || lineCount >= 0) { "lineCount must be non-negative" }
    }

    /** Проверяет строгое совпадение канала заказа с запрошенной точкой [expectedStoreId]. */
    fun belongsToStore(expectedStoreId: StoreId): Boolean =
        storeId == expectedStoreId && channelSlug == expectedStoreId.value
}

/** Позиция состава заказа для листа сборки. Без подтверждённого источника партия и срок годности всегда `null`. */
data class PickingOrderLine(
    val lineId: String,
    val productName: String,
    val variantName: String? = null,
    val sku: String? = null,
    val variantId: String? = null,
    val orderedQuantity: Int,
    val fulfilledQuantity: Int = 0,
    val quantityToFulfill: Int = (orderedQuantity - fulfilledQuantity).coerceAtLeast(0),
    val allocations: List<PickingLineAllocation> = emptyList(),
    val batchNumber: String? = null,
    val expiryDateIso: String? = null
) {
    init {
        require(lineId.isNotBlank()) { "lineId must not be blank" }
        require(productName.isNotBlank()) { "productName must not be blank" }
        require(orderedQuantity > 0) { "orderedQuantity must be positive: $orderedQuantity" }
        require(fulfilledQuantity >= 0) { "fulfilledQuantity must be non-negative: $fulfilledQuantity" }
        require(quantityToFulfill >= 0) { "quantityToFulfill must be non-negative: $quantityToFulfill" }
    }
}

/** Полные сведения о задании на сборку с составом, отгрузками и матрицей возможностей сервера. */
data class PickingOrderDetails(
    val summary: PickingOrderSummary,
    val lines: List<PickingOrderLine>,
    val fulfillments: List<PickingFulfillmentRecord> = summary.fulfillments,
    val trackingNumbers: List<String> = fulfillments.mapNotNull { it.trackingNumber }.distinct(),
    val capabilities: PickingServerCapabilities = PickingServerCapabilities.SALEOR_DEFAULT
) {
    val orderId: String
        get() = summary.orderId

    val orderNumber: String
        get() = summary.orderNumber

    val storeId: StoreId
        get() = summary.storeId

    val status: OrderStatus
        get() = summary.status

    val fulfillmentType: FulfillmentType
        get() = summary.fulfillmentType
}

/** Страница очереди сборки канала с серверным курсором пагинации и явной областью изоляции. */
data class PickingQueuePage(
    val storeId: StoreId,
    val items: List<PickingOrderSummary>,
    val nextCursor: String?,
    val hasNextPage: Boolean,
    val totalCount: Int? = null,
    val serverIsolationScope: PickingIsolationScope = PickingIsolationScope.CHANNEL_ONLY,
    val isServerWarehouseIsolationEnforced: Boolean = false,
    val capabilities: PickingServerCapabilities = PickingServerCapabilities.SALEOR_DEFAULT
) {
    init {
        require(totalCount == null || totalCount >= 0) { "totalCount must be non-negative" }
        require(!hasNextPage || !nextCursor.isNullOrBlank()) {
            "nextCursor is required when hasNextPage is true"
        }
    }
}

/** Отказ доступа к очереди или карточке сборки (роль, чужой канал или серверный `PermissionDenied`). */
class PickingAccessDeniedException(message: String, val errorCode: String? = null) : SecurityException(message)

/** Временная сетевая ошибка чтения очереди или карточки сборки. */
class PickingNetworkException(message: String, val statusCode: Int? = null, val retryAfterSeconds: Long? = null) :
    IOException(message)

/** Ошибка недоступности задания или некорректного ответа внешнего сервера. */
class PickingUnavailableException(message: String, val errorCode: String? = null, cause: Throwable? = null) :
    IllegalStateException(message, cause)
