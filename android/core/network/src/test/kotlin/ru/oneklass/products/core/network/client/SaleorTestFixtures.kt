package ru.oneklass.products.core.network.client

import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import ru.oneklass.products.core.network.exception.SaleorMutationError

internal const val TEST_ENDPOINT_URL: String = "https://store-bmtvxslx.eu.saleor.cloud/graphql/"

@Serializable
internal data class ShopDto(val name: String)

@Serializable
internal data class ShopResponseData(val shop: ShopDto? = null, val totalCount: Int? = null)

@Serializable
internal data class ExactPriceDto(val amount: JsonPrimitive, val currency: String)

@Serializable
internal data class PriceResponseData(val price: ExactPriceDto)

@Serializable
internal data class RawMutationErrorDto(val field: String? = null, val code: String? = null, val message: String = "")

@Serializable
internal data class TokenCreatePayloadDto(
    val token: String? = null,
    val refreshToken: String? = null,
    val csrfToken: String? = null,
    val errors: List<RawMutationErrorDto> = emptyList()
)

@Serializable
internal data class TokenCreateData(val tokenCreate: TokenCreatePayloadDto)

internal fun jsonHeaders(vararg extra: Pair<String, String>): Headers = Headers.build {
    append(HttpHeaders.ContentType, ContentType.Application.Json.toString())
    extra.forEach { (key, value) -> append(key, value) }
}

internal fun plainTextHeaders(): Headers = headersOf(
    HttpHeaders.ContentType,
    ContentType.Text.Plain.toString()
)

internal suspend fun HttpRequestData.readJsonBody(): JsonObject {
    val raw = body.toByteArray().decodeToString()
    return Json.parseToJsonElement(raw).jsonObject
}

internal class AuthSecretFixture {
    val authHeaderToken: String = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhdXRoIn0.authSig12345"
    val password: String = "VerySecretPassword!2027"
    val email: String = "customer.secret@oneklass.ru"
    val token: String = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJib2R5In0.bodySig67890"
    val refreshToken: String = "refresh-secret-token-98765"
    val csrfToken: String = "csrf-secret-token-54321"
    val pickupCode: String = "482910"
    val cookie: String = "sessionid=super-secret-cookie-value"

    fun allSecretValues(): List<String> = listOf(
        authHeaderToken,
        password,
        email,
        token,
        refreshToken,
        csrfToken,
        pickupCode,
        cookie
    )

    fun buildAuthOperation(): SaleorOperation<TokenCreateData> = SaleorOperation(
        operationName = "TokenCreate",
        query = "mutation TokenCreate(\$email: String!, \$password: String!) { " +
            "tokenCreate(email: \$email, password: \$password) { " +
            "token refreshToken csrfToken errors { field code message } } }",
        variables = buildJsonObject {
            put("email", email)
            put("password", password)
            put("refreshToken", refreshToken)
            put("csrfToken", csrfToken)
            put("pickupCode", pickupCode)
        },
        isMutation = true,
        requiresAuth = true,
        dataDeserializer = TokenCreateData.serializer(),
        extractMutationErrors = { data ->
            data.tokenCreate.errors.map {
                SaleorMutationError(field = it.field, code = it.code, safeMessage = it.message)
            }
        }
    )

    fun mutationErrorResponseJson(): String {
        val message = "Auth failed for $email with password=$password " +
            "token=$token refreshToken=$refreshToken pickupCode=$pickupCode"
        return """
            {
              "data": {
                "tokenCreate": {
                  "token": "$token",
                  "refreshToken": "$refreshToken",
                  "csrfToken": "$csrfToken",
                  "errors": [
                    {
                      "field": "password",
                      "code": "INVALID_CREDENTIALS",
                      "message": "$message"
                    }
                  ]
                }
              }
            }
        """.trimIndent()
    }
}
