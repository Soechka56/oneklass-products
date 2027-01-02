package ru.oneklass.products.feature.picking.impl.data.mapper

import java.util.Locale
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.feature.picking.api.domain.model.PickingAccessDeniedException
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillmentRecord
import ru.oneklass.products.feature.picking.api.domain.model.PickingIsolationScope
import ru.oneklass.products.feature.picking.api.domain.model.PickingLineAllocation
import ru.oneklass.products.feature.picking.api.domain.model.PickingNetworkException
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderLine
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderSummary
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage
import ru.oneklass.products.feature.picking.api.domain.model.PickingServerCapabilities
import ru.oneklass.products.feature.picking.api.domain.model.PickingUnavailableException
import ru.oneklass.products.feature.picking.api.domain.model.PickingWarehouseRef
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingAllocationDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingFulfillmentDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingOrderConnectionDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingOrderDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingOrderErrorDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingOrderLineDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingQueueResponseDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingWarehouseDto

internal object SaleorPickingMapper {
    private val PERMISSION_ERROR_CODES = setOf(
        "PERMISSION_DENIED",
        "PERMISSIONDENIED",
        "FORBIDDEN",
        "UNAUTHORIZED",
        "UNAUTHENTICATED",
        "INVALID_TOKEN",
        "INVALIDTOKENERROR",
        "EXPIRED_SIGNATURE",
        "EXPIREDSIGNATUREERROR"
    )

    fun mapQueuePage(
        response: SaleorPickingQueueResponseDto,
        expectedStoreId: StoreId,
        afterCursor: String?
    ): PickingQueuePage {
        val connection = response.orders ?: failUnavailable("Saleor orders connection is null")
        val (hasNextPage, endCursor, totalCount) = validateConnectionMeta(connection, afterCursor)
        val edges = connection.edges ?: failUnavailable("Saleor orders edges must not be null")

        val uniqueById = LinkedHashMap<String, PickingOrderSummary>(edges.size)
        for (edge in edges) {
            val node = edge?.node ?: failUnavailable("Saleor order edge node is null")
            val summary = mapSummary(node, expectedStoreId)
            uniqueById.putIfAbsent(summary.orderId, summary)
        }
        return PickingQueuePage(
            storeId = expectedStoreId,
            items = uniqueById.values.toList(),
            nextCursor = endCursor,
            hasNextPage = hasNextPage,
            totalCount = totalCount,
            serverIsolationScope = PickingIsolationScope.CHANNEL_ONLY,
            isServerWarehouseIsolationEnforced = false,
            capabilities = PickingServerCapabilities.SALEOR_DEFAULT
        )
    }

    fun mapOrderDetails(
        dto: SaleorPickingOrderDto,
        expectedStoreId: StoreId,
        expectedOrderId: String? = null
    ): PickingOrderDetails {
        val summary = mapSummary(dto, expectedStoreId)
        if (expectedOrderId != null && summary.orderId != expectedOrderId) {
            failDenied("Returned order ID does not match requested order")
        }
        val lines = dto.lines.orEmpty().map { lineDto ->
            mapLine(lineDto ?: failUnavailable("Saleor order contains null line"))
        }
        return PickingOrderDetails(
            summary = summary.copy(lineCount = lines.size),
            lines = lines,
            fulfillments = summary.fulfillments,
            trackingNumbers = summary.fulfillments.mapNotNull { it.trackingNumber }.distinct(),
            capabilities = PickingServerCapabilities.SALEOR_DEFAULT
        )
    }

    fun mapMutationErrors(errors: List<SaleorPickingOrderErrorDto?>?): Throwable? {
        val valid = errors.orEmpty().filterNotNull()
        if (valid.isEmpty()) return null
        val permissionError = valid.firstOrNull { isPermissionCode(it.code) }
        val target = permissionError ?: valid.first()
        val message = target.message?.trim()?.takeIf { it.isNotEmpty() } ?: "Saleor mutation error"
        val code = target.code?.trim()?.takeIf { it.isNotEmpty() }
        return if (permissionError != null) {
            PickingAccessDeniedException(message = message, errorCode = code)
        } else {
            PickingUnavailableException(message = message, errorCode = code)
        }
    }

    fun mapNetworkError(error: SaleorNetworkError): Throwable = when (error) {
        is SaleorNetworkError.Unauthorized ->
            PickingAccessDeniedException("Unauthorized Saleor picking request", errorCode = error.code)
        is SaleorNetworkError.Forbidden ->
            PickingAccessDeniedException("Forbidden Saleor picking request", errorCode = error.code)
        SaleorNetworkError.Timeout -> PickingNetworkException("Saleor picking request timed out")
        SaleorNetworkError.NetworkUnavailable -> PickingNetworkException("Network unavailable while reading picking")
        is SaleorNetworkError.RateLimited -> PickingNetworkException(
            message = "Saleor picking rate limited",
            retryAfterSeconds = error.retryAfterSeconds
        )
        is SaleorNetworkError.ServerError -> PickingNetworkException(
            message = "Saleor server error HTTP ${error.statusCode}",
            statusCode = error.statusCode
        )
        is SaleorNetworkError.HttpClientError ->
            PickingUnavailableException("Saleor HTTP error ${error.statusCode}")
        SaleorNetworkError.InvalidJson,
        SaleorNetworkError.EmptyData -> PickingUnavailableException("Invalid Saleor picking response")
        is SaleorNetworkError.GraphQlErrors -> mapCodedError(
            codesAndMessages = error.errors.map { it.code to it.safeMessage },
            fallbackMessage = "Saleor GraphQL error"
        )
        is SaleorNetworkError.MutationErrors -> mapCodedError(
            codesAndMessages = error.errors.map { it.code to it.safeMessage },
            fallbackMessage = "Saleor mutation error"
        )
    }

    private fun mapCodedError(codesAndMessages: List<Pair<String?, String>>, fallbackMessage: String): Throwable {
        val permission = codesAndMessages.firstOrNull { (code, _) -> isPermissionCode(code) }
        val target = permission ?: codesAndMessages.firstOrNull()
        val message = target?.second?.ifBlank { fallbackMessage } ?: fallbackMessage
        return if (permission != null) {
            PickingAccessDeniedException(message = message, errorCode = permission.first)
        } else {
            PickingUnavailableException(message = message, errorCode = target?.first)
        }
    }

    private fun isPermissionCode(code: String?): Boolean =
        code?.trim()?.uppercase(Locale.ROOT) in PERMISSION_ERROR_CODES

    private fun validateConnectionMeta(
        connection: SaleorPickingOrderConnectionDto,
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

    private fun mapSummary(dto: SaleorPickingOrderDto, expectedStoreId: StoreId): PickingOrderSummary {
        val orderId = dto.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: failUnavailable("Saleor order is missing id")
        val channelSlug = dto.channel?.slug?.trim()?.takeIf { it.isNotEmpty() }
            ?: failDenied("Saleor order is missing channel slug")
        // Жёсткая проверка канала: заказ из чужого канала отбрасывается fail-closed.
        if (channelSlug != expectedStoreId.value) {
            failDenied("Saleor order channel '$channelSlug' does not match '${expectedStoreId.value}'")
        }
        val orderNumber = dto.number?.trim()?.takeIf { it.isNotEmpty() } ?: orderId
        val createdIso = dto.created?.trim()?.takeIf { it.isNotEmpty() }
            ?: failUnavailable("Saleor order is missing created timestamp")
        val total = dto.total?.gross?.let { SaleorPickingMoneyParser.parseOrNull(it) }
            ?: failUnavailable("Saleor order is missing total amount")
        val fulfillmentType = SaleorPickingStatusMapper.resolveFulfillmentType(dto)
        val fulfillments = mapFulfillments(dto.fulfillments.orEmpty())
        val status = SaleorPickingStatusMapper.resolveOrderStatus(dto, fulfillmentType, fulfillments)
        val deliveryWarehouse = dto.deliveryMethod
            ?.takeIf { it.typeName.equals("Warehouse", ignoreCase = true) }
            ?.let { method -> mapWarehouse(SaleorPickingWarehouseDto(method.id, method.name, method.slug)) }
        return PickingOrderSummary(
            orderId = orderId,
            orderNumber = orderNumber,
            storeId = expectedStoreId,
            channelSlug = channelSlug,
            status = status,
            fulfillmentType = fulfillmentType,
            createdAtIso = createdIso,
            isPaid = dto.isPaid == true,
            paymentStatus = dto.paymentStatus?.trim()?.takeIf { it.isNotEmpty() },
            total = total,
            lineCount = dto.lines?.count { it != null },
            collectionPointName = dto.collectionPointName?.trim()?.takeIf { it.isNotEmpty() },
            shippingMethodName = dto.shippingMethodName?.trim()?.takeIf { it.isNotEmpty() },
            warehouse = deliveryWarehouse ?: fulfillments.firstNotNullOfOrNull { it.warehouse },
            fulfillments = fulfillments,
            serverIsolationScope = PickingIsolationScope.CHANNEL_ONLY,
            isServerWarehouseIsolationEnforced = false
        )
    }

    private fun mapLine(dto: SaleorPickingOrderLineDto): PickingOrderLine {
        val lineId = dto.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: failUnavailable("Saleor order line is missing id")
        val productName = dto.productName?.trim()?.takeIf { it.isNotEmpty() }
            ?: failUnavailable("Saleor order line is missing productName")
        val orderedQty = dto.quantity?.takeIf { it > 0 }
            ?: failUnavailable("Saleor order line quantity must be positive")
        val fulfilledQty = dto.quantityFulfilled ?: 0
        if (fulfilledQty < 0) failUnavailable("Saleor order line quantityFulfilled must be non-negative")
        val toFulfillQty = dto.quantityToFulfill ?: (orderedQty - fulfilledQty).coerceAtLeast(0)
        if (toFulfillQty < 0) failUnavailable("Saleor order line quantityToFulfill must be non-negative")
        // Saleor не предоставляет партии и сроки годности — поля всегда null без подтверждённого источника.
        return PickingOrderLine(
            lineId = lineId,
            productName = productName,
            variantName = dto.variantName?.trim()?.takeIf { it.isNotEmpty() },
            sku = dto.productSku?.trim()?.takeIf { it.isNotEmpty() },
            variantId = dto.productVariantId?.trim()?.takeIf { it.isNotEmpty() },
            orderedQuantity = orderedQty,
            fulfilledQuantity = fulfilledQty,
            quantityToFulfill = toFulfillQty,
            allocations = mapAllocations(dto.allocations.orEmpty()),
            batchNumber = null,
            expiryDateIso = null
        )
    }

    private fun mapAllocations(raw: List<SaleorPickingAllocationDto?>): List<PickingLineAllocation> =
        raw.mapNotNull { allocation ->
            val qty = allocation?.quantity ?: return@mapNotNull null
            if (qty < 0) failUnavailable("Saleor allocation quantity must be non-negative")
            val warehouse = mapWarehouse(allocation.warehouse) ?: return@mapNotNull null
            PickingLineAllocation(warehouse = warehouse, quantity = qty)
        }

    private fun mapFulfillments(raw: List<SaleorPickingFulfillmentDto?>): List<PickingFulfillmentRecord> =
        raw.mapNotNull { item ->
            val id = item?.id?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            PickingFulfillmentRecord(
                fulfillmentId = id,
                status = item.status?.trim().orEmpty(),
                trackingNumber = item.trackingNumber?.trim()?.takeIf { it.isNotEmpty() },
                createdAtIso = item.created?.trim()?.takeIf { it.isNotEmpty() },
                warehouse = mapWarehouse(item.warehouse)
            )
        }

    private fun mapWarehouse(dto: SaleorPickingWarehouseDto?): PickingWarehouseRef? {
        val id = dto?.id?.trim()?.takeIf { it.isNotEmpty() }
        val name = dto?.name?.trim()?.takeIf { it.isNotEmpty() }
        return if (id != null && name != null) {
            PickingWarehouseRef(warehouseId = id, name = name, slug = dto.slug?.trim()?.takeIf { it.isNotEmpty() })
        } else {
            null
        }
    }

    private fun failDenied(message: String): Nothing = throw PickingAccessDeniedException(message)

    private fun failUnavailable(message: String): Nothing = throw PickingUnavailableException(message)
}
