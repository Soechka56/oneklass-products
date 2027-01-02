package ru.oneklass.products.feature.orders.api.domain.model

import java.io.IOException
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary

/** Дополнительные метаданные элемента страницы истории заказов для отображения в списке. */
data class OrderHistoryItemMeta(
    val displayNumber: String? = null,
    val createdAtIso: String? = null,
    val lineCount: Int? = null,
    val storeName: String? = null
) {
    init {
        require(lineCount == null || lineCount >= 0) { "Line count must be non-negative" }
    }
}

/** Страница истории заказов покупателя с серверным курсором пагинации. */
data class OrderHistoryPage(
    val items: List<OrderSummary>,
    val nextCursor: String?,
    val hasNextPage: Boolean,
    val totalCount: Int? = null,
    val metadataByOrderId: Map<String, OrderHistoryItemMeta> = emptyMap()
) {
    init {
        require(totalCount == null || totalCount >= 0) { "Total count must be non-negative" }
        require(!hasNextPage || !nextCursor.isNullOrBlank()) {
            "nextCursor is required when hasNextPage is true"
        }
    }
}

/** Отображаемая позиция состава заказа. */
data class OrderLineItem(
    val lineId: String,
    val variantId: String? = null,
    val productName: String,
    val variantName: String? = null,
    val thumbnailUrl: String? = null,
    val orderedQuantity: Int,
    val fulfilledQuantity: Int = 0,
    val unitPrice: Money,
    val undiscountedUnitPrice: Money? = null,
    val totalPrice: Money,
    val undiscountedTotalPrice: Money? = null
) {
    init {
        require(lineId.isNotBlank()) { "Order line ID must not be blank" }
        require(productName.isNotBlank()) { "Product name must not be blank" }
        require(orderedQuantity > 0) { "Ordered quantity must be positive" }
        require(fulfilledQuantity >= 0) { "Fulfilled quantity must be non-negative" }
    }
}

/** Отдельное состояние оплаты заказа, не смешиваемое со сборкой и готовностью к выдаче. */
enum class OrderPaymentState {
    UNPAID,
    PENDING,
    PARTIALLY_PAID,
    PAID,
    PARTIALLY_REFUNDED,
    REFUNDED,
    REFUSED,
    CANCELLED,
    UNKNOWN
}

/** Сведения об оплате заказа, подтверждённые сервером Saleor. */
data class OrderPaymentInfo(
    val state: OrderPaymentState,
    val rawPaymentStatus: String? = null,
    val chargeStatus: String? = null,
    val authorizeStatus: String? = null,
    val isPaid: Boolean = false,
    val totalCharged: Money? = null,
    val totalAuthorized: Money? = null,
    val totalBalance: Money? = null
)

/** Отдельное состояние сборки (комплектации) заказа на точке. */
enum class OrderAssemblyState {
    NOT_STARTED,
    IN_PROGRESS,
    AWAITING_REVIEW,
    COMPLETED,
    CANCELLED,
    UNKNOWN
}

/** Серверная запись отгрузки/сборки (Saleor Fulfillment). */
data class OrderFulfillmentInfo(
    val fulfillmentId: String,
    val status: String,
    val warehouseName: String? = null,
    val trackingNumber: String? = null,
    val createdAtIso: String? = null
)

/** Сведения о сборке заказа, отделённые от оплаты и выдачи. */
data class OrderAssemblyInfo(
    val state: OrderAssemblyState,
    val totalOrderedQuantity: Int,
    val totalFulfilledQuantity: Int,
    val fulfillments: List<OrderFulfillmentInfo> = emptyList()
) {
    init {
        require(totalOrderedQuantity >= 0) { "Total ordered quantity must be non-negative" }
        require(totalFulfilledQuantity >= 0) { "Total fulfilled quantity must be non-negative" }
    }
}

/** Отдельный признак готовности самовывоза к выдаче покупателю. */
enum class OrderPickupReadiness {
    NOT_APPLICABLE,
    NOT_READY,
    READY_FOR_PICKUP,
    ISSUED,
    UNKNOWN
}

/** Источник подтверждённого статуса доставки заказа. */
enum class DeliveryStatusSource {
    SALEOR_FULFILLMENT,
    B2B_PARTNER_CONFIRMED,
    NONE
}

/** Сведения о связанной заявке и подтверждённых сервером статусах доставки. */
data class OrderDeliveryPartnerClaim(
    val claimId: String? = null,
    val partnerName: String? = null,
    val trackingNumbers: List<String> = emptyList(),
    val confirmedFulfillmentStatuses: List<String> = emptyList(),
    val statusSource: DeliveryStatusSource = DeliveryStatusSource.NONE
)

/** Сведения о способе получения, точке выдачи и доставке заказа. */
data class OrderDeliveryInfo(
    val fulfillmentType: FulfillmentType,
    val storeId: StoreId,
    val storeName: String? = null,
    val shippingMethodName: String? = null,
    val shippingAddressSummary: String? = null,
    val shippingPrice: Money? = null,
    val trackingNumbers: List<String> = emptyList(),
    val partnerClaim: OrderDeliveryPartnerClaim? = null
)

/** Изменение позиции при недоборе на сборке, подтверждённое сервером. */
data class OrderShortageLineDiff(
    val lineId: String,
    val productName: String,
    val orderedQuantity: Int,
    val availableQuantity: Int,
    val originalLineTotal: Money? = null,
    val recalculatedLineTotal: Money? = null,
    val reason: String? = null
) {
    init {
        require(lineId.isNotBlank()) { "Shortage line ID must not be blank" }
        require(productName.isNotBlank()) { "Product name must not be blank" }
        require(orderedQuantity > 0) { "Ordered quantity must be positive" }
        require(availableQuantity >= 0) { "Available quantity must be non-negative" }
    }
}

/** Предложение пересчёта состава и суммы заказа при недоборе (P2). */
data class OrderShortageProposal(
    val changedLines: List<OrderShortageLineDiff>,
    val originalTotal: Money,
    val recalculatedTotal: Money,
    val canAcceptOnServer: Boolean = false,
    val canCancelOnServer: Boolean = false
) {
    /** Возвращает true, если после недобора во всём заказе не остаётся ни одной доступной позиции (P2). */
    fun isCompositionEmpty(lines: List<OrderLineItem> = emptyList()): Boolean = when {
        lines.isNotEmpty() -> {
            val diffByLineId = changedLines.associateBy { it.lineId }
            lines.all { line ->
                val effectiveQuantity = diffByLineId[line.lineId]?.availableQuantity ?: line.orderedQuantity
                effectiveQuantity <= 0
            }
        }
        changedLines.isNotEmpty() -> changedLines.all { it.availableQuantity <= 0 }
        else -> recalculatedTotal.minorUnits <= 0L
    }
}

/** Возможности клиентских действий над заказом, реально поддерживаемые сервером. */
data class OrderServerCapabilities(
    val canRespondToShortage: Boolean = false,
    val canCancelOrder: Boolean = false,
    val canIssuePickupCode: Boolean = false,
    val hasDeliveryPartnerApi: Boolean = false
) {
    companion object {
        /** Честная конфигурация возможностей штатной схемы Saleor 3.20+. */
        val SALEOR_DEFAULT: OrderServerCapabilities = OrderServerCapabilities()
    }
}

/** Полные отображаемые детали заказа покупателя с раздельными осями оплаты, сборки и выдачи. */
data class CustomerOrderDetails(
    val summary: OrderSummary,
    val number: String,
    val createdAtIso: String,
    val updatedAtIso: String? = null,
    val channelSlug: String? = null,
    val subtotal: Money,
    val shippingPrice: Money? = null,
    val undiscountedTotal: Money? = null,
    val total: Money,
    val currency: CurrencyCode,
    val voucherCode: String? = null,
    val customerNote: String? = null,
    val lines: List<OrderLineItem>,
    val delivery: OrderDeliveryInfo,
    val payment: OrderPaymentInfo,
    val assembly: OrderAssemblyInfo,
    val pickupReadiness: OrderPickupReadiness,
    val shortageProposal: OrderShortageProposal? = null,
    val serverIssuedPickupCode: String? = null,
    val capabilities: OrderServerCapabilities = OrderServerCapabilities.SALEOR_DEFAULT
) {
    init {
        require(number.isNotBlank()) { "Order number must not be blank" }
        require(createdAtIso.isNotBlank()) { "Order created timestamp must not be blank" }
    }
}

/** Отказ доступа к заказам; наследует [SecurityException] для совместимости с ViewModel заказов. */
class OrderAccessDeniedException(message: String, val errorCode: String? = null) : SecurityException(message)

/** Временная сетевая ошибка чтения заказов; наследует [IOException] для сохранения списка при обновлении. */
class OrderNetworkException(message: String, val statusCode: Int? = null, val retryAfterSeconds: Long? = null) :
    IOException(message)

/** Ошибка недоступности заказа или некорректного ответа сервера. */
class OrderUnavailableException(message: String, val errorCode: String? = null, cause: Throwable? = null) :
    IllegalStateException(message, cause)

/** Ошибка вызова действия над заказом, которое не поддерживается текущим сервером. */
class OrderUnsupportedActionException(message: String, val actionCode: String? = null) :
    UnsupportedOperationException(message)

/** Ошибка попытки принять пустой состав заказа при полном недоборе (P2). */
class OrderEmptyCompositionException(message: String) : IllegalStateException(message)
