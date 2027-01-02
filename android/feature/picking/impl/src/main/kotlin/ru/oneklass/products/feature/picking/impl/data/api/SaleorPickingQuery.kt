package ru.oneklass.products.feature.picking.impl.data.api

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.oneklass.products.core.network.client.PartialDataPolicy
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingOrderDetailsResponseDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingQueueResponseDto

internal object SaleorPickingQuery {
    const val OP_PICKING_QUEUE: String = "GetStaffPickingQueue"
    const val OP_PICKING_ORDER_DETAILS: String = "GetStaffPickingOrderDetails"

    internal const val FULFILLMENT_FIELDS: String = """
        id
        status
        trackingNumber
        created
        warehouse {
          id
          name
          slug
        }
    """

    internal const val ORDER_ERROR_FIELDS: String = """
        field
        code
        message
    """

    internal const val ORDER_BASE_FIELDS: String = """
        id
        number
        status
        created
        isPaid
        paymentStatus
        channel {
          slug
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
          $FULFILLMENT_FIELDS
        }
    """

    internal const val ORDER_DETAIL_LINES_FIELDS: String = """
        lines {
          id
          productName
          variantName
          productSku
          productVariantId
          quantity
          quantityFulfilled
          quantityToFulfill
          allocations {
            quantity
            warehouse {
              id
              name
              slug
            }
          }
        }
    """

    private val QUERY_PICKING_QUEUE: String = """
        query GetStaffPickingQueue(${'$'}channel: String!, ${'$'}first: Int!, ${'$'}after: String) {
          orders(channel: ${'$'}channel, first: ${'$'}first, after: ${'$'}after) {
            totalCount
            pageInfo {
              hasNextPage
              endCursor
            }
            edges {
              cursor
              node {
                $ORDER_BASE_FIELDS
                lines {
                  id
                }
              }
            }
          }
        }
    """.trimIndent()

    private val QUERY_PICKING_ORDER_DETAILS: String = """
        query GetStaffPickingOrderDetails(${'$'}id: ID!) {
          order(id: ${'$'}id) {
            $ORDER_BASE_FIELDS
            $ORDER_DETAIL_LINES_FIELDS
          }
        }
    """.trimIndent()

    fun pickingQueuePage(
        channelSlug: String,
        first: Int,
        afterCursor: String?
    ): SaleorOperation<SaleorPickingQueueResponseDto> = SaleorOperation(
        operationName = OP_PICKING_QUEUE,
        query = QUERY_PICKING_QUEUE,
        variables = buildJsonObject {
            put("channel", channelSlug)
            put("first", first)
            afterCursor?.let { put("after", it) }
        },
        isMutation = false,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorPickingQueueResponseDto.serializer()
    )

    fun pickingOrderDetails(orderId: String): SaleorOperation<SaleorPickingOrderDetailsResponseDto> = SaleorOperation(
        operationName = OP_PICKING_ORDER_DETAILS,
        query = QUERY_PICKING_ORDER_DETAILS,
        variables = buildJsonObject { put("id", orderId) },
        isMutation = false,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorPickingOrderDetailsResponseDto.serializer()
    )
}
