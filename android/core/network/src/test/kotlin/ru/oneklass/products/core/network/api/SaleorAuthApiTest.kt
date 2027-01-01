package ru.oneklass.products.core.network.api

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.client.SaleorLogSanitizer
import ru.oneklass.products.core.network.client.SaleorNetworkConfig
import ru.oneklass.products.core.network.client.TEST_ENDPOINT_URL
import ru.oneklass.products.core.network.client.createSaleorGraphQlClient
import ru.oneklass.products.core.network.client.jsonHeaders
import ru.oneklass.products.core.network.client.readJsonBody
import ru.oneklass.products.core.network.exception.SaleorMutationError
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.core.network.model.SaleorVerifyResult

class SaleorAuthApiTest {

    @Test
    fun `when login receives blank email or password then local mutation errors fail without network call`() = runTest {
        var requests = 0
        val engine = MockEngine {
            requests++
            respond(content = """{"data":{}}""", status = HttpStatusCode.OK, headers = jsonHeaders())
        }

        createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine
        ).use { client ->
            val api = createSaleorAuthApi(client)

            val blankBoth = api.login("   ", "  ")
            val blankEmail = api.login("", "ValidPassword!1")
            val blankPassword = api.login("buyer@example.test", "   ")

            val bothErrors = ((blankBoth as SaleorResult.Failure).error as SaleorNetworkError.MutationErrors).errors
            assertEquals(listOf("email", "password"), bothErrors.map { it.field })
            assertEquals(listOf("REQUIRED", "REQUIRED"), bothErrors.map { it.code })

            val emailErrors = ((blankEmail as SaleorResult.Failure).error as SaleorNetworkError.MutationErrors).errors
            assertEquals(listOf("email"), emailErrors.map { it.field })

            val passErrors = ((blankPassword as SaleorResult.Failure).error as SaleorNetworkError.MutationErrors).errors
            assertEquals(listOf("password"), passErrors.map { it.field })
        }

        assertEquals(0, requests)
    }

    @Test
    fun `when verify or refresh receives blank token then unauthorized fails without network call`() = runTest {
        var requests = 0
        val engine = MockEngine {
            requests++
            respond(content = """{"data":{}}""", status = HttpStatusCode.OK, headers = jsonHeaders())
        }

        createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine
        ).use { client ->
            val api = createSaleorAuthApi(client)
            assertEquals(
                SaleorResult.Failure(SaleorNetworkError.Unauthorized("JWT_MISSING_TOKEN")),
                api.verifyToken("   ")
            )
            assertEquals(
                SaleorResult.Failure(SaleorNetworkError.Unauthorized("JWT_MISSING_TOKEN")),
                api.refreshToken("")
            )
        }

        assertEquals(0, requests)
    }

    @Test
    fun `when login fails with wrong password then mutation errors return without leaking credentials`() = runTest {
        val secretEmail = "buyer.canary@example.test"
        val secretPassword = "WrongCanaryPassword!2027"
        val capturedLogs = mutableListOf<String>()
        var capturedAuthHeader: String? = "unexpected"

        val engine = MockEngine { request ->
            capturedAuthHeader = request.headers[HttpHeaders.Authorization]
            respond(
                content = """
                    {
                      "data": {
                        "tokenCreate": {
                          "token": null,
                          "refreshToken": null,
                          "csrfToken": null,
                          "user": null,
                          "errors": [
                            {
                              "field": "email",
                              "code": "INVALID_CREDENTIALS",
                              "message": "Invalid credentials for $secretEmail with password $secretPassword"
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
            tokenProvider = { "unused-stale-token" },
            logSink = { capturedLogs += it }
        ).use { client ->
            createSaleorAuthApi(client).login(secretEmail, secretPassword)
        }

        assertNull(capturedAuthHeader)
        val error = (result as SaleorResult.Failure).error as SaleorNetworkError.MutationErrors
        assertEquals(1, error.errors.size)
        assertEquals("email", error.errors.single().field)
        assertEquals("INVALID_CREDENTIALS", error.errors.single().code)

        val combinedLogs = capturedLogs.joinToString("\n")
        val renderedError = error.toString()
        assertFalse("Email leaked into error: $renderedError", renderedError.contains(secretEmail))
        assertFalse("Password leaked into error: $renderedError", renderedError.contains(secretPassword))
        assertFalse("Email leaked into logs: $combinedLogs", combinedLogs.contains(secretEmail))
        assertFalse("Password leaked into logs: $combinedLogs", combinedLogs.contains(secretPassword))
        assertTrue(
            "Expected auth body redaction in logs, got:\n$combinedLogs",
            combinedLogs.contains(SaleorLogSanitizer.REDACTED_AUTH_BODY)
        )
    }

    @Test
    fun `when buyer completes login verify refresh logout revoke and relogin lifecycle then all transitions match`() =
        runTest {
            val state = BuyerLifecycleStubState()
            var activeBearerToken: String? = null
            val capturedLogs = mutableListOf<String>()

            val engine = MockEngine { request ->
                val body = request.readJsonBody()
                state.handle(
                    scope = this,
                    operationName = body["operationName"]?.jsonPrimitive?.content.orEmpty(),
                    variables = body["variables"]?.jsonObject,
                    authHeader = request.headers[HttpHeaders.Authorization]
                )
            }

            createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL, enableLogging = true),
                engine = engine,
                tokenProvider = { activeBearerToken },
                logSink = { capturedLogs += it }
            ).use { client ->
                val api = createSaleorAuthApi(client)

                val firstLogin = (api.login(state.email, state.password) as SaleorResult.Success).data
                assertEquals(UserId(state.userId), firstLogin.user.userId)
                assertEquals(UserRole.CUSTOMER, firstLogin.user.resolvedRole())
                assertFalse(firstLogin.user.isStaff)
                assertTrue(firstLogin.user.isActive)
                assertTrue(firstLogin.user.permissions.isEmpty())
                assertEquals(state.token1, firstLogin.tokens.accessToken)
                assertEquals(state.refreshToken1, firstLogin.tokens.refreshToken)

                activeBearerToken = firstLogin.tokens.accessToken
                val meResult = (api.currentUser() as SaleorResult.Success).data
                assertEquals(firstLogin.user, meResult)

                val verified = (api.verifyToken(state.token1) as SaleorResult.Success).data
                assertTrue(verified.isValid)
                assertEquals(firstLogin.user, verified.user)

                val refreshed = (api.refreshToken(state.refreshToken1) as SaleorResult.Success).data
                assertEquals(state.token2, refreshed.accessToken)
                assertEquals(firstLogin.user, refreshed.user)

                activeBearerToken = refreshed.accessToken
                assertEquals(SaleorResult.Success(Unit), api.logoutAllSessions())

                val revokedMe = api.currentUser()
                assertEquals(SaleorResult.Failure(SaleorNetworkError.Unauthorized("InvalidTokenError")), revokedMe)

                val revokedRefresh = api.refreshToken(state.refreshToken1)
                assertEquals(SaleorResult.Failure(SaleorNetworkError.Unauthorized("JWT_INVALID_TOKEN")), revokedRefresh)

                val secondLogin = (api.login(state.email, state.password) as SaleorResult.Success).data
                assertEquals(firstLogin.user.userId, secondLogin.user.userId)
                assertEquals(state.token3, secondLogin.tokens.accessToken)
            }

            val fullLogs = capturedLogs.joinToString("\n")
            assertTrue(fullLogs.isNotEmpty())
            state.allSecrets().forEach { secret ->
                assertFalse("Secret leaked into logSink: $secret", fullLogs.contains(secret))
            }
        }

    @Test
    fun `when tokenVerify returns isValid false without errors then success reflects invalid token`() = runTest {
        val engine = MockEngine {
            respond(
                content = """
                    {
                      "data": {
                        "tokenVerify": {
                          "isValid": false,
                          "user": null,
                          "errors": []
                        }
                      }
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = jsonHeaders()
            )
        }

        val result = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine
        ).use { client ->
            createSaleorAuthApi(client).verifyToken("eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ4In0.invalidSig")
        }

        assertEquals(SaleorResult.Success(SaleorVerifyResult(isValid = false, user = null)), result)
    }

    @Test
    fun `when tokenVerify or tokenRefresh returns jwt or non jwt mutation errors then error mapping is explicit`() =
        runTest {
            val responses = ArrayDeque(
                listOf(
                    """{"data":{"tokenVerify":{"isValid":false,"user":null,"errors":""" +
                        """[{"field":"token","code":"JWT_SIGNATURE_EXPIRED","message":"Signature has expired"}]}}}""",
                    """{"data":{"tokenRefresh":{"token":null,"user":null,"errors":""" +
                        """[{"field":"refreshToken","code":"JWT_INVALID_TOKEN","message":"Invalid token"}]}}}""",
                    """{"data":{"tokenRefresh":{"token":null,"user":null,"errors":""" +
                        """[{"field":"refreshToken","code":"INACTIVE","message":"User account is inactive"}]}}}"""
                )
            )
            val engine = MockEngine {
                respond(content = responses.removeFirst(), status = HttpStatusCode.OK, headers = jsonHeaders())
            }

            createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                engine = engine
            ).use { client ->
                val api = createSaleorAuthApi(client)

                assertEquals(
                    SaleorResult.Failure(SaleorNetworkError.Unauthorized("JWT_SIGNATURE_EXPIRED")),
                    api.verifyToken("expired-jwt-token")
                )
                assertEquals(
                    SaleorResult.Failure(SaleorNetworkError.Unauthorized("JWT_INVALID_TOKEN")),
                    api.refreshToken("revoked-refresh-token")
                )
                assertEquals(
                    SaleorResult.Failure(
                        SaleorNetworkError.MutationErrors(
                            listOf(
                                SaleorMutationError(
                                    field = "refreshToken",
                                    code = "INACTIVE",
                                    safeMessage = "User account is inactive"
                                )
                            )
                        )
                    ),
                    api.refreshToken("inactive-user-refresh-token")
                )
            }
        }

    @Test
    fun `when currentUser returns null me without graphql errors then unauthorized is returned`() = runTest {
        val engine = MockEngine {
            respond(
                content = """{"data":{"me":null}}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders()
            )
        }

        val result = createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine,
            tokenProvider = { "buyer-token" }
        ).use { client ->
            createSaleorAuthApi(client).currentUser()
        }

        assertEquals(SaleorResult.Failure(SaleorNetworkError.Unauthorized()), result)
    }

    @Test
    fun `when auth mutation returns null payload or blank required fields then invalid json is returned`() = runTest {
        val brokenResponses = ArrayDeque(
            listOf(
                """{"data":{"tokenCreate":null}}""",
                """{"data":{"tokenCreate":{"token":null,""" +
                    """"user":{"id":"VXNlcjox","isStaff":false,"isActive":true},"errors":[]}}}""",
                """{"data":{"tokenCreate":{"token":"tok",""" +
                    """"user":{"id":"   ","isStaff":false,"isActive":true},"errors":[]}}}""",
                """{"data":{"tokenRefresh":{"token":null,"user":null,"errors":[]}}}""",
                """{"data":{"tokensDeactivateAll":null}}"""
            )
        )
        val engine = MockEngine {
            respond(content = brokenResponses.removeFirst(), status = HttpStatusCode.OK, headers = jsonHeaders())
        }

        createSaleorGraphQlClient(
            config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
            engine = engine,
            tokenProvider = { "valid-token" }
        ).use { client ->
            val api = createSaleorAuthApi(client)

            assertEquals(SaleorResult.Failure(SaleorNetworkError.InvalidJson), api.login("u@e.test", "Pass123!"))
            assertEquals(SaleorResult.Failure(SaleorNetworkError.InvalidJson), api.login("u@e.test", "Pass123!"))
            assertEquals(SaleorResult.Failure(SaleorNetworkError.InvalidJson), api.login("u@e.test", "Pass123!"))
            assertEquals(SaleorResult.Failure(SaleorNetworkError.InvalidJson), api.refreshToken("ref-tok"))
            assertEquals(SaleorResult.Failure(SaleorNetworkError.InvalidJson), api.logoutAllSessions())
        }
    }

    @Test
    fun `when auth operation coroutine is cancelled then cancellation exception propagates`() = runTest {
        val cause = CancellationException("auth screen closed")
        val engine = MockEngine { throw cause }

        val deferred = async {
            createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                engine = engine,
                tokenProvider = { "active-token" }
            ).use { client ->
                createSaleorAuthApi(client).login("buyer@example.test", "SecretPass!1")
            }
        }

        var completionCause: Throwable? = null
        deferred.invokeOnCompletion { completionCause = it }
        deferred.join()

        assertTrue(deferred.isCancelled)
        assertTrue(completionCause is CancellationException)
        assertEquals("auth screen closed", completionCause?.message)

        val cancelledJob = Job().apply { cancel(CancellationException("pre-cancelled")) }
        val preCancelledThrown = try {
            withContext(cancelledJob) {
                createSaleorGraphQlClient(
                    config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                    engine = MockEngine { respond(content = """{"data":{}}""", status = HttpStatusCode.OK) }
                ).use { client ->
                    createSaleorAuthApi(client).login("", "")
                }
            }
            false
        } catch (_: CancellationException) {
            true
        }
        assertTrue(preCancelledThrown)
    }

    private class BuyerLifecycleStubState {
        val email: String = "buyer.lifecycle@example.test"
        val password: String = "BuyerLifecycleSecret!2027"
        val userId: String = "VXNlcjoxMDA="
        val token1: String = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ0MSJ9.sigAccessOne111"
        val refreshToken1: String = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJyMSJ9.sigRefreshOne222"
        val csrfToken1: String = "csrf-lifecycle-secret-333"
        val token2: String = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ0MiJ9.sigAccessTwo444"
        val token3: String = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ0MyJ9.sigAccessThree555"
        val refreshToken2: String = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJyMiJ9.sigRefreshTwo666"
        val cookie: String = "refreshToken=cookie-secret-777"

        private var loginAttempts: Int = 0
        private var revoked: Boolean = false

        fun allSecrets(): List<String> = listOf(
            email,
            password,
            token1,
            refreshToken1,
            csrfToken1,
            token2,
            token3,
            refreshToken2,
            cookie
        )

        fun handle(
            scope: MockRequestHandleScope,
            operationName: String,
            variables: JsonObject?,
            authHeader: String?
        ): HttpResponseData {
            val userJson = """
                {
                  "id": "$userId",
                  "isStaff": false,
                  "isActive": true,
                  "userPermissions": [],
                  "accessibleChannels": [],
                  "permissionGroups": []
                }
            """.trimIndent()

            return when (operationName) {
                "SaleorTokenCreate" -> handleTokenCreate(scope, authHeader, userJson)
                "SaleorCurrentUser" -> handleCurrentUser(scope, authHeader, userJson)
                "SaleorTokenVerify" -> handleTokenVerify(scope, authHeader, variables, userJson)
                "SaleorTokenRefresh" -> handleTokenRefresh(scope, authHeader, variables, userJson)
                "SaleorTokensDeactivateAll" -> handleDeactivateAll(scope, authHeader)
                else -> error("Unexpected operation: $operationName")
            }
        }

        private fun handleTokenCreate(
            scope: MockRequestHandleScope,
            authHeader: String?,
            userJson: String
        ): HttpResponseData {
            assertNull("tokenCreate must not send Authorization header", authHeader)
            loginAttempts++
            val issuedToken = if (loginAttempts == 1) token1 else token3
            val issuedRefresh = if (loginAttempts == 1) refreshToken1 else refreshToken2
            if (loginAttempts > 1) {
                revoked = false
            }
            return scope.respond(
                content = """{"data":{"tokenCreate":{"token":"$issuedToken","refreshToken":"$issuedRefresh",""" +
                    """"csrfToken":"$csrfToken1","errors":[],"user":$userJson}}}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders(HttpHeaders.SetCookie to cookie)
            )
        }

        private fun handleCurrentUser(
            scope: MockRequestHandleScope,
            authHeader: String?,
            userJson: String
        ): HttpResponseData {
            val expectedValid = !revoked && (authHeader == "Bearer $token1" || authHeader == "Bearer $token2")
            val body = if (expectedValid) {
                """{"data":{"me":$userJson}}"""
            } else {
                """{"data":{"me":null},"errors":[{"message":"Invalid token",""" +
                    """"extensions":{"exception":{"code":"InvalidTokenError"}}}]}"""
            }
            return scope.respond(content = body, status = HttpStatusCode.OK, headers = jsonHeaders())
        }

        private fun handleTokenVerify(
            scope: MockRequestHandleScope,
            authHeader: String?,
            variables: JsonObject?,
            userJson: String
        ): HttpResponseData {
            assertNull("tokenVerify must not send Authorization header", authHeader)
            val sentToken = variables?.get("token")?.jsonPrimitive?.content
            val body = if (!revoked && sentToken == token1) {
                """{"data":{"tokenVerify":{"isValid":true,"user":$userJson,"errors":[]}}}"""
            } else {
                """{"data":{"tokenVerify":{"isValid":false,"user":null,"errors":""" +
                    """[{"field":"token","code":"JWT_INVALID_TOKEN","message":"Invalid token"}]}}}"""
            }
            return scope.respond(content = body, status = HttpStatusCode.OK, headers = jsonHeaders())
        }

        private fun handleTokenRefresh(
            scope: MockRequestHandleScope,
            authHeader: String?,
            variables: JsonObject?,
            userJson: String
        ): HttpResponseData {
            assertNull("tokenRefresh must not send Authorization header", authHeader)
            val sentRefresh = variables?.get("refreshToken")?.jsonPrimitive?.content
            val body = if (!revoked && sentRefresh == refreshToken1) {
                """{"data":{"tokenRefresh":{"token":"$token2","user":$userJson,"errors":[]}}}"""
            } else {
                """{"data":{"tokenRefresh":{"token":null,"user":null,"errors":""" +
                    """[{"field":"refreshToken","code":"JWT_INVALID_TOKEN","message":"Invalid refresh token"}]}}}"""
            }
            return scope.respond(content = body, status = HttpStatusCode.OK, headers = jsonHeaders())
        }

        private fun handleDeactivateAll(scope: MockRequestHandleScope, authHeader: String?): HttpResponseData {
            assertEquals("Bearer $token2", authHeader)
            revoked = true
            return scope.respond(
                content = """{"data":{"tokensDeactivateAll":{"errors":[]}}}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders()
            )
        }
    }
}
