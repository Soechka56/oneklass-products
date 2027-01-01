package ru.oneklass.products.core.network.client

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.math.BigDecimal
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult

class SaleorGraphQlRequestTest {

    @Test
    fun `when public operation runs with tokenProvider then authorization header is omitted and provider is unused`() =
        runTest {
            var tokenLookups = 0
            var capturedAuthHeader: String? = "unexpected"
            var capturedAccept: String? = null
            var capturedContentType: ContentType? = null
            var capturedMethod: HttpMethod? = null
            var capturedBodyOperation: String? = null
            var capturedChannelVar: String? = null

            val engine = MockEngine { request ->
                capturedMethod = request.method
                capturedAuthHeader = request.headers[HttpHeaders.Authorization]
                capturedAccept = request.headers[HttpHeaders.Accept]
                capturedContentType = request.body.contentType
                val payload = request.readJsonBody()
                capturedBodyOperation = payload["operationName"]?.jsonPrimitive?.content
                capturedChannelVar = payload["variables"]?.jsonObject?.get("channel")?.jsonPrimitive?.content
                respond(
                    content = """{"data":{"shop":{"name":"1K Store"}}}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders()
                )
            }

            val client = createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                engine = engine,
                tokenProvider = {
                    tokenLookups++
                    "must-not-be-sent-token"
                }
            )

            val result = client.use {
                it.execute(
                    SaleorOperation(
                        operationName = "ShopQuery",
                        query = "query ShopQuery(\$channel: String!) { shop { name } }",
                        variables = buildJsonObject { put("channel", "default-channel") },
                        requiresAuth = false,
                        dataDeserializer = ShopResponseData.serializer()
                    )
                )
            }

            assertEquals(0, tokenLookups)
            assertEquals(HttpMethod.Post, capturedMethod)
            assertNull(capturedAuthHeader)
            assertEquals(ContentType.Application.Json.toString(), capturedAccept)
            assertEquals(ContentType.Application.Json, capturedContentType?.withoutParameters())
            assertEquals("ShopQuery", capturedBodyOperation)
            assertEquals("default-channel", capturedChannelVar)
            assertEquals(
                SaleorResult.Success(ShopResponseData(shop = ShopDto("1K Store"))),
                result
            )
        }

    @Test
    fun `when private operation has valid token then bearer header and exact payload are sent`() = runTest {
        var capturedAuthHeader: String? = null
        var capturedPayload: String? = null
        val expectedQuery = "query MeOrders(\$first: Int!) { me { id } }"

        val engine = MockEngine { request ->
            capturedAuthHeader = request.headers[HttpHeaders.Authorization]
            val body = request.readJsonBody()
            capturedPayload = "${body["operationName"]?.jsonPrimitive?.content}|" +
                "${body["query"]?.jsonPrimitive?.content}|" +
                "${body["variables"]?.jsonObject?.get("first")?.jsonPrimitive?.content}"
            respond(
                content = """{"data":{"shop":{"name":"Private"}}}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders()
            )
        }

        val client = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine,
            tokenProvider = { "  valid-jwt-token-123  " }
        )

        val result = client.use {
            it.execute(
                SaleorOperation(
                    operationName = "MeOrders",
                    query = expectedQuery,
                    variables = buildJsonObject { put("first", 10) },
                    requiresAuth = true,
                    dataDeserializer = ShopResponseData.serializer()
                )
            )
        }

        assertEquals("Bearer valid-jwt-token-123", capturedAuthHeader)
        assertEquals("MeOrders|$expectedQuery|10", capturedPayload)
        assertTrue(result is SaleorResult.Success)
    }

    @Test
    fun `when private operation has missing blank or crlf token then unauthorized is returned without network call`() =
        runTest {
            var requestCount = 0
            val engine = MockEngine {
                requestCount++
                respond(content = """{"data":{}}""", status = HttpStatusCode.OK, headers = jsonHeaders())
            }
            val operation = SaleorOperation(
                operationName = "Me",
                query = "query Me { me { id } }",
                requiresAuth = true,
                dataDeserializer = ShopResponseData.serializer()
            )

            val providers: List<SaleorTokenProvider?> = listOf(
                null,
                SaleorTokenProvider { null },
                SaleorTokenProvider { "   " },
                SaleorTokenProvider { "bad\r\ntoken" }
            )

            providers.forEach { provider ->
                val result = createSaleorGraphQlClient(
                    config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                    engine = engine,
                    tokenProvider = provider
                ).use { it.execute(operation) }

                assertEquals(SaleorResult.Failure(SaleorNetworkError.Unauthorized()), result)
            }
            assertEquals(0, requestCount)
        }

    @Test
    fun `when authenticated request receives 307 redirect then client stops and never follows location`() = runTest {
        val visitedHosts = mutableListOf<String>()
        val engine = MockEngine { request ->
            visitedHosts += request.url.host
            respond(
                content = "",
                status = HttpStatusCode.TemporaryRedirect,
                headers = headersOf(HttpHeaders.Location, "https://evil.example/graphql/")
            )
        }

        val result = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine,
            tokenProvider = { "secret-bearer-token" }
        ).use {
            it.execute(
                SaleorOperation(
                    operationName = "Me",
                    query = "query Me { me { id } }",
                    requiresAuth = true,
                    dataDeserializer = ShopResponseData.serializer()
                )
            )
        }

        assertEquals(listOf("store-bmtvxslx.eu.saleor.cloud"), visitedHosts)
        assertEquals(SaleorResult.Failure(SaleorNetworkError.HttpClientError(307)), result)
    }

    @Test
    fun `when authenticated request receives 302 redirect then client stops and returns http client error`() = runTest {
        var calls = 0
        val engine = MockEngine {
            calls++
            respond(
                content = "",
                status = HttpStatusCode.Found,
                headers = headersOf(HttpHeaders.Location, "https://evil.example/steal")
            )
        }

        val result = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine,
            tokenProvider = { "secret-bearer-token" }
        ).use {
            it.execute(
                SaleorOperation(
                    operationName = "Me",
                    query = "query Me { me { id } }",
                    requiresAuth = true,
                    dataDeserializer = ShopResponseData.serializer()
                )
            )
        }

        assertEquals(1, calls)
        assertEquals(SaleorResult.Failure(SaleorNetworkError.HttpClientError(302)), result)
    }

    @Test
    fun `when response contains decimal price then json element keeps exact precision without double`() = runTest {
        val engine = MockEngine {
            respond(
                content = """{"data":{"price":{"amount":129.90,"currency":"RUB"}}}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders()
            )
        }

        val result = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine
        ).use {
            it.execute(
                SaleorOperation(
                    operationName = "ProductPrice",
                    query = "query ProductPrice { price { amount currency } }",
                    dataDeserializer = PriceResponseData.serializer()
                )
            )
        }

        val success = result as SaleorResult.Success
        assertEquals("129.90", success.data.price.amount.content)
        assertEquals(BigDecimal("129.90"), BigDecimal(success.data.price.amount.content))
        assertEquals("RUB", success.data.price.currency)
    }
}
