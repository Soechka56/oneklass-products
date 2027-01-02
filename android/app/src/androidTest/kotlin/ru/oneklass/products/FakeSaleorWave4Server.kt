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
 * Детерминированный тестовый Saleor-сервер для сквозного инструментального прогона Wave 4:
 * категории + фильтрация каталога, мультивариантный PDP, корзина/оформление/заказы покупателя
 * и очередь сборки + остатки сотрудника через реальный UI и Koin-граф без переключателей ролей.
 */
internal class FakeSaleorWave4Server : SaleorGraphQlClient {
    private enum class ActiveRole {
        BUYER,
        EMPLOYEE
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    private var activeRole: ActiveRole? = null
    private var hasCheckout: Boolean = false
    private var breadQuantity: Int = 0

    override suspend fun <T> execute(operation: SaleorOperation<T>): SaleorResult<T> = synchronized(lock) {
        val payload = dispatch(operation.operationName, operation.variables)
            ?: return@synchronized SaleorResult.Failure(SaleorNetworkError.InvalidJson)
        SaleorResult.Success(json.decodeFromString(operation.dataDeserializer, payload))
    }

    override fun close() = Unit

    private fun dispatch(name: String, variables: JsonObject): String? = when (name) {
        "SaleorTokenCreate" -> handleLogin(variables)
        "SaleorCurrentUser" -> """{"me": ${activeUserJson() ?: "null"}}"""
        "SaleorTokenVerify" -> handleTokenVerify()
        "SaleorTokensDeactivateAll" -> handleLogout()
        "GetCatalogCategories" -> CATEGORIES_JSON
        "GetCatalogProducts" -> handleCatalog(variables)
        "GetProductDetails" -> handleProductDetails(variables)
        "GetCurrentUserCheckouts" -> handleUserCheckouts()
        "GetCheckout" -> """{"checkout": ${if (hasCheckout) checkoutBaseJson() else "null"}}"""
        "CreateCheckout",
        "AddCheckoutLines",
        "UpdateCheckoutLines",
        "DeleteCheckoutLines" -> handleCartMutation(name, variables)
        "GetCheckoutFlow" -> """{"checkout": ${if (hasCheckout) checkoutFlowJson() else "null"}, "shop": $SHOP_JSON}"""
        "GetCustomerOrders" -> handleCustomerOrders()
        "GetCustomerOrderDetails" -> handleCustomerOrderDetails()
        "GetStaffPickingQueue" -> PICKING_QUEUE_JSON
        "GetStaffPickingOrderDetails" -> PICKING_ORDER_DETAILS_JSON
        "GetStaffStocks" -> STAFF_STOCKS_JSON
        "GetStaffWarehouses" -> STAFF_WAREHOUSES_JSON
        else -> null
    }

    private fun activeUserJson(): String? = when (activeRole) {
        ActiveRole.BUYER -> BUYER_USER_JSON
        ActiveRole.EMPLOYEE -> EMPLOYEE_USER_JSON
        null -> null
    }

    private fun handleLogin(variables: JsonObject): String {
        val email = variables["email"]?.jsonPrimitive?.content.orEmpty()
        activeRole = when {
            email.equals(EMPLOYEE_EMAIL, ignoreCase = true) -> ActiveRole.EMPLOYEE
            else -> ActiveRole.BUYER
        }
        val userJson = activeUserJson() ?: BUYER_USER_JSON
        return """
            {
              "tokenCreate": {
                "token": "wave4.access.token",
                "refreshToken": "wave4.refresh.token",
                "csrfToken": "csrf-wave4",
                "user": $userJson,
                "errors": []
              }
            }
        """.trimIndent()
    }

    private fun handleTokenVerify(): String {
        val userJson = activeUserJson()
        return """{"tokenVerify":{"isValid":${userJson != null},"user":${userJson ?: "null"},"errors":[]}}"""
    }

    private fun handleLogout(): String {
        activeRole = null
        return """{"tokensDeactivateAll":{"errors":[]}}"""
    }

    private fun handleCatalog(variables: JsonObject): String {
        val search = variables["search"]?.jsonPrimitive?.content.orEmpty()
        val categories = variables["filter"]?.jsonObject?.get("categories")?.jsonArray
            ?.map { it.jsonPrimitive.content }
            .orEmpty()
        val matched = buildList {
            val coffeeCategoryMatch = categories.isEmpty() || CAT_DRINKS_ID in categories
            val coffeeSearchMatch = search.isBlank() || COFFEE_NAME.contains(search, ignoreCase = true)
            if (coffeeCategoryMatch && coffeeSearchMatch) add(COFFEE_NODE_JSON)

            val breadCategoryMatch = categories.isEmpty() || CAT_BAKERY_ID in categories
            val breadSearchMatch = search.isBlank() || BREAD_NAME.contains(search, ignoreCase = true)
            if (breadCategoryMatch && breadSearchMatch) add(BREAD_NODE_JSON)
        }
        val edges = matched.joinToString(prefix = "[", postfix = "]") { """{"node":$it}""" }
        return """
            {
              "products": {
                "totalCount": ${matched.size},
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": $edges
              }
            }
        """.trimIndent()
    }

    private fun handleProductDetails(variables: JsonObject): String {
        val id = variables["id"]?.jsonPrimitive?.content
        val productJson = when (id) {
            COFFEE_PRODUCT_ID -> COFFEE_DETAILS_JSON
            BREAD_PRODUCT_ID -> BREAD_DETAILS_JSON
            else -> "null"
        }
        return """{"product": $productJson}"""
    }

    private fun handleUserCheckouts(): String {
        val edges = if (hasCheckout && breadQuantity > 0) """[{"node":${checkoutBaseJson()}}]""" else "[]"
        return """{"me":{"id":"$BUYER_ID","checkouts":{"edges":$edges}}}"""
    }

    private fun handleCartMutation(operationName: String, variables: JsonObject): String = when (operationName) {
        "CreateCheckout" -> {
            breadQuantity = variables["input"]!!.jsonObject["lines"]!!.jsonArray.first()
                .jsonObject["quantity"]!!.jsonPrimitive.int
            hasCheckout = true
            """{"checkoutCreate":{"checkout":${checkoutBaseJson()},"errors":[]}}"""
        }
        "AddCheckoutLines" -> {
            breadQuantity += variables["lines"]!!.jsonArray.first().jsonObject["quantity"]!!.jsonPrimitive.int
            hasCheckout = true
            """{"checkoutLinesAdd":{"checkout":${checkoutBaseJson()},"errors":[]}}"""
        }
        "UpdateCheckoutLines" -> {
            breadQuantity = variables["lines"]!!.jsonArray.first().jsonObject["quantity"]!!.jsonPrimitive.int
            """{"checkoutLinesUpdate":{"checkout":${checkoutBaseJson()},"errors":[]}}"""
        }
        else -> {
            breadQuantity = 0
            """{"checkoutLinesDelete":{"checkout":${checkoutBaseJson()},"errors":[]}}"""
        }
    }

    private fun handleCustomerOrders(): String = """
        {
          "me": {
            "id": "$BUYER_ID",
            "orders": {
              "totalCount": 1,
              "pageInfo": { "hasNextPage": false, "endCursor": null },
              "edges": [
                { "cursor": "ord-c1", "node": $CUSTOMER_ORDER_JSON }
              ]
            }
          }
        }
    """.trimIndent()

    private fun handleCustomerOrderDetails(): String = """{"order": $CUSTOMER_ORDER_JSON}"""

    private fun checkoutBaseJson(): String {
        val cents = breadQuantity * BREAD_PRICE_CENTS
        val amount = "${cents / CENTS_DIVISOR}.${(cents % CENTS_DIVISOR).toString().padStart(2, '0')}"
        val lines = if (breadQuantity <= 0) {
            "[]"
        } else {
            """
            [
              {
                "id": "Q2hlY2tvdXRMaW5lOjIwMQ==",
                "quantity": $breadQuantity,
                "unitPrice": { "gross": { "amount": 2.99, "currency": "USD" } },
                "priorUnitPrice": null,
                "totalPrice": { "gross": { "amount": $amount, "currency": "USD" } },
                "priorTotalPrice": null,
                "problems": [],
                "variant": {
                  "id": "$BREAD_VARIANT_ID",
                  "name": "Loaf",
                  "quantityAvailable": 15,
                  "product": {
                    "id": "$BREAD_PRODUCT_ID",
                    "name": "$BREAD_NAME",
                    "thumbnail": null
                  }
                }
              }
            ]
            """.trimIndent()
        }
        return """
            {
              "id": "$CHECKOUT_ID",
              "channel": { "slug": "default-channel" },
              "quantity": $breadQuantity,
              "updatedAt": "2027-01-02T09:00:00Z",
              "subtotalPrice": { "gross": { "amount": $amount, "currency": "USD" } },
              "shippingPrice": { "gross": { "amount": 0.00, "currency": "USD" } },
              "totalPrice": { "gross": { "amount": $amount, "currency": "USD" } },
              "lines": $lines
            }
        """.trimIndent()
    }

    private fun checkoutFlowJson(): String {
        val cents = breadQuantity * BREAD_PRICE_CENTS
        val amount = "${cents / CENTS_DIVISOR}.${(cents % CENTS_DIVISOR).toString().padStart(2, '0')}"
        return """
            {
              "id": "$CHECKOUT_ID",
              "channel": { "slug": "default-channel" },
              "quantity": $breadQuantity,
              "updatedAt": "2027-01-02T09:00:00Z",
              "isShippingRequired": true,
              "customerNote": "",
              "authorizeStatus": "NONE",
              "chargeStatus": "NONE",
              "discount": { "amount": 0.00, "currency": "USD" },
              "totalBalance": { "amount": -$amount, "currency": "USD" },
              "subtotalPrice": { "gross": { "amount": $amount, "currency": "USD" } },
              "shippingPrice": { "gross": { "amount": 0.00, "currency": "USD" } },
              "totalPrice": { "gross": { "amount": $amount, "currency": "USD" } },
              "shippingAddress": null,
              "delivery": null,
              "deliveryMethod": null,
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
              "shippingMethods": [],
              "lines": [
                {
                  "id": "Q2hlY2tvdXRMaW5lOjIwMQ==",
                  "quantity": $breadQuantity,
                  "unitPrice": { "gross": { "amount": 2.99, "currency": "USD" } },
                  "priorUnitPrice": null,
                  "totalPrice": { "gross": { "amount": $amount, "currency": "USD" } },
                  "priorTotalPrice": null,
                  "problems": [],
                  "variant": {
                    "id": "$BREAD_VARIANT_ID",
                    "name": "Loaf",
                    "quantityAvailable": 15,
                    "product": {
                      "id": "$BREAD_PRODUCT_ID",
                      "name": "$BREAD_NAME",
                      "thumbnail": null
                    }
                  }
                }
              ]
            }
        """.trimIndent()
    }

    companion object {
        const val BUYER_EMAIL: String = "buyer@example.test"
        const val BUYER_PASSWORD: String = "BuyerPass123!"
        const val EMPLOYEE_EMAIL: String = "staff@example.test"
        const val EMPLOYEE_PASSWORD: String = "StaffPass123!"

        const val CAT_DRINKS_NAME: String = "Drinks"
        const val CAT_BAKERY_NAME: String = "Bakery"
        const val COFFEE_NAME: String = "Arabica Coffee"
        const val COFFEE_VARIANT_SMALL: String = "250g"
        const val COFFEE_VARIANT_LARGE: String = "1kg"
        const val BREAD_NAME: String = "Sourdough Bread"
        const val ORDER_NUMBER: String = "301"
        const val WAREHOUSE_NAME: String = "1K Central"

        private const val CAT_DRINKS_ID: String = "Q2F0ZWdvcnk6MQ=="
        private const val CAT_BAKERY_ID: String = "Q2F0ZWdvcnk6Mg=="
        private const val BUYER_ID: String = "VXNlcjo1MDE="
        private const val EMPLOYEE_ID: String = "VXNlcjo2MDE="
        private const val COFFEE_PRODUCT_ID: String = "UHJvZHVjdDoyMDE="
        private const val COFFEE_VARIANT_SMALL_ID: String = "UHJvZHVjdFZhcmlhbnQ6NDAx"
        private const val COFFEE_VARIANT_LARGE_ID: String = "UHJvZHVjdFZhcmlhbnQ6NDAy"
        private const val BREAD_PRODUCT_ID: String = "UHJvZHVjdDoyMDI="
        private const val BREAD_VARIANT_ID: String = "UHJvZHVjdFZhcmlhbnQ6NDAz"
        private const val ORDER_ID: String = "T3JkZXI6MzAx"
        private const val CHECKOUT_ID: String = "Q2hlY2tvdXQ6MjAy"
        private const val WAREHOUSE_ID: String = "V2FyZWhvdXNlOjE="
        private const val BREAD_PRICE_CENTS: Long = 299L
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

        private const val EMPLOYEE_USER_JSON: String = """
            {
              "id": "$EMPLOYEE_ID",
              "isStaff": true,
              "isActive": true,
              "userPermissions": [
                { "code": "MANAGE_ORDERS", "name": "Manage orders" },
                { "code": "MANAGE_PRODUCTS", "name": "Manage products" }
              ],
              "accessibleChannels": [
                { "slug": "default-channel", "name": "Default Channel", "currencyCode": "USD" }
              ],
              "permissionGroups": [{ "name": "Store Staff" }]
            }
        """

        private const val CATEGORIES_JSON: String = """
            {
              "categories": {
                "edges": [
                  { "node": { "id": "$CAT_DRINKS_ID", "name": "$CAT_DRINKS_NAME", "products": { "totalCount": 1 } } },
                  { "node": { "id": "$CAT_BAKERY_ID", "name": "$CAT_BAKERY_NAME", "products": { "totalCount": 1 } } }
                ]
              }
            }
        """

        private const val COFFEE_NODE_JSON: String = """
            {
              "id": "$COFFEE_PRODUCT_ID",
              "name": "$COFFEE_NAME",
              "isAvailable": true,
              "thumbnail": null,
              "variants": [
                {
                  "id": "$COFFEE_VARIANT_SMALL_ID",
                  "name": "$COFFEE_VARIANT_SMALL",
                  "quantityAvailable": 20,
                  "pricing": { "price": { "gross": { "amount": 4.50, "currency": "USD" } } }
                },
                {
                  "id": "$COFFEE_VARIANT_LARGE_ID",
                  "name": "$COFFEE_VARIANT_LARGE",
                  "quantityAvailable": 10,
                  "pricing": { "price": { "gross": { "amount": 15.90, "currency": "USD" } } }
                }
              ]
            }
        """

        private const val BREAD_NODE_JSON: String = """
            {
              "id": "$BREAD_PRODUCT_ID",
              "name": "$BREAD_NAME",
              "isAvailable": true,
              "thumbnail": null,
              "variants": [
                {
                  "id": "$BREAD_VARIANT_ID",
                  "name": "Loaf",
                  "quantityAvailable": 15,
                  "pricing": { "price": { "gross": { "amount": 2.99, "currency": "USD" } } }
                }
              ]
            }
        """

        private const val COFFEE_DETAILS_JSON: String = """
            {
              "id": "$COFFEE_PRODUCT_ID",
              "name": "$COFFEE_NAME",
              "description": "Fresh roasted arabica beans",
              "isAvailable": true,
              "category": { "id": "$CAT_DRINKS_ID", "name": "$CAT_DRINKS_NAME" },
              "thumbnail": null,
              "media": [],
              "variants": [
                {
                  "id": "$COFFEE_VARIANT_SMALL_ID",
                  "name": "$COFFEE_VARIANT_SMALL",
                  "sku": "COF-250",
                  "quantityAvailable": 20,
                  "pricing": { "price": { "gross": { "amount": 4.50, "currency": "USD" } } }
                },
                {
                  "id": "$COFFEE_VARIANT_LARGE_ID",
                  "name": "$COFFEE_VARIANT_LARGE",
                  "sku": "COF-1000",
                  "quantityAvailable": 10,
                  "pricing": { "price": { "gross": { "amount": 15.90, "currency": "USD" } } }
                }
              ]
            }
        """

        private const val BREAD_DETAILS_JSON: String = """
            {
              "id": "$BREAD_PRODUCT_ID",
              "name": "$BREAD_NAME",
              "description": "Artisan sourdough loaf",
              "isAvailable": true,
              "category": { "id": "$CAT_BAKERY_ID", "name": "$CAT_BAKERY_NAME" },
              "thumbnail": null,
              "media": [],
              "variants": [
                {
                  "id": "$BREAD_VARIANT_ID",
                  "name": "Loaf",
                  "sku": "BRD-01",
                  "quantityAvailable": 15,
                  "pricing": { "price": { "gross": { "amount": 2.99, "currency": "USD" } } }
                }
              ]
            }
        """

        private const val CUSTOMER_ORDER_JSON: String = """
            {
              "id": "$ORDER_ID",
              "number": "$ORDER_NUMBER",
              "created": "2027-01-02T09:00:00Z",
              "updatedAt": "2027-01-02T09:05:00Z",
              "status": "UNFULFILLED",
              "statusDisplay": "Unfulfilled",
              "isPaid": true,
              "paymentStatus": "FULLY_CHARGED",
              "chargeStatus": "FULL",
              "authorizeStatus": "FULL",
              "channel": { "slug": "default-channel" },
              "user": { "id": "$BUYER_ID" },
              "collectionPointName": "$WAREHOUSE_NAME",
              "shippingMethodName": null,
              "deliveryMethod": {
                "__typename": "Warehouse",
                "id": "$WAREHOUSE_ID",
                "name": "$WAREHOUSE_NAME",
                "slug": "default-channel"
              },
              "shippingAddress": null,
              "subtotal": { "gross": { "amount": 4.50, "currency": "USD" } },
              "shippingPrice": { "gross": { "amount": 0.00, "currency": "USD" } },
              "undiscountedTotal": { "gross": { "amount": 4.50, "currency": "USD" } },
              "total": { "gross": { "amount": 4.50, "currency": "USD" } },
              "totalAuthorized": { "amount": 4.50, "currency": "USD" },
              "totalCharged": { "amount": 4.50, "currency": "USD" },
              "totalBalance": { "amount": 0.00, "currency": "USD" },
              "voucherCode": null,
              "customerNote": null,
              "metadata": [],
              "fulfillments": [],
              "lines": [
                {
                  "id": "T3JkZXJMaW5lOjEwMQ==",
                  "productName": "$COFFEE_NAME",
                  "variantName": "$COFFEE_VARIANT_SMALL",
                  "productVariantId": "$COFFEE_VARIANT_SMALL_ID",
                  "quantity": 1,
                  "quantityFulfilled": 0,
                  "thumbnail": null,
                  "unitPrice": { "gross": { "amount": 4.50, "currency": "USD" } },
                  "undiscountedUnitPrice": { "gross": { "amount": 4.50, "currency": "USD" } },
                  "totalPrice": { "gross": { "amount": 4.50, "currency": "USD" } },
                  "undiscountedTotalPrice": { "gross": { "amount": 4.50, "currency": "USD" } }
                }
              ]
            }
        """

        private const val PICKING_QUEUE_JSON: String = """
            {
              "orders": {
                "totalCount": 1,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": [
                  {
                    "cursor": "pick-c1",
                    "node": {
                      "id": "$ORDER_ID",
                      "number": "$ORDER_NUMBER",
                      "status": "UNFULFILLED",
                      "created": "2027-01-02T09:00:00Z",
                      "isPaid": true,
                      "paymentStatus": "FULLY_CHARGED",
                      "channel": { "slug": "default-channel" },
                      "collectionPointName": "$WAREHOUSE_NAME",
                      "shippingMethodName": null,
                      "deliveryMethod": {
                        "__typename": "Warehouse",
                        "id": "$WAREHOUSE_ID",
                        "name": "$WAREHOUSE_NAME",
                        "slug": "default-channel"
                      },
                      "metadata": [],
                      "total": { "gross": { "amount": 4.50, "currency": "USD" } },
                      "fulfillments": [],
                      "lines": [{ "id": "T3JkZXJMaW5lOjEwMQ==" }]
                    }
                  }
                ]
              }
            }
        """

        private const val PICKING_ORDER_DETAILS_JSON: String = """
            {
              "order": {
                "id": "$ORDER_ID",
                "number": "$ORDER_NUMBER",
                "status": "UNFULFILLED",
                "created": "2027-01-02T09:00:00Z",
                "isPaid": true,
                "paymentStatus": "FULLY_CHARGED",
                "channel": { "slug": "default-channel" },
                "collectionPointName": "$WAREHOUSE_NAME",
                "shippingMethodName": null,
                "deliveryMethod": {
                  "__typename": "Warehouse",
                  "id": "$WAREHOUSE_ID",
                  "name": "$WAREHOUSE_NAME",
                  "slug": "default-channel"
                },
                "metadata": [],
                "total": { "gross": { "amount": 4.50, "currency": "USD" } },
                "fulfillments": [],
                "lines": [
                  {
                    "id": "T3JkZXJMaW5lOjEwMQ==",
                    "productName": "$COFFEE_NAME",
                    "variantName": "$COFFEE_VARIANT_SMALL",
                    "productSku": "COF-250",
                    "productVariantId": "$COFFEE_VARIANT_SMALL_ID",
                    "quantity": 2,
                    "quantityFulfilled": 0,
                    "quantityToFulfill": 2,
                    "allocations": [
                      {
                        "quantity": 2,
                        "warehouse": { "id": "$WAREHOUSE_ID", "name": "$WAREHOUSE_NAME", "slug": "default-channel" }
                      }
                    ]
                  }
                ]
              }
            }
        """

        private const val STAFF_STOCKS_JSON: String = """
            {
              "stocks": {
                "totalCount": 1,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": [
                  {
                    "cursor": "stock-c1",
                    "node": {
                      "id": "U3RvY2s6NDAx",
                      "quantity": 25,
                      "quantityAllocated": 3,
                      "quantityReserved": 2,
                      "warehouse": { "id": "$WAREHOUSE_ID", "name": "$WAREHOUSE_NAME", "slug": "default-channel" },
                      "productVariant": {
                        "id": "$COFFEE_VARIANT_SMALL_ID",
                        "name": "$COFFEE_VARIANT_SMALL",
                        "sku": "COF-250",
                        "quantityAvailable": 20,
                        "product": {
                          "id": "$COFFEE_PRODUCT_ID",
                          "name": "$COFFEE_NAME",
                          "thumbnail": null
                        }
                      }
                    }
                  }
                ]
              }
            }
        """

        private const val STAFF_WAREHOUSES_JSON: String = """
            {
              "warehouses": {
                "edges": [
                  { "node": { "id": "$WAREHOUSE_ID", "name": "$WAREHOUSE_NAME", "slug": "default-channel" } }
                ]
              }
            }
        """

        private const val SHOP_JSON: String = """
            {
              "name": "Saleor Wave 4 Store",
              "defaultCountry": { "code": "US" },
              "fulfillmentAllowUnpaid": false,
              "availablePaymentGateways": []
            }
        """
    }
}
