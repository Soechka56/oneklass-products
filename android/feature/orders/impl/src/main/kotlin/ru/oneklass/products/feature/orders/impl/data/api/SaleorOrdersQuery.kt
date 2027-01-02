package ru.oneklass.products.feature.orders.impl.data.api

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.oneklass.products.core.network.client.PartialDataPolicy
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.feature.orders.impl.data.dto.SaleorOrderDetailsResponseDto
import ru.oneklass.products.feature.orders.impl.data.dto.SaleorOrdersHistoryResponseDto

/**
 * Подтверждённые интроспекцией Saleor GraphQL операции чтения заказов текущего покупателя.
 * Не запрашивает привилегированные поля (`channel.currencyCode`, `transactions`, `privateMetadata`).
 */
internal object SaleorOrdersQuery {
    const val OP_CUSTOMER_ORDERS: String = "GetCustomerOrders"
    const val OP_CUSTOMER_ORDER_DETAILS: String = "GetCustomerOrderDetails"

    private const val ORDER_SUMMARY_FIELDS: String = """
        id
        number
        created
        updatedAt
        status
        statusDisplay
        isPaid
        paymentStatus
        chargeStatus
        authorizeStatus
        channel {
          slug
        }
        user {
          id
        }
        collectionPointName
        shippingMethodName
        deliveryMethod {
          __typename
          ... on Warehouse {
            id
            name
            slug
          }
          ... on ShippingMethod {
            id
            name
          }
        }
        metadata {
          key
          value
        }
        total {
          gross {
            amount
            currency
          }
        }
        fulfillments {
          id
          status
          trackingNumber
          created
          warehouse {
            id
            name
            slug
          }
        }
    """

    private const val ORDER_DETAIL_EXTRA_FIELDS: String = """
        voucherCode
        customerNote
        shippingAddress {
          streetAddress1
          streetAddress2
          city
          postalCode
        }
        subtotal {
          gross {
            amount
            currency
          }
        }
        shippingPrice {
          gross {
            amount
            currency
          }
        }
        undiscountedTotal {
          gross {
            amount
            currency
          }
        }
        totalAuthorized {
          amount
          currency
        }
        totalCharged {
          amount
          currency
        }
        totalBalance {
          amount
          currency
        }
        lines {
          id
          productName
          variantName
          productVariantId
          quantity
          quantityFulfilled
          thumbnail {
            url
          }
          unitPrice {
            gross {
              amount
              currency
            }
          }
          undiscountedUnitPrice {
            gross {
              amount
              currency
            }
          }
          totalPrice {
            gross {
              amount
              currency
            }
          }
          undiscountedTotalPrice {
            gross {
              amount
              currency
            }
          }
        }
    """

    private val QUERY_CUSTOMER_ORDERS: String = """
        query GetCustomerOrders(${'$'}first: Int!, ${'$'}after: String) {
          me {
            id
            orders(first: ${'$'}first, after: ${'$'}after) {
              totalCount
              pageInfo {
                hasNextPage
                endCursor
              }
              edges {
                cursor
                node {
                  $ORDER_SUMMARY_FIELDS
                  lines {
                    id
                  }
                }
              }
            }
          }
        }
    """.trimIndent()

    private val QUERY_CUSTOMER_ORDER_DETAILS: String = """
        query GetCustomerOrderDetails(${'$'}id: ID!) {
          order(id: ${'$'}id) {
            $ORDER_SUMMARY_FIELDS
            $ORDER_DETAIL_EXTRA_FIELDS
          }
        }
    """.trimIndent()

    fun customerOrdersPage(first: Int, afterCursor: String?): SaleorOperation<SaleorOrdersHistoryResponseDto> =
        SaleorOperation(
            operationName = OP_CUSTOMER_ORDERS,
            query = QUERY_CUSTOMER_ORDERS,
            variables = buildJsonObject {
                put("first", first)
                afterCursor?.let { put("after", it) }
            },
            isMutation = false,
            requiresAuth = true,
            partialDataPolicy = PartialDataPolicy.REJECT,
            dataDeserializer = SaleorOrdersHistoryResponseDto.serializer()
        )

    fun customerOrderDetails(orderId: String): SaleorOperation<SaleorOrderDetailsResponseDto> = SaleorOperation(
        operationName = OP_CUSTOMER_ORDER_DETAILS,
        query = QUERY_CUSTOMER_ORDER_DETAILS,
        variables = buildJsonObject { put("id", orderId) },
        isMutation = false,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorOrderDetailsResponseDto.serializer()
    )
}
