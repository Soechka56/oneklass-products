package ru.oneklass.products.feature.stock.impl.data.mapper

import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.feature.stock.api.domain.model.StockAccessDeniedException
import ru.oneklass.products.feature.stock.api.domain.model.StockAmount
import ru.oneklass.products.feature.stock.api.domain.model.StockBatchSource
import ru.oneklass.products.feature.stock.api.domain.model.StockInventoryPage
import ru.oneklass.products.feature.stock.api.domain.model.StockNetworkException
import ru.oneklass.products.feature.stock.api.domain.model.StockPosition
import ru.oneklass.products.feature.stock.api.domain.model.StockUnavailableException
import ru.oneklass.products.feature.stock.api.domain.model.StockWarehouseInfo
import ru.oneklass.products.feature.stock.impl.data.dto.SaleorStockConnectionDto
import ru.oneklass.products.feature.stock.impl.data.dto.SaleorStockNodeDto
import ru.oneklass.products.feature.stock.impl.data.dto.SaleorStockWarehouseDto
import ru.oneklass.products.feature.stock.impl.data.dto.SaleorStocksResponseDto
import ru.oneklass.products.feature.stock.impl.data.dto.SaleorWarehousesResponseDto

internal object SaleorStockMapper {
    const val SALEOR_CHANNEL_QUANTITY_CAP: Int = 50

    fun mapInventoryPage(
        response: SaleorStocksResponseDto,
        storeId: StoreId,
        afterCursor: String?
    ): StockInventoryPage {
        val connection = response.stocks ?: failUnavailable("Saleor stocks connection is null")
        val (hasNextPage, endCursor, totalCount) = validateConnectionMeta(connection, afterCursor)
        val edges = connection.edges ?: failUnavailable("Saleor stocks edges must not be null")

        val uniqueByVariant = LinkedHashMap<String, StockPosition>(edges.size)
        val warehousesById = LinkedHashMap<String, StockWarehouseInfo>()
        for (edge in edges) {
            val node = edge?.node ?: failUnavailable("Saleor stock edge node is null")
            val position = mapPosition(node)
            position.warehouse?.let { warehousesById.putIfAbsent(it.warehouseId, it) }
            val existing = uniqueByVariant[position.variantId]
            if (existing == null || matchesRequestedWarehouse(position.warehouse, storeId)) {
                uniqueByVariant[position.variantId] = position
            }
        }
        return StockInventoryPage(
            storeId = storeId,
            items = uniqueByVariant.values.toList(),
            warehouses = warehousesById.values.toList(),
            nextCursor = endCursor,
            hasNextPage = hasNextPage,
            totalCount = totalCount,
            // Saleor не ограничивает выдачу складов внутри одного канала — изоляция по складу не обеспечена сервером.
            isServerWarehouseIsolationEnforced = false
        )
    }

    fun mapPosition(node: SaleorStockNodeDto): StockPosition {
        val stockId = node.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: failUnavailable("Saleor stock is missing id")
        val variant = node.productVariant
            ?: failUnavailable("Saleor stock is missing productVariant")
        val variantId = variant.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: failUnavailable("Saleor stock variant is missing id")
        val product = variant.product
            ?: failUnavailable("Saleor stock variant is missing product")
        val productId = product.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: failUnavailable("Saleor stock product is missing id")
        val productName = product.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: failUnavailable("Saleor stock product is missing name")

        val onHand = mapOptionalAmount(node.quantity, "quantity")
        val allocated = mapOptionalAmount(node.quantityAllocated, "quantityAllocated")
        val reserved = mapOptionalAmount(node.quantityReserved, "quantityReserved")
        val totalReserved = computeTotalReserved(allocated = allocated, reserved = reserved)
        val available = computeAvailable(onHand = onHand, totalReserved = totalReserved)
        val channelQty = variant.quantityAvailable?.let { qty -> mapExactAmount(qty, "quantityAvailable") }
        val isCapped = channelQty != null && channelQty.value >= SALEOR_CHANNEL_QUANTITY_CAP

        return StockPosition(
            stockId = stockId,
            variantId = variantId,
            productId = productId,
            productName = productName,
            variantName = variant.name?.trim()?.takeIf { it.isNotEmpty() },
            sku = variant.sku?.trim()?.takeIf { it.isNotEmpty() },
            thumbnailUrl = product.thumbnail?.url?.trim()?.takeIf { it.isNotEmpty() },
            warehouse = mapWarehouse(node.warehouse),
            onHand = onHand,
            allocated = allocated,
            reserved = reserved,
            totalReserved = totalReserved,
            available = available,
            channelQuantityAvailable = channelQty,
            isChannelQuantityCapped = isCapped,
            batchSource = StockBatchSource.Unsupported(StockBatchSource.SALEOR_UNSUPPORTED_REASON)
        )
    }

    fun mapWarehouses(response: SaleorWarehousesResponseDto): List<StockWarehouseInfo> {
        val edges = response.warehouses?.edges
            ?: failUnavailable("Saleor warehouses edges must not be null")
        val unique = LinkedHashMap<String, StockWarehouseInfo>(edges.size)
        for (edge in edges) {
            val warehouse = mapWarehouse(edge?.node) ?: continue
            unique.putIfAbsent(warehouse.warehouseId, warehouse)
        }
        return unique.values.toList()
    }

    fun mapNetworkError(error: SaleorNetworkError): Throwable = when (error) {
        is SaleorNetworkError.Unauthorized ->
            StockAccessDeniedException("Unauthorized Saleor stock request", errorCode = error.code)
        is SaleorNetworkError.Forbidden ->
            StockAccessDeniedException("Forbidden Saleor stock request", errorCode = error.code)
        SaleorNetworkError.Timeout -> StockNetworkException("Saleor stock request timed out")
        SaleorNetworkError.NetworkUnavailable -> StockNetworkException("Network unavailable while reading stock")
        is SaleorNetworkError.RateLimited -> StockNetworkException(
            message = "Saleor stock rate limited",
            retryAfterSeconds = error.retryAfterSeconds
        )
        is SaleorNetworkError.ServerError -> StockNetworkException(
            message = "Saleor server error HTTP ${error.statusCode}",
            statusCode = error.statusCode
        )
        is SaleorNetworkError.HttpClientError ->
            StockUnavailableException("Saleor HTTP error ${error.statusCode}")
        SaleorNetworkError.InvalidJson,
        SaleorNetworkError.EmptyData -> StockUnavailableException("Invalid Saleor stock response")
        is SaleorNetworkError.GraphQlErrors -> StockUnavailableException(
            message = error.errors.firstOrNull()?.safeMessage?.ifBlank { "Saleor GraphQL error" }
                ?: "Saleor GraphQL error",
            errorCode = error.errors.firstOrNull()?.code
        )
        is SaleorNetworkError.MutationErrors -> StockUnavailableException(
            message = error.errors.firstOrNull()?.safeMessage?.ifBlank { "Saleor error" } ?: "Saleor error",
            errorCode = error.errors.firstOrNull()?.code
        )
    }

    private fun validateConnectionMeta(
        connection: SaleorStockConnectionDto,
        afterCursor: String?
    ): Triple<Boolean, String?, Int?> {
        val pageInfo = connection.pageInfo ?: failUnavailable("Saleor stocks pageInfo is null")
        val hasNextPage = pageInfo.hasNextPage ?: failUnavailable("Saleor hasNextPage is null")
        val endCursor = pageInfo.endCursor?.takeIf { it.isNotEmpty() }
        if (hasNextPage && endCursor == null) {
            failUnavailable("Saleor stocks missing endCursor when hasNextPage is true")
        }
        if (hasNextPage && endCursor == afterCursor) {
            failUnavailable("Saleor stocks pagination cursor loop detected")
        }
        val totalCount = connection.totalCount
        if (totalCount != null && totalCount < 0) {
            failUnavailable("Saleor stocks totalCount must be non-negative")
        }
        return Triple(hasNextPage, endCursor, totalCount)
    }

    private fun mapOptionalAmount(raw: Int?, fieldName: String): StockAmount =
        if (raw == null) StockAmount.Unknown else mapExactAmount(raw, fieldName)

    private fun mapExactAmount(raw: Int, fieldName: String): StockAmount.Exact {
        if (raw < 0) {
            failUnavailable("Saleor stock field '$fieldName' must be non-negative: $raw")
        }
        return StockAmount.Exact(raw)
    }

    private fun computeTotalReserved(allocated: StockAmount, reserved: StockAmount): StockAmount = when {
        allocated is StockAmount.Exact && reserved is StockAmount.Exact ->
            StockAmount.Exact(safeAddNonNegative(allocated.value, reserved.value))
        allocated is StockAmount.Exact -> allocated
        reserved is StockAmount.Exact -> reserved
        else -> StockAmount.Unknown
    }

    private fun computeAvailable(onHand: StockAmount, totalReserved: StockAmount): StockAmount = when {
        // Недостающие данные об остатке или резерве не заменяются нулём и не подменяются channelQuantityAvailable.
        onHand !is StockAmount.Exact -> StockAmount.Unknown
        onHand.value == 0 -> StockAmount.Exact(0)
        totalReserved is StockAmount.Exact -> StockAmount.Exact((onHand.value - totalReserved.value).coerceAtLeast(0))
        else -> StockAmount.Unknown
    }

    private fun safeAddNonNegative(left: Int, right: Int): Int = try {
        Math.addExact(left, right)
    } catch (overflow: ArithmeticException) {
        failUnavailable("Saleor stock reservation overflow", cause = overflow)
    }

    private fun mapWarehouse(dto: SaleorStockWarehouseDto?): StockWarehouseInfo? {
        val id = dto?.id?.trim()?.takeIf { it.isNotEmpty() }
        val name = dto?.name?.trim()?.takeIf { it.isNotEmpty() }
        return if (id != null && name != null) {
            StockWarehouseInfo(
                warehouseId = id,
                name = name,
                slug = dto.slug?.trim()?.takeIf { it.isNotEmpty() }
            )
        } else {
            null
        }
    }

    private fun matchesRequestedWarehouse(warehouse: StockWarehouseInfo?, storeId: StoreId): Boolean =
        warehouse != null && (warehouse.slug == storeId.value || warehouse.warehouseId == storeId.value)

    private fun failUnavailable(message: String, cause: Throwable? = null): Nothing =
        throw StockUnavailableException(message = message, cause = cause)
}
