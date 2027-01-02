package ru.oneklass.products.core.network.client

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.network.exception.SaleorMutationError
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult

class SaleorLogSanitizerTest {
    private val relayCheckoutId = "Q2hlY2tvdXQ6NTUwZTg0MDAtZTI5Yi00MWQ0LWE3MTYtNDQ2NjU1NDQwMDAw"
    private val urlSafeRelayCheckoutId = "Q2hlY2tvdXQ6YWJjLV8xMjM="

    @Test
    fun `when sanitizing json and plain text then checkoutId checkout_id and Relay IDs are redacted`() {
        val jsonPayload = """
            {"checkoutId":"chk-plain-1","checkout_id":"chk_snake_2","checkout":{"id":"$relayCheckoutId"}}
        """.trimIndent()
        val plainPayload = "checkoutId=chk-plain-3 checkout_id: chk_snake_4 id=$urlSafeRelayCheckoutId"

        val sanitizedJson = SaleorLogSanitizer.sanitize(jsonPayload)
        val sanitizedPlain = SaleorLogSanitizer.sanitize(plainPayload)

        listOf("chk-plain-1", "chk_snake_2", relayCheckoutId).forEach { secret ->
            assertFalse("JSON log leaked $secret: $sanitizedJson", sanitizedJson.contains(secret))
        }
        listOf("chk-plain-3", "chk_snake_4", urlSafeRelayCheckoutId).forEach { secret ->
            assertFalse("Plain log leaked $secret: $sanitizedPlain", sanitizedPlain.contains(secret))
        }
        assertTrue(sanitizedJson.contains(SaleorLogSanitizer.REDACTED))
        assertTrue(sanitizedPlain.contains(SaleorLogSanitizer.REDACTED))
    }

    @Test
    fun `when sanitizing error messages and variables then checkoutId never leaks`() {
        val variables = buildJsonObject {
            put("id", relayCheckoutId)
            put("checkoutId", "chk-var-1")
            put("checkout_id", "chk-var-2")
        }

        val extracted = SaleorLogSanitizer.extractSensitiveValues(variables = variables, accessToken = null)
        assertTrue(relayCheckoutId in extracted)
        assertTrue("chk-var-1" in extracted)
        assertTrue("chk-var-2" in extracted)

        val safeMsg = SaleorLogSanitizer.sanitizeErrorMessage(
            raw = "Checkout $relayCheckoutId not found for checkoutId=chk-var-1",
            additionalSecrets = extracted
        )
        assertFalse(safeMsg.contains(relayCheckoutId))
        assertFalse(safeMsg.contains("chk-var-1"))
        assertEquals("Checkout [REDACTED] not found for checkoutId=[REDACTED]", safeMsg)
    }

    @Test
    fun `when checkout graphql operation logs and fails then checkoutId is absent from logSink and safeMessage`() =
        runTest {
            val capturedLogs = mutableListOf<String>()
            val engine = MockEngine {
                respond(
                    content = """
                        {
                          "data": {
                            "checkoutLinesUpdate": {
                              "checkout": { "id": "$relayCheckoutId" },
                              "errors": [
                                {
                                  "field": "id",
                                  "code": "NOT_FOUND",
                                  "message": "Checkout $relayCheckoutId (checkout_id=chk-raw-7) not found"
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

            val result = createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL, enableLogging = true),
                engine = engine,
                tokenProvider = { "buyer-token-secret" },
                logSink = { capturedLogs += it }
            ).use { client ->
                client.execute(
                    SaleorOperation(
                        operationName = "UpdateCheckoutLines",
                        query = "mutation UpdateCheckoutLines(${'$'}id: ID!) { " +
                            "checkoutLinesUpdate(id: ${'$'}id) { checkout { id } } }",
                        variables = buildJsonObject {
                            put("id", relayCheckoutId)
                            put("checkoutId", "chk-raw-7")
                        },
                        isMutation = true,
                        requiresAuth = true,
                        dataDeserializer = TestCheckoutUpdateData.serializer(),
                        extractMutationErrors = { data ->
                            data.checkoutLinesUpdate?.errors.orEmpty().map {
                                SaleorMutationError(field = it.field, code = it.code, safeMessage = it.message)
                            }
                        }
                    )
                )
            }

            val allLogs = capturedLogs.joinToString("\n")
            assertTrue(allLogs.isNotEmpty())
            assertFalse("Relay checkoutId leaked to logs", allLogs.contains(relayCheckoutId))
            assertFalse("checkoutId value leaked to logs", allLogs.contains("chk-raw-7"))

            val mutationErrors = (result as SaleorResult.Failure).error as SaleorNetworkError.MutationErrors
            val safeMessage = mutationErrors.errors.single().safeMessage
            assertFalse("Relay checkoutId leaked to safeMessage", safeMessage.contains(relayCheckoutId))
            assertFalse("checkout_id leaked to safeMessage", safeMessage.contains("chk-raw-7"))
        }
}

@Serializable
private data class TestCheckoutUpdateData(val checkoutLinesUpdate: TestCheckoutUpdatePayload? = null)

@Serializable
private data class TestCheckoutUpdatePayload(val errors: List<TestCheckoutUpdateError> = emptyList())

@Serializable
private data class TestCheckoutUpdateError(
    val field: String? = null,
    val code: String? = null,
    val message: String = ""
)
