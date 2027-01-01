package ru.oneklass.products.core.network.client

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.network.exception.SaleorGraphQlError
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult

class SaleorGraphQlResilienceAndSecurityTest {

    @Test
    fun `when partial data and errors arrive then reject fails and allow partial succeeds with partial errors`() =
        runTest {
            val responseJson = """
                {
                  "data": { "shop": { "name": "1K Store" } },
                  "errors": [
                    {
                      "message": "Warehouse temporarily unavailable",
                      "path": ["products"],
                      "extensions": { "code": "WAREHOUSE_UNAVAILABLE" }
                    }
                  ]
                }
            """.trimIndent()

            val rejectEngine = MockEngine {
                respond(content = responseJson, status = HttpStatusCode.OK, headers = jsonHeaders())
            }
            val allowEngine = MockEngine {
                respond(content = responseJson, status = HttpStatusCode.OK, headers = jsonHeaders())
            }

            val rejected = createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                engine = rejectEngine
            ).use {
                it.execute(
                    SaleorOperation(
                        operationName = "Catalog",
                        query = "query Catalog { shop { name } }",
                        partialDataPolicy = PartialDataPolicy.REJECT,
                        dataDeserializer = ShopResponseData.serializer()
                    )
                )
            }

            val allowed = createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                engine = allowEngine
            ).use {
                it.execute(
                    SaleorOperation(
                        operationName = "Catalog",
                        query = "query Catalog { shop { name } }",
                        partialDataPolicy = PartialDataPolicy.ALLOW_PARTIAL,
                        dataDeserializer = ShopResponseData.serializer()
                    )
                )
            }

            val expectedError = SaleorGraphQlError(
                code = "WAREHOUSE_UNAVAILABLE",
                path = listOf("products"),
                safeMessage = "Warehouse temporarily unavailable"
            )
            assertEquals(SaleorResult.Failure(SaleorNetworkError.GraphQlErrors(listOf(expectedError))), rejected)
            assertEquals(
                SaleorResult.Success(
                    data = ShopResponseData(shop = ShopDto("1K Store")),
                    partialErrors = listOf(expectedError)
                ),
                allowed
            )
        }

    @Test
    fun `when partial data arrives with expired token error then allow partial still returns unauthorized`() = runTest {
        val engine = MockEngine {
            respond(
                content = """
                    {
                      "data": { "shop": { "name": "1K Store" } },
                      "errors": [
                        {
                          "message": "Signature has expired",
                          "extensions": { "exception": { "code": "ExpiredSignatureError" } }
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
        ).use {
            it.execute(
                SaleorOperation(
                    operationName = "Catalog",
                    query = "query Catalog { shop { name } }",
                    partialDataPolicy = PartialDataPolicy.ALLOW_PARTIAL,
                    dataDeserializer = ShopResponseData.serializer()
                )
            )
        }

        assertEquals(SaleorResult.Failure(SaleorNetworkError.Unauthorized("ExpiredSignatureError")), result)
    }

    @Test
    fun `when auth mutation logs and fails then secrets never leak to logSink or network errors`() = runTest {
        val secrets = AuthSecretFixture()
        val capturedLogs = mutableListOf<String>()
        val engine = MockEngine {
            respond(
                content = secrets.mutationErrorResponseJson(),
                status = HttpStatusCode.OK,
                headers = jsonHeaders(HttpHeaders.SetCookie to secrets.cookie)
            )
        }

        val result = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL, enableLogging = true),
            engine = engine,
            tokenProvider = { secrets.authHeaderToken },
            logSink = { capturedLogs += it }
        ).use { it.execute(secrets.buildAuthOperation()) }

        val fullLogs = capturedLogs.joinToString(separator = "\n")
        assertTrue(fullLogs.isNotEmpty())

        val error = (result as SaleorResult.Failure).error as SaleorNetworkError.MutationErrors
        val renderedError = error.toString()

        secrets.allSecretValues().forEach { secret ->
            assertFalse("Secret leaked into logSink: $secret", fullLogs.contains(secret))
            assertFalse("Secret leaked into error: $secret", renderedError.contains(secret))
        }
        assertEquals("password", error.errors.single().field)
        assertEquals("INVALID_CREDENTIALS", error.errors.single().code)
    }

    @Test
    fun `when graphql top level error echoes secrets then safeMessage redacts them`() = runTest {
        val secrets = AuthSecretFixture()
        val engine = MockEngine {
            respond(
                content = """
                    {
                      "data": null,
                      "errors": [
                        {
                          "message": "Denied for ${secrets.email} password ${secrets.password} token ${secrets.token}",
                          "extensions": { "code": "AUTH_FAILURE" }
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
            engine = engine,
            tokenProvider = { secrets.authHeaderToken }
        ).use { it.execute(secrets.buildAuthOperation()) }

        val error = (result as SaleorResult.Failure).error as SaleorNetworkError.GraphQlErrors
        val renderedError = error.toString()
        listOf(secrets.email, secrets.password, secrets.token, secrets.authHeaderToken).forEach { secret ->
            assertFalse("Secret leaked into GraphQlErrors: $secret", renderedError.contains(secret))
        }
    }

    @Test
    fun `when logging is disabled then logSink receives nothing`() = runTest {
        val capturedLogs = mutableListOf<String>()
        val engine = MockEngine {
            respond(
                content = """{"data":{"shop":{"name":"Silent"}}}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders()
            )
        }

        val result = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL, enableLogging = false),
            engine = engine,
            logSink = { capturedLogs += it }
        ).use {
            it.execute(
                SaleorOperation(
                    operationName = "Shop",
                    query = "query Shop { shop { name } }",
                    dataDeserializer = ShopResponseData.serializer()
                )
            )
        }

        assertTrue(result is SaleorResult.Success)
        assertTrue(capturedLogs.isEmpty())
    }

    @Test
    fun `when request coroutine is cancelled then cancellation exception propagates and is not wrapped`() = runTest {
        val cause = CancellationException("screen left")
        val directEngine = MockEngine { throw cause }

        val directDeferred = async {
            createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                engine = directEngine
            ).use {
                it.execute(
                    SaleorOperation(
                        operationName = "Shop",
                        query = "query Shop { shop { name } }",
                        dataDeserializer = ShopResponseData.serializer()
                    )
                )
            }
        }
        var directCompletion: Throwable? = null
        directDeferred.invokeOnCompletion { directCompletion = it }
        directDeferred.join()
        assertTrue(directDeferred.isCancelled)
        assertTrue(directCompletion is CancellationException)
        assertEquals("screen left", directCompletion?.message)

        val gate = CompletableDeferred<Unit>()
        val hangingEngine = MockEngine {
            gate.await()
            respond(content = """{"data":{"shop":{"name":"Late"}}}""", status = HttpStatusCode.OK)
        }
        val inFlight = async(start = CoroutineStart.UNDISPATCHED) {
            createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                engine = hangingEngine
            ).use {
                it.execute(
                    SaleorOperation(
                        operationName = "Shop",
                        query = "query Shop { shop { name } }",
                        dataDeserializer = ShopResponseData.serializer()
                    )
                )
            }
        }
        inFlight.cancel(CancellationException("cancelled by caller"))
        inFlight.join()
        assertTrue(inFlight.isCancelled)
    }

    @Test
    fun `when mutation fails with 500 timeout or io exception then request is sent strictly once`() = runTest {
        val mutation = SaleorOperation(
            operationName = "CheckoutComplete",
            query = "mutation CheckoutComplete { checkoutComplete { order { id } } }",
            isMutation = true,
            requiresAuth = true,
            dataDeserializer = ShopResponseData.serializer()
        )

        val scenarios: List<Pair<SaleorNetworkError, () -> Pair<MockEngine, () -> Int>>> = listOf(
            SaleorNetworkError.ServerError(500) to {
                var attempts = 0
                val engine = MockEngine {
                    attempts++
                    respond(content = "Internal Error", status = HttpStatusCode.InternalServerError)
                }
                engine to { attempts }
            },
            SaleorNetworkError.Timeout to {
                var attempts = 0
                val engine = MockEngine {
                    attempts++
                    throw SocketTimeoutException("Read timed out")
                }
                engine to { attempts }
            },
            SaleorNetworkError.Timeout to {
                var attempts = 0
                val engine = MockEngine {
                    attempts++
                    throw HttpRequestTimeoutException(TEST_ENDPOINT_URL, 10_000L)
                }
                engine to { attempts }
            },
            SaleorNetworkError.NetworkUnavailable to {
                var attempts = 0
                val engine = MockEngine {
                    attempts++
                    throw IOException("Connection reset")
                }
                engine to { attempts }
            }
        )

        scenarios.forEach { (expectedError, engineFactory) ->
            val (engine, attempts) = engineFactory()
            val result = createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                engine = engine,
                tokenProvider = { "buyer-token" }
            ).use { it.execute(mutation) }

            assertEquals(1, attempts())
            assertEquals(SaleorResult.Failure(expectedError), result)
        }
    }
}
