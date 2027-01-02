package ru.oneklass.products.feature.picking.impl.data.api

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.oneklass.products.core.network.client.PartialDataPolicy
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.core.network.exception.SaleorMutationError
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillRequest
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingFulfillmentApproveResponseDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingFulfillmentCancelResponseDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingFulfillmentUpdateTrackingResponseDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingOrderErrorDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingOrderFulfillResponseDto

internal object SaleorPickingMutations {
    const val OP_ORDER_FULFILL: String = "StaffOrderFulfill"
    const val OP_FULFILLMENT_APPROVE: String = "StaffOrderFulfillmentApprove"
    const val OP_FULFILLMENT_CANCEL: String = "StaffOrderFulfillmentCancel"
    const val OP_FULFILLMENT_UPDATE_TRACKING: String = "StaffOrderFulfillmentUpdateTracking"

    private val MUTATION_ORDER_FULFILL: String = """
        mutation StaffOrderFulfill(${'$'}order: ID, ${'$'}input: OrderFulfillInput!) {
          orderFulfill(order: ${'$'}order, input: ${'$'}input) {
            fulfillments {
              ${SaleorPickingQuery.FULFILLMENT_FIELDS}
            }
            order {
              ${SaleorPickingQuery.ORDER_BASE_FIELDS}
              ${SaleorPickingQuery.ORDER_DETAIL_LINES_FIELDS}
            }
            errors {
              ${SaleorPickingQuery.ORDER_ERROR_FIELDS}
            }
          }
        }
    """.trimIndent()

    private val MUTATION_FULFILLMENT_APPROVE: String = """
        mutation StaffOrderFulfillmentApprove(
          ${'$'}id: ID!,
          ${'$'}notifyCustomer: Boolean!,
          ${'$'}allowStockToBeExceeded: Boolean
        ) {
          orderFulfillmentApprove(
            id: ${'$'}id,
            notifyCustomer: ${'$'}notifyCustomer,
            allowStockToBeExceeded: ${'$'}allowStockToBeExceeded
          ) {
            fulfillment {
              ${SaleorPickingQuery.FULFILLMENT_FIELDS}
            }
            order {
              ${SaleorPickingQuery.ORDER_BASE_FIELDS}
              ${SaleorPickingQuery.ORDER_DETAIL_LINES_FIELDS}
            }
            errors {
              ${SaleorPickingQuery.ORDER_ERROR_FIELDS}
            }
          }
        }
    """.trimIndent()

    private val MUTATION_FULFILLMENT_CANCEL: String = """
        mutation StaffOrderFulfillmentCancel(${'$'}id: ID!, ${'$'}input: FulfillmentCancelInput) {
          orderFulfillmentCancel(id: ${'$'}id, input: ${'$'}input) {
            fulfillment {
              ${SaleorPickingQuery.FULFILLMENT_FIELDS}
            }
            order {
              ${SaleorPickingQuery.ORDER_BASE_FIELDS}
              ${SaleorPickingQuery.ORDER_DETAIL_LINES_FIELDS}
            }
            errors {
              ${SaleorPickingQuery.ORDER_ERROR_FIELDS}
            }
          }
        }
    """.trimIndent()

    private val MUTATION_FULFILLMENT_UPDATE_TRACKING: String = """
        mutation StaffOrderFulfillmentUpdateTracking(
          ${'$'}id: ID!,
          ${'$'}input: FulfillmentUpdateTrackingInput!
        ) {
          orderFulfillmentUpdateTracking(id: ${'$'}id, input: ${'$'}input) {
            fulfillment {
              ${SaleorPickingQuery.FULFILLMENT_FIELDS}
            }
            order {
              ${SaleorPickingQuery.ORDER_BASE_FIELDS}
              ${SaleorPickingQuery.ORDER_DETAIL_LINES_FIELDS}
            }
            errors {
              ${SaleorPickingQuery.ORDER_ERROR_FIELDS}
            }
          }
        }
    """.trimIndent()

    fun orderFulfill(request: PickingFulfillRequest): SaleorOperation<SaleorPickingOrderFulfillResponseDto> {
        val variables = buildJsonObject {
            put("order", request.orderId)
            put(
                "input",
                buildJsonObject {
                    put(
                        "lines",
                        buildJsonArray {
                            request.lines.forEach { line ->
                                add(
                                    buildJsonObject {
                                        put("orderLineId", line.orderLineId)
                                        put(
                                            "stocks",
                                            buildJsonArray {
                                                line.stocks.forEach { stock ->
                                                    add(
                                                        buildJsonObject {
                                                            put("quantity", stock.quantity)
                                                            put("warehouse", stock.warehouseId)
                                                        }
                                                    )
                                                }
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    )
                    put("notifyCustomer", request.notifyCustomer)
                    put("allowStockToBeExceeded", request.allowStockToBeExceeded)
                    request.trackingNumber?.trim()?.takeIf { it.isNotEmpty() }?.let { tracking ->
                        put("trackingNumber", tracking)
                    }
                }
            )
        }
        return SaleorOperation(
            operationName = OP_ORDER_FULFILL,
            query = MUTATION_ORDER_FULFILL,
            variables = variables,
            isMutation = true,
            requiresAuth = true,
            partialDataPolicy = PartialDataPolicy.REJECT,
            dataDeserializer = SaleorPickingOrderFulfillResponseDto.serializer(),
            extractMutationErrors = { response -> mapErrors(response.orderFulfill?.errors) }
        )
    }

    fun approveFulfillment(
        fulfillmentId: String,
        notifyCustomer: Boolean,
        allowStockToBeExceeded: Boolean = false
    ): SaleorOperation<SaleorPickingFulfillmentApproveResponseDto> = SaleorOperation(
        operationName = OP_FULFILLMENT_APPROVE,
        query = MUTATION_FULFILLMENT_APPROVE,
        variables = buildJsonObject {
            put("id", fulfillmentId)
            put("notifyCustomer", notifyCustomer)
            put("allowStockToBeExceeded", allowStockToBeExceeded)
        },
        isMutation = true,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorPickingFulfillmentApproveResponseDto.serializer(),
        extractMutationErrors = { response -> mapErrors(response.orderFulfillmentApprove?.errors) }
    )

    fun cancelFulfillment(
        fulfillmentId: String,
        warehouseId: String
    ): SaleorOperation<SaleorPickingFulfillmentCancelResponseDto> = SaleorOperation(
        operationName = OP_FULFILLMENT_CANCEL,
        query = MUTATION_FULFILLMENT_CANCEL,
        variables = buildJsonObject {
            put("id", fulfillmentId)
            put(
                "input",
                buildJsonObject {
                    put("warehouseId", warehouseId)
                }
            )
        },
        isMutation = true,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorPickingFulfillmentCancelResponseDto.serializer(),
        extractMutationErrors = { response -> mapErrors(response.orderFulfillmentCancel?.errors) }
    )

    fun updateTracking(
        fulfillmentId: String,
        trackingNumber: String,
        notifyCustomer: Boolean
    ): SaleorOperation<SaleorPickingFulfillmentUpdateTrackingResponseDto> = SaleorOperation(
        operationName = OP_FULFILLMENT_UPDATE_TRACKING,
        query = MUTATION_FULFILLMENT_UPDATE_TRACKING,
        variables = buildJsonObject {
            put("id", fulfillmentId)
            put(
                "input",
                buildJsonObject {
                    put("trackingNumber", trackingNumber)
                    put("notifyCustomer", notifyCustomer)
                }
            )
        },
        isMutation = true,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorPickingFulfillmentUpdateTrackingResponseDto.serializer(),
        extractMutationErrors = { response -> mapErrors(response.orderFulfillmentUpdateTracking?.errors) }
    )

    private fun mapErrors(rawErrors: List<SaleorPickingOrderErrorDto?>?): List<SaleorMutationError> =
        rawErrors.orEmpty().mapNotNull { dto ->
            dto?.let {
                SaleorMutationError(
                    field = it.field?.trim()?.takeIf { value -> value.isNotEmpty() },
                    code = it.code?.trim()?.takeIf { value -> value.isNotEmpty() },
                    safeMessage = it.message?.trim().orEmpty()
                )
            }
        }
}
