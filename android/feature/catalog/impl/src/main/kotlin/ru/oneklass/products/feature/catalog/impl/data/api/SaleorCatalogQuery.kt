package ru.oneklass.products.feature.catalog.impl.data.api

import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import ru.oneklass.products.core.network.client.PartialDataPolicy
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorCatalogCategoriesDataDto
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorCatalogDataDto

internal object SaleorCatalogQuery {
    const val OPERATION_NAME: String = "GetCatalogProducts"

    private val QUERY_DOCUMENT: String = """
        query GetCatalogProducts(
          ${'$'}channel: String!,
          ${'$'}first: Int!,
          ${'$'}after: String,
          ${'$'}search: String,
          ${'$'}filter: ProductFilterInput
        ) {
          products(
            channel: ${'$'}channel,
            first: ${'$'}first,
            after: ${'$'}after,
            search: ${'$'}search,
            filter: ${'$'}filter
          ) {
            totalCount
            pageInfo {
              hasNextPage
              endCursor
            }
            edges {
              node {
                id
                name
                isAvailable
                thumbnail {
                  url
                }
                variants {
                  id
                  name
                  quantityAvailable
                  pricing {
                    price {
                      gross {
                        amount
                        currency
                      }
                    }
                  }
                }
              }
            }
          }
        }
    """.trimIndent()

    fun createOperation(request: CatalogPageRequest): SaleorOperation<SaleorCatalogDataDto> {
        val normalizedSearch = request.query.trim().takeIf { it.isNotEmpty() }
        val normalizedCategoryId = request.categoryId?.trim()?.takeIf { it.isNotEmpty() }
        val variables = buildJsonObject {
            put("channel", request.channelSlug)
            put("first", request.pageSize)
            // Курсор передаётся байт-в-байт без обрезки и декодирования согласно контракту A1.
            request.afterCursor?.let { put("after", it) }
            normalizedSearch?.let { put("search", it) }
            normalizedCategoryId?.let { categoryId ->
                putJsonObject("filter") {
                    putJsonArray("categories") {
                        add(categoryId)
                    }
                }
            }
        }
        return SaleorOperation(
            operationName = OPERATION_NAME,
            query = QUERY_DOCUMENT,
            variables = variables,
            isMutation = false,
            requiresAuth = false,
            partialDataPolicy = PartialDataPolicy.REJECT,
            dataDeserializer = SaleorCatalogDataDto.serializer()
        )
    }
}

internal object SaleorCatalogCategoriesQuery {
    const val OPERATION_NAME: String = "GetCatalogCategories"
    const val DEFAULT_CATEGORIES_LIMIT: Int = 50

    private val QUERY_DOCUMENT: String = """
        query GetCatalogCategories(${'$'}channel: String!, ${'$'}first: Int!) {
          categories(first: ${'$'}first) {
            edges {
              node {
                id
                name
                products(channel: ${'$'}channel, first: 1) {
                  totalCount
                }
              }
            }
          }
        }
    """.trimIndent()

    fun createOperation(
        channelSlug: String,
        first: Int = DEFAULT_CATEGORIES_LIMIT
    ): SaleorOperation<SaleorCatalogCategoriesDataDto> = SaleorOperation(
        operationName = OPERATION_NAME,
        query = QUERY_DOCUMENT,
        variables = buildJsonObject {
            put("channel", channelSlug)
            put("first", first)
        },
        isMutation = false,
        requiresAuth = false,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorCatalogCategoriesDataDto.serializer()
    )
}
