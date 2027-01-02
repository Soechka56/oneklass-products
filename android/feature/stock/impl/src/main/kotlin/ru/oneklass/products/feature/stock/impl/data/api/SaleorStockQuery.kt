package ru.oneklass.products.feature.stock.impl.data.api

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.oneklass.products.core.network.client.PartialDataPolicy
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.feature.stock.impl.data.dto.SaleorStocksResponseDto
import ru.oneklass.products.feature.stock.impl.data.dto.SaleorWarehousesResponseDto

internal object SaleorStockQuery {
    const val OP_STAFF_STOCKS: String = "GetStaffStocks"
    const val OP_STAFF_WAREHOUSES: String = "GetStaffWarehouses"

    private val QUERY_STAFF_STOCKS: String = """
        query GetStaffStocks(${'$'}first: Int!, ${'$'}after: String, ${'$'}filter: StockFilterInput) {
          stocks(first: ${'$'}first, after: ${'$'}after, filter: ${'$'}filter) {
            totalCount
            pageInfo {
              hasNextPage
              endCursor
            }
            edges {
              cursor
              node {
                id
                quantity
                quantityAllocated
                quantityReserved
                warehouse {
                  id
                  name
                  slug
                }
                productVariant {
                  id
                  name
                  sku
                  quantityAvailable
                  product {
                    id
                    name
                    thumbnail {
                      url
                    }
                  }
                }
              }
            }
          }
        }
    """.trimIndent()

    private val QUERY_STAFF_WAREHOUSES: String = """
        query GetStaffWarehouses(${'$'}first: Int!) {
          warehouses(first: ${'$'}first) {
            edges {
              node {
                id
                name
                slug
              }
            }
          }
        }
    """.trimIndent()

    fun stocksPage(first: Int, afterCursor: String?, searchQuery: String?): SaleorOperation<SaleorStocksResponseDto> {
        val trimmedSearch = searchQuery?.trim()?.takeIf { it.isNotEmpty() }
        val variables = buildJsonObject {
            put("first", first)
            afterCursor?.let { put("after", it) }
            if (trimmedSearch != null) {
                put("filter", buildJsonObject { put("search", trimmedSearch) })
            }
        }
        return SaleorOperation(
            operationName = OP_STAFF_STOCKS,
            query = QUERY_STAFF_STOCKS,
            variables = variables,
            isMutation = false,
            requiresAuth = true,
            partialDataPolicy = PartialDataPolicy.REJECT,
            dataDeserializer = SaleorStocksResponseDto.serializer()
        )
    }

    fun warehouses(first: Int): SaleorOperation<SaleorWarehousesResponseDto> = SaleorOperation(
        operationName = OP_STAFF_WAREHOUSES,
        query = QUERY_STAFF_WAREHOUSES,
        variables = buildJsonObject { put("first", first) },
        isMutation = false,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorWarehousesResponseDto.serializer()
    )
}
