package ru.oneklass.products.feature.catalog.impl.data.api

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.oneklass.products.core.network.client.PartialDataPolicy
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorProductDetailsResponseDto

internal object SaleorProductDetailsQuery {
    const val OPERATION_NAME: String = "GetProductDetails"

    private val QUERY_DOCUMENT: String = """
        query GetProductDetails(${'$'}id: ID!, ${'$'}channel: String!) {
          product(id: ${'$'}id, channel: ${'$'}channel) {
            id
            name
            description
            isAvailable
            category {
              id
              name
            }
            thumbnail {
              url
            }
            media {
              url
              alt
              type
            }
            variants {
              id
              name
              sku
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
    """.trimIndent()

    fun createOperation(productId: String, channelSlug: String): SaleorOperation<SaleorProductDetailsResponseDto> =
        SaleorOperation(
            operationName = OPERATION_NAME,
            query = QUERY_DOCUMENT,
            variables = buildJsonObject {
                put("id", productId)
                put("channel", channelSlug)
            },
            isMutation = false,
            requiresAuth = false,
            partialDataPolicy = PartialDataPolicy.REJECT,
            dataDeserializer = SaleorProductDetailsResponseDto.serializer()
        )
}
