package ru.oneklass.products.feature.cart.impl.data.api

import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import ru.oneklass.products.core.network.client.PartialDataPolicy
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutCreateResponseDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutErrorDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutLinesAddResponseDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutLinesDeleteResponseDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutLinesUpdateResponseDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorGetCheckoutResponseDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorGetCurrentUserCheckoutsResponseDto

/**
 * Подтверждённые GraphQL-операции Saleor Checkout API для удалённой корзины.
 *
 * Контрактные ограничения из `docs/integration/saleor-checkout.md`:
 * - не запрашиваем `channel.currencyCode` (PermissionDenied для покупателя) и `transactions`;
 * - в `CheckoutLineUpdateInput` передаём строго `lineId` либо `variantId`, никогда оба сразу;
 * - `checkoutComplete` и платёжные мутации не используются.
 */
internal object SaleorCheckoutQuery {
    const val OP_GET_CHECKOUT: String = "GetCheckout"
    const val OP_GET_USER_CHECKOUTS: String = "GetCurrentUserCheckouts"
    const val OP_CREATE_CHECKOUT: String = "CreateCheckout"
    const val OP_ADD_LINES: String = "AddCheckoutLines"
    const val OP_UPDATE_LINES: String = "UpdateCheckoutLines"
    const val OP_DELETE_LINES: String = "DeleteCheckoutLines"

    private const val CHECKOUT_FIELDS: String = """
        id
        quantity
        updatedAt
        channel {
          slug
        }
        subtotalPrice {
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
        totalPrice {
          gross {
            amount
            currency
          }
        }
        lines {
          id
          quantity
          unitPrice {
            gross {
              amount
              currency
            }
          }
          priorUnitPrice {
            amount
            currency
          }
          totalPrice {
            gross {
              amount
              currency
            }
          }
          priorTotalPrice {
            amount
            currency
          }
          problems {
            __typename
            ... on CheckoutLineProblemInsufficientStock {
              availableQuantity
            }
          }
          variant {
            id
            name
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
    """

    private val QUERY_GET_CHECKOUT: String = """
        query GetCheckout(${'$'}id: ID!) {
          checkout(id: ${'$'}id) {
            $CHECKOUT_FIELDS
          }
        }
    """.trimIndent()

    private val QUERY_USER_CHECKOUTS: String = """
        query GetCurrentUserCheckouts(${'$'}channel: String!, ${'$'}first: Int!) {
          me {
            id
            checkouts(channel: ${'$'}channel, first: ${'$'}first) {
              edges {
                node {
                  $CHECKOUT_FIELDS
                }
              }
            }
          }
        }
    """.trimIndent()

    private val MUTATION_CREATE_CHECKOUT: String = """
        mutation CreateCheckout(${'$'}input: CheckoutCreateInput!) {
          checkoutCreate(input: ${'$'}input) {
            checkout {
              $CHECKOUT_FIELDS
            }
            errors {
              field
              code
              message
            }
          }
        }
    """.trimIndent()

    private val MUTATION_ADD_LINES: String = """
        mutation AddCheckoutLines(${'$'}id: ID!, ${'$'}lines: [CheckoutLineInput!]!) {
          checkoutLinesAdd(id: ${'$'}id, lines: ${'$'}lines) {
            checkout {
              $CHECKOUT_FIELDS
            }
            errors {
              field
              code
              message
            }
          }
        }
    """.trimIndent()

    private val MUTATION_UPDATE_LINES: String = """
        mutation UpdateCheckoutLines(${'$'}id: ID!, ${'$'}lines: [CheckoutLineUpdateInput!]!) {
          checkoutLinesUpdate(id: ${'$'}id, lines: ${'$'}lines) {
            checkout {
              $CHECKOUT_FIELDS
            }
            errors {
              field
              code
              message
            }
          }
        }
    """.trimIndent()

    private val MUTATION_DELETE_LINES: String = """
        mutation DeleteCheckoutLines(${'$'}id: ID!, ${'$'}linesIds: [ID!]!) {
          checkoutLinesDelete(id: ${'$'}id, linesIds: ${'$'}linesIds) {
            checkout {
              $CHECKOUT_FIELDS
            }
            errors {
              field
              code
              message
            }
          }
        }
    """.trimIndent()

    fun getCheckout(checkoutId: String): SaleorOperation<SaleorGetCheckoutResponseDto> = SaleorOperation(
        operationName = OP_GET_CHECKOUT,
        query = QUERY_GET_CHECKOUT,
        variables = buildJsonObject { put("id", checkoutId) },
        isMutation = false,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorGetCheckoutResponseDto.serializer()
    )

    fun getCurrentUserCheckouts(
        channelSlug: String,
        first: Int = 5
    ): SaleorOperation<SaleorGetCurrentUserCheckoutsResponseDto> = SaleorOperation(
        operationName = OP_GET_USER_CHECKOUTS,
        query = QUERY_USER_CHECKOUTS,
        variables = buildJsonObject {
            put("channel", channelSlug)
            put("first", first)
        },
        isMutation = false,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorGetCurrentUserCheckoutsResponseDto.serializer()
    )

    fun createCheckout(
        channelSlug: String,
        variantId: String,
        quantity: Int
    ): SaleorOperation<SaleorCheckoutCreateResponseDto> = SaleorOperation(
        operationName = OP_CREATE_CHECKOUT,
        query = MUTATION_CREATE_CHECKOUT,
        variables = buildJsonObject {
            putJsonObject("input") {
                put("channel", channelSlug)
                putJsonArray("lines") {
                    addJsonObject {
                        put("variantId", variantId)
                        put("quantity", quantity)
                    }
                }
            }
        },
        isMutation = true,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorCheckoutCreateResponseDto.serializer(),
        extractMutationErrors = { dto ->
            dto.checkoutCreate?.errors.orEmpty().map(SaleorCheckoutErrorDto::toMutationError)
        }
    )

    fun addLines(
        checkoutId: String,
        variantId: String,
        quantity: Int
    ): SaleorOperation<SaleorCheckoutLinesAddResponseDto> = SaleorOperation(
        operationName = OP_ADD_LINES,
        query = MUTATION_ADD_LINES,
        variables = buildJsonObject {
            put("id", checkoutId)
            putJsonArray("lines") {
                addJsonObject {
                    put("variantId", variantId)
                    put("quantity", quantity)
                }
            }
        },
        isMutation = true,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorCheckoutLinesAddResponseDto.serializer(),
        extractMutationErrors = { dto ->
            dto.checkoutLinesAdd?.errors.orEmpty().map(SaleorCheckoutErrorDto::toMutationError)
        }
    )

    fun updateLineById(
        checkoutId: String,
        lineId: String,
        quantity: Int
    ): SaleorOperation<SaleorCheckoutLinesUpdateResponseDto> = SaleorOperation(
        operationName = OP_UPDATE_LINES,
        query = MUTATION_UPDATE_LINES,
        variables = buildJsonObject {
            put("id", checkoutId)
            putJsonArray("lines") {
                // В CheckoutLineUpdateInput передаём строго lineId без variantId.
                addJsonObject {
                    put("lineId", lineId)
                    put("quantity", quantity)
                }
            }
        },
        isMutation = true,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorCheckoutLinesUpdateResponseDto.serializer(),
        extractMutationErrors = { dto ->
            dto.checkoutLinesUpdate?.errors.orEmpty().map(SaleorCheckoutErrorDto::toMutationError)
        }
    )

    fun deleteLines(checkoutId: String, lineIds: List<String>): SaleorOperation<SaleorCheckoutLinesDeleteResponseDto> =
        SaleorOperation(
            operationName = OP_DELETE_LINES,
            query = MUTATION_DELETE_LINES,
            variables = buildJsonObject {
                put("id", checkoutId)
                putJsonArray("linesIds") {
                    lineIds.forEach { add(it) }
                }
            },
            isMutation = true,
            requiresAuth = true,
            partialDataPolicy = PartialDataPolicy.REJECT,
            dataDeserializer = SaleorCheckoutLinesDeleteResponseDto.serializer(),
            extractMutationErrors = { dto ->
                dto.checkoutLinesDelete?.errors.orEmpty().map(SaleorCheckoutErrorDto::toMutationError)
            }
        )
}
