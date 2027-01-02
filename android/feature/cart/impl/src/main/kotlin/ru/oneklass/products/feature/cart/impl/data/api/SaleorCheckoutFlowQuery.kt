package ru.oneklass.products.feature.cart.impl.data.api

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import ru.oneklass.products.core.network.client.PartialDataPolicy
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutAddressInput
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutCompleteResponseDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutErrorDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCustomerNoteUpdateResponseDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorDeliveryMethodUpdateResponseDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorGetCheckoutFlowResponseDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorShippingAddressUpdateResponseDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorVerifyCheckoutOrderResponseDto

/**
 * Подтверждённые операции оформления и завершения заказа на Saleor 3.20+.
 * Не запрашивает `channel.currencyCode`, `transactions` и недоступные платёжные мутации.
 */
internal object SaleorCheckoutFlowQuery {
    const val OP_GET_CHECKOUT_FLOW: String = "GetCheckoutFlow"
    const val OP_UPDATE_SHIPPING_ADDRESS: String = "UpdateCheckoutShippingAddress"
    const val OP_UPDATE_DELIVERY_METHOD: String = "UpdateCheckoutDeliveryMethod"
    const val OP_UPDATE_CUSTOMER_NOTE: String = "UpdateCheckoutCustomerNote"
    const val OP_COMPLETE_CHECKOUT: String = "CompleteCheckout"
    const val OP_VERIFY_CHECKOUT_ORDER: String = "VerifyCheckoutOrder"

    private const val CHECKOUT_FLOW_FIELDS: String = """
        id
        quantity
        updatedAt
        isShippingRequired
        customerNote
        authorizeStatus
        chargeStatus
        channel {
          slug
        }
        discount {
          amount
          currency
        }
        totalBalance {
          amount
          currency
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
        shippingAddress {
          streetAddress1
          streetAddress2
          city
          postalCode
        }
        delivery {
          __typename
          id
          shippingMethod {
            id
            name
            price {
              amount
              currency
            }
          }
        }
        deliveryMethod {
          __typename
          ... on Warehouse {
            id
            name
          }
          ... on ShippingMethod {
            id
            name
          }
        }
        availableCollectionPoints {
          id
          name
          isPrivate
          clickAndCollectOption
          address {
            streetAddress1
            streetAddress2
            city
            postalCode
          }
        }
        shippingMethods {
          id
          name
          minimumDeliveryDays
          maximumDeliveryDays
          price {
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

    private const val SHOP_PAYMENT_FIELDS: String = """
        shop {
          name
          defaultCountry {
            code
          }
          fulfillmentAllowUnpaid
          availablePaymentGateways {
            id
            name
          }
        }
    """

    private val QUERY_GET_CHECKOUT_FLOW: String = """
        query GetCheckoutFlow(${'$'}id: ID!) {
          checkout(id: ${'$'}id) {
            $CHECKOUT_FLOW_FIELDS
          }
          $SHOP_PAYMENT_FIELDS
        }
    """.trimIndent()

    private val MUTATION_SHIPPING_ADDRESS: String = """
        mutation UpdateCheckoutShippingAddress(${'$'}id: ID!, ${'$'}shippingAddress: AddressInput!) {
          checkoutShippingAddressUpdate(id: ${'$'}id, shippingAddress: ${'$'}shippingAddress) {
            checkout {
              $CHECKOUT_FLOW_FIELDS
            }
            errors {
              field
              code
              message
            }
          }
        }
    """.trimIndent()

    private val MUTATION_DELIVERY_METHOD: String = """
        mutation UpdateCheckoutDeliveryMethod(${'$'}id: ID!, ${'$'}deliveryMethodId: ID) {
          checkoutDeliveryMethodUpdate(id: ${'$'}id, deliveryMethodId: ${'$'}deliveryMethodId) {
            checkout {
              $CHECKOUT_FLOW_FIELDS
            }
            errors {
              field
              code
              message
            }
          }
        }
    """.trimIndent()

    private val MUTATION_CUSTOMER_NOTE: String = """
        mutation UpdateCheckoutCustomerNote(${'$'}id: ID!, ${'$'}customerNote: String!) {
          checkoutCustomerNoteUpdate(id: ${'$'}id, customerNote: ${'$'}customerNote) {
            checkout {
              $CHECKOUT_FLOW_FIELDS
            }
            errors {
              field
              code
              message
            }
          }
        }
    """.trimIndent()

    private val MUTATION_COMPLETE_CHECKOUT: String = """
        mutation CompleteCheckout(${'$'}id: ID!) {
          checkoutComplete(id: ${'$'}id) {
            order {
              id
              number
              status
              checkoutId
            }
            confirmationNeeded
            confirmationData
            errors {
              field
              code
              message
            }
          }
        }
    """.trimIndent()

    private val QUERY_VERIFY_ORDER: String = """
        query VerifyCheckoutOrder(${'$'}first: Int!) {
          me {
            id
            orders(first: ${'$'}first) {
              edges {
                node {
                  id
                  number
                  status
                  checkoutId
                }
              }
            }
          }
        }
    """.trimIndent()

    fun getCheckoutFlow(checkoutId: String): SaleorOperation<SaleorGetCheckoutFlowResponseDto> = SaleorOperation(
        operationName = OP_GET_CHECKOUT_FLOW,
        query = QUERY_GET_CHECKOUT_FLOW,
        variables = buildJsonObject { put("id", checkoutId) },
        isMutation = false,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorGetCheckoutFlowResponseDto.serializer()
    )

    fun updateShippingAddress(
        checkoutId: String,
        address: CheckoutAddressInput
    ): SaleorOperation<SaleorShippingAddressUpdateResponseDto> = SaleorOperation(
        operationName = OP_UPDATE_SHIPPING_ADDRESS,
        query = MUTATION_SHIPPING_ADDRESS,
        variables = buildJsonObject {
            put("id", checkoutId)
            putJsonObject("shippingAddress") {
                put("streetAddress1", address.streetAddress1.trim())
                if (address.streetAddress2.isNotBlank()) put("streetAddress2", address.streetAddress2.trim())
                put("city", address.city.trim())
                if (address.postalCode.isNotBlank()) put("postalCode", address.postalCode.trim())
                put("country", address.countryCode)
                if (address.countryArea.isNotBlank()) put("countryArea", address.countryArea.trim())
                if (address.firstName.isNotBlank()) put("firstName", address.firstName.trim())
                if (address.lastName.isNotBlank()) put("lastName", address.lastName.trim())
            }
        },
        isMutation = true,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorShippingAddressUpdateResponseDto.serializer(),
        extractMutationErrors = { dto ->
            dto.checkoutShippingAddressUpdate?.errors.orEmpty().map(SaleorCheckoutErrorDto::toMutationError)
        }
    )

    fun updateDeliveryMethod(
        checkoutId: String,
        deliveryMethodId: String?
    ): SaleorOperation<SaleorDeliveryMethodUpdateResponseDto> = SaleorOperation(
        operationName = OP_UPDATE_DELIVERY_METHOD,
        query = MUTATION_DELIVERY_METHOD,
        variables = buildJsonObject {
            put("id", checkoutId)
            if (deliveryMethodId == null) {
                put("deliveryMethodId", JsonNull)
            } else {
                put("deliveryMethodId", deliveryMethodId)
            }
        },
        isMutation = true,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorDeliveryMethodUpdateResponseDto.serializer(),
        extractMutationErrors = { dto ->
            dto.checkoutDeliveryMethodUpdate?.errors.orEmpty().map(SaleorCheckoutErrorDto::toMutationError)
        }
    )

    fun updateCustomerNote(
        checkoutId: String,
        customerNote: String
    ): SaleorOperation<SaleorCustomerNoteUpdateResponseDto> = SaleorOperation(
        operationName = OP_UPDATE_CUSTOMER_NOTE,
        query = MUTATION_CUSTOMER_NOTE,
        variables = buildJsonObject {
            put("id", checkoutId)
            put("customerNote", customerNote)
        },
        isMutation = true,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorCustomerNoteUpdateResponseDto.serializer(),
        extractMutationErrors = { dto ->
            dto.checkoutCustomerNoteUpdate?.errors.orEmpty().map(SaleorCheckoutErrorDto::toMutationError)
        }
    )

    fun completeCheckout(checkoutId: String): SaleorOperation<SaleorCheckoutCompleteResponseDto> = SaleorOperation(
        operationName = OP_COMPLETE_CHECKOUT,
        query = MUTATION_COMPLETE_CHECKOUT,
        variables = buildJsonObject { put("id", checkoutId) },
        isMutation = true,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorCheckoutCompleteResponseDto.serializer(),
        extractMutationErrors = { dto ->
            dto.checkoutComplete?.errors.orEmpty().map(SaleorCheckoutErrorDto::toMutationError)
        }
    )

    fun verifyCheckoutOrder(first: Int = 20): SaleorOperation<SaleorVerifyCheckoutOrderResponseDto> = SaleorOperation(
        operationName = OP_VERIFY_CHECKOUT_ORDER,
        query = QUERY_VERIFY_ORDER,
        variables = buildJsonObject { put("first", first) },
        isMutation = false,
        requiresAuth = true,
        partialDataPolicy = PartialDataPolicy.REJECT,
        dataDeserializer = SaleorVerifyCheckoutOrderResponseDto.serializer()
    )
}
