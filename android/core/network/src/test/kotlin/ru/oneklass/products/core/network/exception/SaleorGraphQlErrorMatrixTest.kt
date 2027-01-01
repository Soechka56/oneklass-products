package ru.oneklass.products.core.network.exception

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.network.client.SaleorNetworkConfig
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.core.network.client.ShopResponseData
import ru.oneklass.products.core.network.client.TEST_ENDPOINT_URL
import ru.oneklass.products.core.network.client.TokenCreateData
import ru.oneklass.products.core.network.client.createSaleorGraphQlClient
import ru.oneklass.products.core.network.client.jsonHeaders
import ru.oneklass.products.core.network.client.plainTextHeaders

class SaleorGraphQlErrorMatrixTest {

    private val shopQuery = SaleorOperation(
        operationName = "ShopQuery",
        query = "query ShopQuery { shop { name } }",
        dataDeserializer = ShopResponseData.serializer()
    )

    @Test
    fun `when ktor request timeout or socket timeout occurs then timeout error is returned`() = runTest {
        val exceptions = listOf(
            HttpRequestTimeoutException(TEST_ENDPOINT_URL, 10_000L),
            SocketTimeoutException("Read timed out"),
            InterruptedIOException("timeout")
        )

        exceptions.forEach { failure ->
            val engine = MockEngine { throw failure }
            val result = createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                engine = engine
            ).use { it.execute(shopQuery) }

            assertEquals(SaleorResult.Failure(SaleorNetworkError.Timeout), result)
        }
    }

    @Test
    fun `when io exception occurs then network unavailable error is returned`() = runTest {
        val engine = MockEngine { throw IOException("Unable to resolve host") }

        val result = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine
        ).use { it.execute(shopQuery) }

        assertEquals(SaleorResult.Failure(SaleorNetworkError.NetworkUnavailable), result)
    }

    @Test
    fun `when http 401 or 403 is returned then unauthorized or forbidden is returned`() = runTest {
        val unauthorizedEngine = MockEngine {
            respond(content = "", status = HttpStatusCode.Unauthorized, headers = plainTextHeaders())
        }
        val forbiddenEngine = MockEngine {
            respond(
                content = """{"errors":[{"message":"Forbidden","extensions":{"code":"PermissionDenied"}}]}""",
                status = HttpStatusCode.Forbidden,
                headers = jsonHeaders()
            )
        }

        val unauthorized = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = unauthorizedEngine
        ).use { it.execute(shopQuery) }

        val forbidden = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = forbiddenEngine
        ).use { it.execute(shopQuery) }

        assertEquals(SaleorResult.Failure(SaleorNetworkError.Unauthorized()), unauthorized)
        assertEquals(SaleorResult.Failure(SaleorNetworkError.Forbidden("PermissionDenied")), forbidden)
    }

    @Test
    fun `when http 429 is returned then rate limited preserves numeric retry after header`() = runTest {
        val withRetryAfter = MockEngine {
            respond(
                content = "Too Many Requests",
                status = HttpStatusCode.TooManyRequests,
                headers = headersOf(HttpHeaders.RetryAfter, "45")
            )
        }
        val withoutRetryAfter = MockEngine {
            respond(
                content = "Too Many Requests",
                status = HttpStatusCode.TooManyRequests,
                headers = plainTextHeaders()
            )
        }

        val futureHttpDate = ZonedDateTime.now(ZoneOffset.UTC)
            .plusSeconds(120)
            .format(DateTimeFormatter.RFC_1123_DATE_TIME)
        val withHttpDate = MockEngine {
            respond(
                content = "Too Many Requests",
                status = HttpStatusCode.TooManyRequests,
                headers = headersOf(HttpHeaders.RetryAfter, futureHttpDate)
            )
        }

        val limitedWithDelay = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = withRetryAfter
        ).use { it.execute(shopQuery) }

        val limitedWithoutDelay = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = withoutRetryAfter
        ).use { it.execute(shopQuery) }

        val limitedWithDate = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = withHttpDate
        ).use { it.execute(shopQuery) }

        assertEquals(SaleorResult.Failure(SaleorNetworkError.RateLimited(45L)), limitedWithDelay)
        assertEquals(SaleorResult.Failure(SaleorNetworkError.RateLimited(null)), limitedWithoutDelay)
        val dateError = (limitedWithDate as SaleorResult.Failure).error as SaleorNetworkError.RateLimited
        assertTrue((dateError.retryAfterSeconds ?: -1L) in 1L..120L)
    }

    @Test
    fun `when http 5xx or other 4xx is returned then server error or http client error is returned`() = runTest {
        val statuses = listOf(
            HttpStatusCode.InternalServerError to SaleorNetworkError.ServerError(500),
            HttpStatusCode.ServiceUnavailable to SaleorNetworkError.ServerError(503),
            HttpStatusCode.BadRequest to SaleorNetworkError.HttpClientError(400),
            HttpStatusCode.NotFound to SaleorNetworkError.HttpClientError(404)
        )

        statuses.forEach { (status, expectedError) ->
            val engine = MockEngine {
                respond(content = "error", status = status, headers = plainTextHeaders())
            }
            val result = createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                engine = engine
            ).use { it.execute(shopQuery) }

            assertEquals(SaleorResult.Failure(expectedError), result)
        }
    }

    @Test
    fun `when http 200 body is malformed json or not graphql envelope then invalid json is returned`() = runTest {
        val brokenBodies = listOf(
            "",
            "<html>Gateway</html>",
            """{"data":""",
            """[1, 2, 3]""",
            """{"status":"ok"}""",
            """{"data":{"shop":{"name":"ok"}},"errors":"not-an-array"}"""
        )

        brokenBodies.forEach { body ->
            val engine = MockEngine {
                respond(content = body, status = HttpStatusCode.OK, headers = jsonHeaders())
            }
            val result = createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                engine = engine
            ).use { it.execute(shopQuery) }

            assertEquals(SaleorResult.Failure(SaleorNetworkError.InvalidJson), result)
        }
    }

    @Test
    fun `when graphql errors include permission denied or jwt codes then forbidden or unauthorized is returned`() =
        runTest {
            val cases = listOf(
                """{"data":null,"errors":[{"message":"Denied",""" +
                    """"extensions":{"exception":{"code":"PermissionDenied"}}}]}"""
                    to SaleorNetworkError.Forbidden("PermissionDenied"),
                """{"data":null,"errors":[{"message":"Invalid token",""" +
                    """"extensions":{"exception":{"code":"InvalidTokenError"}}}]}"""
                    to SaleorNetworkError.Unauthorized("InvalidTokenError"),
                """{"data":null,"errors":[{"message":"Expired",""" +
                    """"extensions":{"exception":{"code":"ExpiredSignatureError"}}}]}"""
                    to SaleorNetworkError.Unauthorized("ExpiredSignatureError"),
                """{"data":null,"errors":[{"message":"Expired","extensions":{"code":"JSONWebTokenExpired"}}]}"""
                    to SaleorNetworkError.Unauthorized("JSONWebTokenExpired")
            )

            cases.forEach { (body, expected) ->
                val engine = MockEngine {
                    respond(content = body, status = HttpStatusCode.OK, headers = jsonHeaders())
                }
                val result = createSaleorGraphQlClient(
                    config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                    engine = engine
                ).use { it.execute(shopQuery) }

                assertEquals(SaleorResult.Failure(expected), result)
            }
        }

    @Test
    fun `when graphql returns generic errors then graphql errors preserves code path and safe message`() = runTest {
        val engine = MockEngine {
            respond(
                content = """
                    {
                      "data": null,
                      "errors": [
                        {
                          "message": "Unknown channel",
                          "path": ["products", 0, "pricing"],
                          "extensions": { "code": "GRAPHQL_VALIDATION_FAILED" }
                        }
                      ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = jsonHeaders()
            )
        }

        val result = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine
        ).use { it.execute(shopQuery) }

        assertEquals(
            SaleorResult.Failure(
                SaleorNetworkError.GraphQlErrors(
                    listOf(
                        SaleorGraphQlError(
                            code = "GRAPHQL_VALIDATION_FAILED",
                            path = listOf("products", "0", "pricing"),
                            safeMessage = "Unknown channel"
                        )
                    )
                )
            ),
            result
        )
    }

    @Test
    fun `when http 200 has null data without errors then empty data error is returned`() = runTest {
        val engine = MockEngine {
            respond(
                content = """{"data":null}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders()
            )
        }

        val result = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine
        ).use { it.execute(shopQuery) }

        assertEquals(SaleorResult.Failure(SaleorNetworkError.EmptyData), result)
    }

    @Test
    fun `when mutation payload returns business errors then mutation errors is returned`() = runTest {
        val engine = MockEngine {
            respond(
                content = """
                    {
                      "data": {
                        "tokenCreate": {
                          "token": null,
                          "errors": [
                            {
                              "field": "email",
                              "code": "INVALID_CREDENTIALS",
                              "message": "Please, enter valid credentials"
                            }
                          ]
                        }
                      }
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = jsonHeaders()
            )
        }

        val operation = SaleorOperation(
            operationName = "TokenCreate",
            query = "mutation TokenCreate { tokenCreate { token errors { field code message } } }",
            isMutation = true,
            dataDeserializer = TokenCreateData.serializer(),
            extractMutationErrors = { data ->
                data.tokenCreate.errors.map {
                    SaleorMutationError(field = it.field, code = it.code, safeMessage = it.message)
                }
            }
        )

        val result = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine
        ).use { it.execute(operation) }

        assertTrue(result is SaleorResult.Failure)
        val error = (result as SaleorResult.Failure).error as SaleorNetworkError.MutationErrors
        assertEquals(
            listOf(
                SaleorMutationError(
                    field = "email",
                    code = "INVALID_CREDENTIALS",
                    safeMessage = "Please, enter valid credentials"
                )
            ),
            error.errors
        )
    }
}
