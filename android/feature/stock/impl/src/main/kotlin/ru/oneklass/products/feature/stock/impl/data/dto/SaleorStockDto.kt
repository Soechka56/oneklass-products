package ru.oneklass.products.feature.stock.impl.data.dto

import kotlinx.serialization.Serializable

@Serializable
internal data class SaleorStockWarehouseDto(val id: String? = null, val name: String? = null, val slug: String? = null)

@Serializable
internal data class SaleorStockThumbnailDto(val url: String? = null)

@Serializable
internal data class SaleorStockProductDto(
    val id: String? = null,
    val name: String? = null,
    val thumbnail: SaleorStockThumbnailDto? = null
)

@Serializable
internal data class SaleorStockVariantDto(
    val id: String? = null,
    val name: String? = null,
    val sku: String? = null,
    val quantityAvailable: Int? = null,
    val product: SaleorStockProductDto? = null
)

@Serializable
internal data class SaleorStockNodeDto(
    val id: String? = null,
    val quantity: Int? = null,
    val quantityAllocated: Int? = null,
    val quantityReserved: Int? = null,
    val warehouse: SaleorStockWarehouseDto? = null,
    val productVariant: SaleorStockVariantDto? = null
)

@Serializable
internal data class SaleorStockPageInfoDto(val hasNextPage: Boolean? = null, val endCursor: String? = null)

@Serializable
internal data class SaleorStockEdgeDto(val cursor: String? = null, val node: SaleorStockNodeDto? = null)

@Serializable
internal data class SaleorStockConnectionDto(
    val totalCount: Int? = null,
    val pageInfo: SaleorStockPageInfoDto? = null,
    val edges: List<SaleorStockEdgeDto?>? = null
)

@Serializable
internal data class SaleorStocksResponseDto(val stocks: SaleorStockConnectionDto? = null)

@Serializable
internal data class SaleorWarehouseEdgeDto(val node: SaleorStockWarehouseDto? = null)

@Serializable
internal data class SaleorWarehouseConnectionDto(val edges: List<SaleorWarehouseEdgeDto?>? = null)

@Serializable
internal data class SaleorWarehousesResponseDto(val warehouses: SaleorWarehouseConnectionDto? = null)
