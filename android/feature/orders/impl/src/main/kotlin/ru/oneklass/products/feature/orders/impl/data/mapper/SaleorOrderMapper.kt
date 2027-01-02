package ru.oneklass.products.feature.orders.impl.data.mapper

import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.model.DeliveryStatusSource
import ru.oneklass.products.feature.orders.api.domain.model.OrderAccessDeniedException
import ru.oneklass.products.feature.orders.api.domain.model.OrderDeliveryInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderDeliveryPartnerClaim
import ru.oneklass.products.feature.orders.api.domain.model.OrderFulfillmentInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryItemMeta
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage
import ru.oneklass.products.feature.orders.api.domain.model.OrderLineItem
import ru.oneklass.products.feature.orders.api.domain.model.OrderNetworkException
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderUnavailableException
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.impl.data.dto.SaleorOrderAddressDto
import ru.oneklass.products.feature.orders.impl.data.dto.SaleorOrderConnectionDto
import ru.oneklass.products.feature.orders.impl.data.dto.SaleorOrderDto
import ru.oneklass.products.feature.orders.impl.data.dto.SaleorOrderFulfillmentDto
import ru.oneklass.products.feature.orders.impl.data.dto.SaleorOrderLineDto
import ru.oneklass.products.feature.orders.impl.data.dto.SaleorOrdersHistoryResponseDto

internal object SaleorOrderMapper {
    private const val FALLBACK_STORE_ID: String = "default-channel"

    fun mapHistoryPage(
        response: SaleorOrdersHistoryResponseDto,
        expectedOwnerId: UserId,
        afterCursor: String?
    ): OrderHistoryPage {
        val me = response.me ?: failDenied("Customer session unauthorized on server")
        val serverUserId = me.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: failDenied("Server response is missing authenticated user id")
        if (UserId(serverUserId) != expectedOwnerId) {
            failDenied("Server returned orders for a different account")
        }

        val connection = me.orders ?: failUnavailable("Saleor orders connection is null")
        val (hasNextPage, endCursor, totalCount) = validateConnectionMeta(connection, afterCursor)
        val edges = connection.edges ?: failUnavailable("Saleor orders edges must not be null")

        val uniqueById = LinkedHashMap<String, OrderSummary>(edges.size)
        val metadataById = LinkedHashMap<String, OrderHistoryItemMeta>(edges.size)
        for (edge in edges) {
            val node = edge?.node ?: failUnavailable("Saleor order edge node is null")
            val summary = mapSummary(node, expectedOwnerId)
            // Сохраняем порядок сервера и не допускаем дубликатов по orderId на странице.
            if (uniqueById.putIfAbsent(summary.orderId, summary) == null) {
                metadataById[summary.orderId] = buildHistoryItemMeta(node)
            }
        }
        return OrderHistoryPage(
            items = uniqueById.values.toList(),
            nextCursor = endCursor,
            hasNextPage = hasNextPage,
            totalCount = totalCount,
            metadataByOrderId = metadataById
        )
    }

    fun mapOrderDetails(dto: SaleorOrderDto, expectedOrderId: String, expectedOwnerId: UserId): CustomerOrderDetails {
        val summary = mapSummary(dto, expectedOwnerId)
        if (summary.orderId != expectedOrderId) {
            failDenied("Returned order ID does not match requested order")
        }

        val fulfillments = mapFulfillments(dto.fulfillments.orEmpty())
        val lines = dto.lines.orEmpty().map { lineDto ->
            mapLine(lineDto ?: failUnavailable("Saleor order contains null line"))
        }
        val totalMoney = summary.total
        val subtotalMoney = dto.subtotal?.gross?.let { SaleorOrderMoneyParser.parseOrNull(it, allowNegative = false) }
            ?: totalMoney
        val shippingMoney = dto.shippingPrice?.gross?.let {
            SaleorOrderMoneyParser.parseOrNull(it, allowNegative = false)
        }
        val undiscountedTotal = dto.undiscountedTotal?.gross?.let {
            SaleorOrderMoneyParser.parseOrNull(it, allowNegative = false)
        }

        val paymentInfo = OrderPaymentInfo(
            state = SaleorOrderStatusMapper.resolvePaymentState(dto),
            rawPaymentStatus = dto.paymentStatus?.trim()?.takeIf { it.isNotEmpty() },
            chargeStatus = dto.chargeStatus?.trim()?.takeIf { it.isNotEmpty() },
            authorizeStatus = dto.authorizeStatus?.trim()?.takeIf { it.isNotEmpty() },
            isPaid = dto.isPaid == true,
            totalCharged = dto.totalCharged?.let { SaleorOrderMoneyParser.parseOrNull(it, allowNegative = false) },
            totalAuthorized = dto.totalAuthorized?.let {
                SaleorOrderMoneyParser.parseOrNull(it, allowNegative = false)
            },
            totalBalance = dto.totalBalance?.let { SaleorOrderMoneyParser.parseOrNull(it, allowNegative = true) }
        )

        val assemblyInfo = SaleorOrderStatusMapper.resolveAssemblyInfo(
            status = summary.status,
            totalOrderedQuantity = lines.sumOf { it.orderedQuantity },
            totalFulfilledQuantity = lines.sumOf { it.fulfilledQuantity },
            fulfillments = fulfillments
        )
        val pickupReadiness = SaleorOrderStatusMapper.resolvePickupReadiness(
            status = summary.status,
            fulfillmentType = summary.fulfillment
        )
        val deliveryInfo = buildDeliveryInfo(dto, summary.fulfillment, summary.storeId, shippingMoney, fulfillments)
        val orderNumber = dto.number?.trim()?.takeIf { it.isNotEmpty() } ?: summary.orderId
        val createdIso = dto.created?.trim()?.takeIf { it.isNotEmpty() }
            ?: failUnavailable("Saleor order is missing created timestamp")

        return CustomerOrderDetails(
            summary = summary,
            number = orderNumber,
            createdAtIso = createdIso,
            updatedAtIso = dto.updatedAt?.trim()?.takeIf { it.isNotEmpty() },
            channelSlug = dto.channel?.slug?.trim()?.takeIf { it.isNotEmpty() },
            subtotal = subtotalMoney,
            shippingPrice = shippingMoney,
            undiscountedTotal = undiscountedTotal,
            total = totalMoney,
            currency = totalMoney.currency,
            voucherCode = dto.voucherCode?.trim()?.takeIf { it.isNotEmpty() },
            customerNote = dto.customerNote?.trim()?.takeIf { it.isNotEmpty() },
            lines = lines,
            delivery = deliveryInfo,
            payment = paymentInfo,
            assembly = assemblyInfo,
            pickupReadiness = pickupReadiness
        )
    }

    fun mapNetworkError(error: SaleorNetworkError): Throwable = when (error) {
        is SaleorNetworkError.Unauthorized ->
            OrderAccessDeniedException("Unauthorized Saleor orders request", errorCode = error.code)
        is SaleorNetworkError.Forbidden ->
            OrderAccessDeniedException("Forbidden Saleor orders request", errorCode = error.code)
        SaleorNetworkError.Timeout -> OrderNetworkException("Saleor orders request timed out")
        SaleorNetworkError.NetworkUnavailable -> OrderNetworkException("Network unavailable while reading orders")
        is SaleorNetworkError.RateLimited -> OrderNetworkException(
            message = "Saleor orders rate limited",
            retryAfterSeconds = error.retryAfterSeconds
        )
        is SaleorNetworkError.ServerError -> OrderNetworkException(
            message = "Saleor server error HTTP ${error.statusCode}",
            statusCode = error.statusCode
        )
        is SaleorNetworkError.HttpClientError ->
            OrderUnavailableException("Saleor HTTP error ${error.statusCode}")
        SaleorNetworkError.InvalidJson,
        SaleorNetworkError.EmptyData -> OrderUnavailableException("Invalid Saleor orders response")
        is SaleorNetworkError.GraphQlErrors -> OrderUnavailableException(
            message = error.errors.firstOrNull()?.safeMessage?.ifBlank { "Saleor GraphQL error" }
                ?: "Saleor GraphQL error",
            errorCode = error.errors.firstOrNull()?.code
        )
        is SaleorNetworkError.MutationErrors -> OrderUnavailableException(
            message = error.errors.firstOrNull()?.safeMessage?.ifBlank { "Saleor error" } ?: "Saleor error",
            errorCode = error.errors.firstOrNull()?.code
        )
    }

    private fun validateConnectionMeta(
        connection: SaleorOrderConnectionDto,
        afterCursor: String?
    ): Triple<Boolean, String?, Int?> {
        val pageInfo = connection.pageInfo ?: failUnavailable("Saleor orders pageInfo is null")
        val hasNextPage = pageInfo.hasNextPage ?: failUnavailable("Saleor hasNextPage is null")
        val endCursor = pageInfo.endCursor?.takeIf { it.isNotEmpty() }
        if (hasNextPage && endCursor == null) {
            failUnavailable("Saleor orders missing endCursor when hasNextPage is true")
        }
        if (hasNextPage && endCursor == afterCursor) {
            failUnavailable("Saleor orders pagination cursor loop detected")
        }
        val totalCount = connection.totalCount
        if (totalCount != null && totalCount < 0) {
            failUnavailable("Saleor orders totalCount must be non-negative")
        }
        return Triple(hasNextPage, endCursor, totalCount)
    }

    private fun mapSummary(dto: SaleorOrderDto, expectedOwnerId: UserId): OrderSummary {
        val orderId = dto.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: failUnavailable("Saleor order is missing id")
        val ownerRaw = dto.user?.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: failDenied("Saleor order is missing verified owner id")
        val ownerId = UserId(ownerRaw)
        if (ownerId != expectedOwnerId) {
            failDenied("Saleor order belongs to another customer")
        }

        val fulfillmentType = SaleorOrderStatusMapper.resolveFulfillmentType(dto)
        val fulfillments = mapFulfillments(dto.fulfillments.orEmpty())
        val status = SaleorOrderStatusMapper.resolveOrderStatus(dto, fulfillmentType, fulfillments)
        val total = dto.total?.gross?.let { SaleorOrderMoneyParser.parseOrNull(it, allowNegative = false) }
            ?: failUnavailable("Saleor order is missing total amount")
        val storeId = resolveStoreId(dto, fulfillmentType)

        return OrderSummary(
            orderId = orderId,
            ownerId = ownerId,
            storeId = storeId,
            fulfillment = fulfillmentType,
            status = status,
            total = total
        )
    }

    private fun resolveStoreId(dto: SaleorOrderDto, fulfillmentType: FulfillmentType): StoreId {
        val warehouseId = dto.deliveryMethod?.takeIf {
            fulfillmentType == FulfillmentType.PICKUP && it.typeName.equals("Warehouse", ignoreCase = true)
        }?.let { it.slug?.trim()?.takeIf(String::isNotEmpty) ?: it.id?.trim()?.takeIf(String::isNotEmpty) }
        val fulfillmentWarehouse = dto.fulfillments
            .orEmpty()
            .firstNotNullOfOrNull { item ->
                item?.warehouse?.slug?.trim()?.takeIf(String::isNotEmpty)
                    ?: item?.warehouse?.id?.trim()?.takeIf(String::isNotEmpty)
            }
        val channelSlug = dto.channel?.slug?.trim()?.takeIf(String::isNotEmpty)
        return StoreId(warehouseId ?: fulfillmentWarehouse ?: channelSlug ?: FALLBACK_STORE_ID)
    }

    private fun mapLine(dto: SaleorOrderLineDto): OrderLineItem {
        val lineId = dto.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: failUnavailable("Saleor order line is missing id")
        val productName = dto.productName?.trim()?.takeIf { it.isNotEmpty() }
            ?: failUnavailable("Saleor order line is missing productName")
        val orderedQty = dto.quantity?.takeIf { it > 0 }
            ?: failUnavailable("Saleor order line quantity must be positive")
        val fulfilledQty = dto.quantityFulfilled ?: 0
        if (fulfilledQty < 0) {
            failUnavailable("Saleor order line quantityFulfilled must be non-negative")
        }
        val unitPrice = dto.unitPrice?.gross?.let { SaleorOrderMoneyParser.parseOrNull(it, allowNegative = false) }
            ?: failUnavailable("Saleor order line is missing unitPrice")
        val totalPrice = dto.totalPrice?.gross?.let { SaleorOrderMoneyParser.parseOrNull(it, allowNegative = false) }
            ?: failUnavailable("Saleor order line is missing totalPrice")

        return OrderLineItem(
            lineId = lineId,
            variantId = dto.productVariantId?.trim()?.takeIf { it.isNotEmpty() },
            productName = productName,
            variantName = dto.variantName?.trim()?.takeIf { it.isNotEmpty() },
            thumbnailUrl = dto.thumbnail?.url?.trim()?.takeIf { it.isNotEmpty() },
            orderedQuantity = orderedQty,
            fulfilledQuantity = fulfilledQty,
            unitPrice = unitPrice,
            undiscountedUnitPrice = dto.undiscountedUnitPrice?.gross?.let {
                SaleorOrderMoneyParser.parseOrNull(it, allowNegative = false)
            },
            totalPrice = totalPrice,
            undiscountedTotalPrice = dto.undiscountedTotalPrice?.gross?.let {
                SaleorOrderMoneyParser.parseOrNull(it, allowNegative = false)
            }
        )
    }

    private fun mapFulfillments(raw: List<SaleorOrderFulfillmentDto?>): List<OrderFulfillmentInfo> =
        raw.mapNotNull { item ->
            val id = item?.id?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            OrderFulfillmentInfo(
                fulfillmentId = id,
                status = item.status?.trim().orEmpty(),
                warehouseName = item.warehouse?.name?.trim()?.takeIf { it.isNotEmpty() },
                trackingNumber = item.trackingNumber?.trim()?.takeIf { it.isNotEmpty() },
                createdAtIso = item.created?.trim()?.takeIf { it.isNotEmpty() }
            )
        }

    private fun buildHistoryItemMeta(dto: SaleorOrderDto): OrderHistoryItemMeta {
        val fulfillments = mapFulfillments(dto.fulfillments.orEmpty())
        val lineCount = dto.lines?.count { !it?.id.isNullOrBlank() }
        return OrderHistoryItemMeta(
            displayNumber = dto.number?.trim()?.takeIf { it.isNotEmpty() },
            createdAtIso = dto.created?.trim()?.takeIf { it.isNotEmpty() },
            lineCount = lineCount,
            storeName = resolveStoreName(dto, fulfillments)
        )
    }

    private fun resolveStoreName(dto: SaleorOrderDto, fulfillments: List<OrderFulfillmentInfo>): String? =
        dto.collectionPointName?.trim()?.takeIf { it.isNotEmpty() }
            ?: dto.deliveryMethod?.takeIf { it.typeName.equals("Warehouse", ignoreCase = true) }
                ?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: fulfillments.firstNotNullOfOrNull { it.warehouseName }

    private fun buildDeliveryInfo(
        dto: SaleorOrderDto,
        fulfillmentType: FulfillmentType,
        storeId: StoreId,
        shippingPrice: Money?,
        fulfillments: List<OrderFulfillmentInfo>
    ): OrderDeliveryInfo {
        val storeName = resolveStoreName(dto, fulfillments)
        val shippingMethod = dto.shippingMethodName?.trim()?.takeIf { it.isNotEmpty() }
            ?: dto.deliveryMethod?.takeIf { it.typeName.equals("ShippingMethod", ignoreCase = true) }
                ?.name?.trim()?.takeIf { it.isNotEmpty() }
        val addressSummary = formatAddressSummary(dto.shippingAddress)
        val tracking = fulfillments.mapNotNull { it.trackingNumber?.trim()?.takeIf(String::isNotEmpty) }.distinct()
        val partnerClaim = if (fulfillmentType == FulfillmentType.DELIVERY) {
            val confirmedStatuses = fulfillments
                .mapNotNull { it.status.trim().takeIf(String::isNotEmpty) }
                .distinct()
            val claimId = fulfillments.firstOrNull { it.fulfillmentId.isNotBlank() }?.fulfillmentId
            val hasConfirmedData = fulfillments.isNotEmpty() || tracking.isNotEmpty()
            OrderDeliveryPartnerClaim(
                claimId = claimId,
                partnerName = shippingMethod,
                trackingNumbers = tracking,
                confirmedFulfillmentStatuses = confirmedStatuses,
                statusSource = if (hasConfirmedData) {
                    DeliveryStatusSource.SALEOR_FULFILLMENT
                } else {
                    DeliveryStatusSource.NONE
                }
            )
        } else {
            null
        }
        return OrderDeliveryInfo(
            fulfillmentType = fulfillmentType,
            storeId = storeId,
            storeName = storeName,
            shippingMethodName = shippingMethod,
            shippingAddressSummary = addressSummary,
            shippingPrice = shippingPrice,
            trackingNumbers = tracking,
            partnerClaim = partnerClaim
        )
    }

    private fun formatAddressSummary(address: SaleorOrderAddressDto?): String? {
        val parts = listOfNotNull(
            address?.city?.trim()?.takeIf { it.isNotEmpty() },
            address?.streetAddress1?.trim()?.takeIf { it.isNotEmpty() },
            address?.streetAddress2?.trim()?.takeIf { it.isNotEmpty() }
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    private fun failDenied(message: String): Nothing = throw OrderAccessDeniedException(message)

    private fun failUnavailable(message: String, cause: Throwable? = null): Nothing =
        throw OrderUnavailableException(message = message, cause = cause)
}
