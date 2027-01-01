package ru.oneklass.products.feature.orders.impl.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.core.network.exception.SaleorGraphQlError
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult

private const val SANDBOX_URL: String = "https://store-bmtvxslx.eu.saleor.cloud/graphql/"
private const val HTTP_OK_MIN: Int = 200
private const val HTTP_OK_MAX: Int = 299
private const val HTTP_UNAUTHORIZED: Int = 401
private const val HTTP_FORBIDDEN: Int = 403
private const val HTTP_SERVER_ERROR_MIN: Int = 500
private const val HTTP_SERVER_ERROR_MAX: Int = 599

@Serializable
private data class OrdersGraphQlRequestBody(val operationName: String, val query: String, val variables: JsonObject)

internal val ordersTestJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = false
    explicitNulls = false
}

internal fun ordersJsonHeaders(): Headers = headersOf(
    HttpHeaders.ContentType,
    ContentType.Application.Json.toString()
)

internal suspend fun HttpRequestData.readGraphQlRequest(): JsonObject =
    ordersTestJson.parseToJsonElement(body.toByteArray().decodeToString()).jsonObject

internal fun MockRequestHandleScope.respondJson(json: String, status: HttpStatusCode = HttpStatusCode.OK) =
    respond(content = json, status = status, headers = ordersJsonHeaders())

internal class MockEngineOrdersGraphQlClient(
    engine: HttpClientEngine,
    private val tokenProvider: () -> String? = { "test-buyer-token" }
) : SaleorGraphQlClient {
    private val httpClient = HttpClient(engine) {
        expectSuccess = false
    }

    override suspend fun <T> execute(operation: SaleorOperation<T>): SaleorResult<T> {
        val token = if (operation.requiresAuth) {
            tokenProvider()?.takeIf { it.isNotBlank() }
                ?: return SaleorResult.Failure(SaleorNetworkError.Unauthorized())
        } else {
            null
        }
        return try {
            val payload = ordersTestJson.encodeToString(
                OrdersGraphQlRequestBody.serializer(),
                OrdersGraphQlRequestBody(operation.operationName, operation.query, operation.variables)
            )
            val response = httpClient.post(SANDBOX_URL) {
                contentType(ContentType.Application.Json)
                if (token != null) {
                    header(HttpHeaders.Authorization, "Bearer $token")
                }
                setBody(payload)
            }
            parseResponse(response.status.value, response.bodyAsText(), operation)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: SocketTimeoutException) {
            SaleorResult.Failure(SaleorNetworkError.Timeout)
        } catch (_: IOException) {
            SaleorResult.Failure(SaleorNetworkError.NetworkUnavailable)
        }
    }

    override fun close() {
        httpClient.close()
    }

    private fun <T> parseResponse(statusCode: Int, bodyText: String, operation: SaleorOperation<T>): SaleorResult<T> =
        when (statusCode) {
            in HTTP_OK_MIN..HTTP_OK_MAX -> decodeEnvelope(bodyText, operation)
            HTTP_UNAUTHORIZED -> SaleorResult.Failure(SaleorNetworkError.Unauthorized())
            HTTP_FORBIDDEN -> SaleorResult.Failure(SaleorNetworkError.Forbidden())
            in HTTP_SERVER_ERROR_MIN..HTTP_SERVER_ERROR_MAX ->
                SaleorResult.Failure(SaleorNetworkError.ServerError(statusCode))
            else -> SaleorResult.Failure(SaleorNetworkError.HttpClientError(statusCode))
        }

    private fun <T> decodeEnvelope(bodyText: String, operation: SaleorOperation<T>): SaleorResult<T> {
        val root = try {
            ordersTestJson.parseToJsonElement(bodyText) as? JsonObject
        } catch (_: SerializationException) {
            null
        }
        val errors = root?.let(::extractGraphQlErrors)
        val dataElement = root?.get("data")
        return when {
            root == null -> SaleorResult.Failure(SaleorNetworkError.InvalidJson)
            !errors.isNullOrEmpty() -> SaleorResult.Failure(classifyErrors(errors))
            dataElement == null || dataElement is JsonNull -> SaleorResult.Failure(SaleorNetworkError.EmptyData)
            else -> decodeData(dataElement, operation)
        }
    }

    private fun <T> decodeData(
        dataElement: kotlinx.serialization.json.JsonElement,
        operation: SaleorOperation<T>
    ): SaleorResult<T> {
        val decoded = try {
            ordersTestJson.decodeFromJsonElement(operation.dataDeserializer, dataElement)
        } catch (_: SerializationException) {
            null
        }
        return if (decoded == null) {
            SaleorResult.Failure(SaleorNetworkError.InvalidJson)
        } else {
            SaleorResult.Success(decoded)
        }
    }

    private fun classifyErrors(errors: List<SaleorGraphQlError>): SaleorNetworkError {
        val firstCode = errors.firstNotNullOfOrNull { it.code?.uppercase(Locale.ROOT) }
        return when (firstCode) {
            "PERMISSIONDENIED", "FORBIDDEN" -> SaleorNetworkError.Forbidden(firstCode)
            "INVALIDTOKENERROR", "EXPIREDSIGNATUREERROR" -> SaleorNetworkError.Unauthorized(firstCode)
            else -> SaleorNetworkError.GraphQlErrors(errors)
        }
    }

    private fun extractGraphQlErrors(root: JsonObject): List<SaleorGraphQlError> {
        val array = root["errors"] as? JsonArray ?: return emptyList()
        return array.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val message = (obj["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val ext = obj["extensions"] as? JsonObject
            val code = (ext?.get("code") as? JsonPrimitive)?.contentOrNull
                ?: ((ext?.get("exception") as? JsonObject)?.get("code") as? JsonPrimitive)?.contentOrNull
            SaleorGraphQlError(code = code, path = emptyList(), safeMessage = message)
        }
    }
}

internal fun sampleOrderJson(
    id: String,
    ownerId: String = "buyer-1",
    number: String = "1001",
    status: String = "UNFULFILLED",
    paymentStatus: String = "FULLY_CHARGED",
    isPaid: Boolean = true,
    isPickup: Boolean = true,
    totalAmount: String = "12.50",
    currency: String = "USD",
    metadataJson: String = "",
    fulfillmentsJson: String = "",
    linesJson: String = defaultOrderLineJson(currency)
): String {
    val deliveryMethodJson = if (isPickup) {
        """{ "__typename": "Warehouse", "id": "wh-1", "name": "1K Central", "slug": "store-central" }"""
    } else {
        """{ "__typename": "ShippingMethod", "id": "sm-1", "name": "Partner Courier" }"""
    }
    val collectionPoint = if (isPickup) "\"1K Central\"" else "null"
    val shippingMethod = if (isPickup) "null" else "\"Partner Courier\""
    return """
        {
          "id": "$id",
          "number": "$number",
          "created": "2027-01-01T10:00:00+00:00",
          "updatedAt": "2027-01-01T10:15:00+00:00",
          "status": "$status",
          "statusDisplay": "$status",
          "isPaid": $isPaid,
          "paymentStatus": "$paymentStatus",
          "chargeStatus": "${if (isPaid) "FULL" else "NONE"}",
          "authorizeStatus": "${if (isPaid) "FULL" else "NONE"}",
          "channel": { "slug": "default-channel" },
          "user": { "id": "$ownerId" },
          "collectionPointName": $collectionPoint,
          "shippingMethodName": $shippingMethod,
          "deliveryMethod": $deliveryMethodJson,
          "shippingAddress": {
            "streetAddress1": "Lenina 10",
            "streetAddress2": "Apt 4",
            "city": "Kazan",
            "postalCode": "420000"
          },
          "subtotal": { "gross": { "amount": 10.50, "currency": "$currency" } },
          "shippingPrice": { "gross": { "amount": 2.00, "currency": "$currency" } },
          "undiscountedTotal": { "gross": { "amount": 14.00, "currency": "$currency" } },
          "total": { "gross": { "amount": $totalAmount, "currency": "$currency" } },
          "totalAuthorized": { "amount": $totalAmount, "currency": "$currency" },
          "totalCharged": { "amount": $totalAmount, "currency": "$currency" },
          "totalBalance": { "amount": -1.50, "currency": "$currency" },
          "voucherCode": "FRESH10",
          "customerNote": "Ring bell",
          "metadata": [$metadataJson],
          "fulfillments": [$fulfillmentsJson],
          "lines": [$linesJson]
        }
    """.trimIndent()
}

internal fun defaultOrderLineJson(currency: String = "USD"): String = """
    {
      "id": "line-1",
      "productName": "Apple Juice",
      "variantName": "1L",
      "productVariantId": "var-1",
      "quantity": 2,
      "quantityFulfilled": 1,
      "thumbnail": { "url": "https://cdn.example.test/apple.jpg" },
      "unitPrice": { "gross": { "amount": 5.25, "currency": "$currency" } },
      "undiscountedUnitPrice": { "gross": { "amount": 6.00, "currency": "$currency" } },
      "totalPrice": { "gross": { "amount": 10.50, "currency": "$currency" } },
      "undiscountedTotalPrice": { "gross": { "amount": 12.00, "currency": "$currency" } }
    }
""".trimIndent()
