package ru.oneklass.products

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult

/**
 * Детерминированный тестовый сервер Saleor для инструментального прогона покупательского сценария
 * через реальный UI (`AppRoot` -> `Catalog` -> `Cart` -> `Checkout` -> `Profile` -> `SignOut`).
 *
 * Подменяет только транспортный слой [SaleorGraphQlClient], оставляя боевыми Koin, Room,
 * AndroidKeyStore, `SessionStoreImpl`, `CartRepositoryImpl`, `CheckoutRepositoryImpl` и все ViewModel.
 */
internal class FakeSaleorBuyerServer : SaleorGraphQlClient {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    private var activeToken: String? = null
    private var hasCheckout: Boolean = false
    private var quantity: Int = 0
    private var selectedDeliveryId: String? = null
    private var shippingStreet: String? = null
    private var shippingCity: String? = null
    private var shippingPostal: String? = null
    private var customerNote: String = ""

    var checkoutCompleteCalls: Int = 0
        private set

    val executedOperations: MutableList<String> = mutableListOf()

    override suspend fun <T> execute(operation: SaleorOperation<T>): SaleorResult<T> = synchronized(lock) {
        executedOperations += "${operation.operationName}(qty=$quantity)"
        if (operation.operationName.contains("Complete", ignoreCase = true)) {
            checkoutCompleteCalls += 1
            return@synchronized SaleorResult.Failure(SaleorNetworkError.Forbidden("CHECKOUT_COMPLETE_BLOCKED"))
        }
        val payload = when (operation.operationName) {
            "SaleorTokenCreate" -> handleLogin()
            "SaleorCurrentUser" -> handleCurrentUser()
            "SaleorTokenVerify" -> handleTokenVerify()
            "SaleorTokensDeactivateAll" -> handleLogout()
            "GetCatalogCategories" -> """{"categories":{"edges":[]}}"""
            "GetCatalogProducts" -> handleCatalog(operation.variables)
            "GetCurrentUserCheckouts" -> handleUserCheckouts()
            "GetCheckout" -> handleGetCheckout()
            "CreateCheckout" -> handleCreateCheckout(operation.variables)
            "AddCheckoutLines" -> handleAddLines(operation.variables)
            "UpdateCheckoutLines" -> handleUpdateLines(operation.variables)
            "DeleteCheckoutLines" -> handleDeleteLines()
            "GetCheckoutFlow" -> handleGetCheckoutFlow()
            "UpdateCheckoutShippingAddress" -> handleUpdateShippingAddress(operation.variables)
            "UpdateCheckoutDeliveryMethod" -> handleUpdateDeliveryMethod(operation.variables)
            "UpdateCheckoutCustomerNote" -> handleUpdateCustomerNote(operation.variables)
            else -> return@synchronized SaleorResult.Failure(SaleorNetworkError.InvalidJson)
        }
        SaleorResult.Success(json.decodeFromString(operation.dataDeserializer, payload))
    }

    override fun close() = Unit

    private fun handleLogin(): String {
        activeToken = TEST_ACCESS_TOKEN
        return """
            {
              "tokenCreate": {
                "token": "$TEST_ACCESS_TOKEN",
                "refreshToken": "$TEST_REFRESH_TOKEN",
                "csrfToken": "csrf-test",
                "user": $BUYER_USER_JSON,
                "errors": []
              }
            }
        """.trimIndent()
    }

    private fun handleCurrentUser(): String = """{"me": ${if (activeToken != null) BUYER_USER_JSON else "null"}}"""

    private fun handleTokenVerify(): String = """
        {
          "tokenVerify": {
            "isValid": ${activeToken != null},
            "user": ${if (activeToken != null) BUYER_USER_JSON else "null"},
            "errors": []
          }
        }
    """.trimIndent()

    private fun handleLogout(): String {
        activeToken = null
        return """{"tokensDeactivateAll": {"errors": []}}"""
    }

    private fun handleCatalog(variables: JsonObject): String {
        val search = variables["search"]?.jsonPrimitive?.content.orEmpty()
        val matches = search.isBlank() || PRODUCT_NAME.contains(search, ignoreCase = true)
        val edges = if (matches) {
            """
            [
              {
                "node": {
                  "id": "$PRODUCT_ID",
                  "name": "$PRODUCT_NAME",
                  "isAvailable": true,
                  "thumbnail": null,
                  "variants": [
                    {
                      "id": "$VARIANT_ID",
                      "name": "$VARIANT_NAME",
                      "quantityAvailable": 20,
                      "pricing": {
                        "price": {
                          "gross": { "amount": 1.99, "currency": "USD" }
                        }
                      }
                    }
                  ]
                }
              }
            ]
            """.trimIndent()
        } else {
            "[]"
        }
        return """
            {
              "products": {
                "totalCount": ${if (matches) 1 else 0},
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": $edges
              }
            }
        """.trimIndent()
    }

    private fun handleUserCheckouts(): String {
        val edges = if (hasCheckout && quantity > 0) {
            """[{"node": ${checkoutBaseJson()}}]"""
        } else {
            "[]"
        }
        return """{"me": {"id": "$BUYER_ID", "checkouts": {"edges": $edges}}}"""
    }

    private fun handleGetCheckout(): String = """{"checkout": ${if (hasCheckout) checkoutBaseJson() else "null"}}"""

    private fun handleCreateCheckout(variables: JsonObject): String {
        val firstLine = variables["input"]!!.jsonObject["lines"]!!.jsonArray.first().jsonObject
        quantity = firstLine["quantity"]!!.jsonPrimitive.int
        hasCheckout = true
        return """{"checkoutCreate": {"checkout": ${checkoutBaseJson()}, "errors": []}}"""
    }

    private fun handleAddLines(variables: JsonObject): String {
        val added = variables["lines"]!!.jsonArray.first().jsonObject["quantity"]!!.jsonPrimitive.int
        quantity += added
        hasCheckout = true
        return """{"checkoutLinesAdd": {"checkout": ${checkoutBaseJson()}, "errors": []}}"""
    }

    private fun handleUpdateLines(variables: JsonObject): String {
        quantity = variables["lines"]!!.jsonArray.first().jsonObject["quantity"]!!.jsonPrimitive.int
        return """{"checkoutLinesUpdate": {"checkout": ${checkoutBaseJson()}, "errors": []}}"""
    }

    private fun handleDeleteLines(): String {
        quantity = 0
        return """{"checkoutLinesDelete": {"checkout": ${checkoutBaseJson()}, "errors": []}}"""
    }

    private fun handleGetCheckoutFlow(): String = """
        {
          "checkout": ${if (hasCheckout) checkoutFlowJson() else "null"},
          "shop": $SHOP_JSON
        }
    """.trimIndent()

    private fun handleUpdateShippingAddress(variables: JsonObject): String {
        val address = variables["shippingAddress"]!!.jsonObject
        shippingStreet = address["streetAddress1"]?.jsonPrimitive?.content
        shippingCity = address["city"]?.jsonPrimitive?.content
        shippingPostal = address["postalCode"]?.jsonPrimitive?.content
        if (selectedDeliveryId == SHIPPING_RATE_ID) {
            selectedDeliveryId = null
        }
        return """
            {
              "checkoutShippingAddressUpdate": {
                "checkout": ${checkoutFlowJson()},
                "errors": []
              },
              "shop": $SHOP_JSON
            }
        """.trimIndent()
    }

    private fun handleUpdateDeliveryMethod(variables: JsonObject): String {
        val raw = variables["deliveryMethodId"]?.jsonPrimitive?.content
        selectedDeliveryId = raw?.takeIf { it != "null" && it.isNotBlank() }
        return """
            {
              "checkoutDeliveryMethodUpdate": {
                "checkout": ${checkoutFlowJson()},
                "errors": []
              },
              "shop": $SHOP_JSON
            }
        """.trimIndent()
    }

    private fun handleUpdateCustomerNote(variables: JsonObject): String {
        customerNote = variables["customerNote"]?.jsonPrimitive?.content.orEmpty()
        return """
            {
              "checkoutCustomerNoteUpdate": {
                "checkout": ${checkoutFlowJson()},
                "errors": []
              },
              "shop": $SHOP_JSON
            }
        """.trimIndent()
    }

    private fun subtotalCents(): Long = quantity * UNIT_PRICE_CENTS

    private fun shippingCents(): Long = if (selectedDeliveryId == SHIPPING_RATE_ID) SHIPPING_PRICE_CENTS else 0L

    private fun formatAmount(cents: Long): String {
        val fraction = (cents % CENTS_DIVISOR).toString().padStart(2, '0')
        return "${cents / CENTS_DIVISOR}.$fraction"
    }

    private fun linesJson(): String = if (quantity <= 0) {
        "[]"
    } else {
        val total = formatAmount(subtotalCents())
        """
        [
          {
            "id": "$LINE_ID",
            "quantity": $quantity,
            "unitPrice": { "gross": { "amount": 1.99, "currency": "USD" } },
            "priorUnitPrice": null,
            "totalPrice": { "gross": { "amount": $total, "currency": "USD" } },
            "priorTotalPrice": null,
            "problems": [],
            "variant": {
              "id": "$VARIANT_ID",
              "name": "$VARIANT_NAME",
              "quantityAvailable": 20,
              "product": {
                "id": "$PRODUCT_ID",
                "name": "$PRODUCT_NAME",
                "thumbnail": null
              }
            }
          }
        ]
        """.trimIndent()
    }

    private fun checkoutBaseJson(): String {
        val subtotal = formatAmount(subtotalCents())
        val shipping = formatAmount(shippingCents())
        val total = formatAmount(subtotalCents() + shippingCents())
        return """
            {
              "id": "$CHECKOUT_ID",
              "channel": { "slug": "default-channel" },
              "quantity": $quantity,
              "updatedAt": "2027-01-02T09:00:00Z",
              "subtotalPrice": { "gross": { "amount": $subtotal, "currency": "USD" } },
              "shippingPrice": { "gross": { "amount": $shipping, "currency": "USD" } },
              "totalPrice": { "gross": { "amount": $total, "currency": "USD" } },
              "lines": ${linesJson()}
            }
        """.trimIndent()
    }

    private fun checkoutFlowJson(): String {
        val subtotal = formatAmount(subtotalCents())
        val shipping = formatAmount(shippingCents())
        val totalCents = subtotalCents() + shippingCents()
        val total = formatAmount(totalCents)
        val addressJson = if (shippingStreet != null) {
            """
            {
              "streetAddress1": "$shippingStreet",
              "streetAddress2": "",
              "city": "${shippingCity ?: "New York"}",
              "postalCode": "${shippingPostal ?: "10001"}"
            }
            """.trimIndent()
        } else {
            "null"
        }
        val shippingMethodsJson = if (shippingStreet != null) {
            """
            [
              {
                "id": "$SHIPPING_RATE_ID",
                "name": "$SHIPPING_RATE_NAME",
                "minimumDeliveryDays": 1,
                "maximumDeliveryDays": 2,
                "price": { "amount": 5.00, "currency": "USD" }
              }
            ]
            """.trimIndent()
        } else {
            "[]"
        }
        val deliveryJson = when (selectedDeliveryId) {
            SHIPPING_RATE_ID -> """
                {
                  "__typename": "Delivery",
                  "id": "delivery-wrapper-1",
                  "shippingMethod": {
                    "id": "$SHIPPING_RATE_ID",
                    "name": "$SHIPPING_RATE_NAME",
                    "price": { "amount": 5.00, "currency": "USD" }
                  }
                }
            """.trimIndent()
            else -> "null"
        }
        val deliveryMethodJson = when (selectedDeliveryId) {
            WAREHOUSE_ID -> """{"__typename":"Warehouse","id":"$WAREHOUSE_ID","name":"$WAREHOUSE_NAME"}"""
            SHIPPING_RATE_ID ->
                """{"__typename":"ShippingMethod","id":"$SHIPPING_RATE_ID","name":"$SHIPPING_RATE_NAME"}"""
            else -> "null"
        }
        return """
            {
              "id": "$CHECKOUT_ID",
              "channel": { "slug": "default-channel" },
              "quantity": $quantity,
              "updatedAt": "2027-01-02T09:00:00Z",
              "isShippingRequired": true,
              "customerNote": "$customerNote",
              "authorizeStatus": "NONE",
              "chargeStatus": "NONE",
              "discount": { "amount": 0.00, "currency": "USD" },
              "totalBalance": { "amount": -$total, "currency": "USD" },
              "subtotalPrice": { "gross": { "amount": $subtotal, "currency": "USD" } },
              "shippingPrice": { "gross": { "amount": $shipping, "currency": "USD" } },
              "totalPrice": { "gross": { "amount": $total, "currency": "USD" } },
              "shippingAddress": $addressJson,
              "delivery": $deliveryJson,
              "deliveryMethod": $deliveryMethodJson,
              "availableCollectionPoints": [
                {
                  "id": "$WAREHOUSE_ID",
                  "name": "$WAREHOUSE_NAME",
                  "isPrivate": false,
                  "clickAndCollectOption": "LOCAL",
                  "address": {
                    "streetAddress1": "Baumana 1",
                    "streetAddress2": "",
                    "city": "Kazan",
                    "postalCode": "420000"
                  }
                }
              ],
              "shippingMethods": $shippingMethodsJson,
              "lines": ${linesJson()}
            }
        """.trimIndent()
    }

    companion object {
        const val BUYER_EMAIL: String = "buyer@example.test"
        const val BUYER_PASSWORD: String = "BuyerPass123!"
        const val PRODUCT_NAME: String = "Apple Juice"
        const val WAREHOUSE_NAME: String = "1K Central"
        const val SHIPPING_RATE_NAME: String = "Courier Standard"

        private const val TEST_ACCESS_TOKEN: String = "test.access.token"
        private const val TEST_REFRESH_TOKEN: String = "test.refresh.token"
        private const val BUYER_ID: String = "VXNlcjo1MDE="
        private const val PRODUCT_ID: String = "UHJvZHVjdDoxMDE="
        private const val VARIANT_ID: String = "UHJvZHVjdFZhcmlhbnQ6Mzg0"
        private const val VARIANT_NAME: String = "1L"
        private const val LINE_ID: String = "Q2hlY2tvdXRMaW5lOjEwMQ=="
        private const val CHECKOUT_ID: String = "Q2hlY2tvdXQ6MTEyMjMzNDQtNTU2Ni03Nzg4LTk5MDAtYWFiYmNjZGRlZWZm"
        private const val WAREHOUSE_ID: String = "V2FyZWhvdXNlOjE="
        private const val SHIPPING_RATE_ID: String = "U2hpcHBpbmdNZXRob2Q6MQ=="
        private const val UNIT_PRICE_CENTS: Long = 199L
        private const val SHIPPING_PRICE_CENTS: Long = 500L
        private const val CENTS_DIVISOR: Long = 100L

        private const val BUYER_USER_JSON: String = """
            {
              "id": "$BUYER_ID",
              "isStaff": false,
              "isActive": true,
              "userPermissions": [],
              "accessibleChannels": [],
              "permissionGroups": []
            }
        """

        private const val SHOP_JSON: String = """
            {
              "name": "Saleor Test Store",
              "defaultCountry": { "code": "US" },
              "availablePaymentGateways": []
            }
        """
    }
}
