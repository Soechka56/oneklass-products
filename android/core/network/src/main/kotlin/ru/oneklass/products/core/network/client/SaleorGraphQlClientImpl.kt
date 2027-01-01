package ru.oneklass.products.core.network.client

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.logging.SIMPLE
import io.ktor.client.request.accept
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.nio.channels.UnresolvedAddressException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult

@Serializable
internal data class GraphQlRequestBody(val operationName: String, val query: String, val variables: JsonObject)

internal class SaleorGraphQlClientImpl(
    private val config: SaleorNetworkConfig,
    private val httpClient: HttpClient,
    private val tokenProvider: SaleorTokenProvider?
) : SaleorGraphQlClient {

    override suspend fun <T> execute(operation: SaleorOperation<T>): SaleorResult<T> {
        currentCoroutineContext().ensureActive()

        val accessToken = if (operation.requiresAuth) {
            val resolved = resolveValidToken() ?: return SaleorResult.Failure(SaleorNetworkError.Unauthorized())
            resolved
        } else {
            null
        }

        val additionalSecrets = SaleorLogSanitizer.extractSensitiveValues(
            variables = operation.variables,
            accessToken = accessToken
        )

        return executeRequest(operation, accessToken, additionalSecrets)
    }

    override fun close() {
        httpClient.close()
    }

    private suspend fun resolveValidToken(): String? = tokenProvider?.accessToken()
        ?.trim()
        ?.takeIf { raw -> raw.isNotEmpty() && raw.none { it == '\r' || it == '\n' } }

    private suspend fun <T> executeRequest(
        operation: SaleorOperation<T>,
        accessToken: String?,
        additionalSecrets: Set<String>
    ): SaleorResult<T> = try {
        val response = httpClient.post(config.endpointUrl) {
            contentType(ContentType.Application.Json)
            accept(ContentType.Application.Json)
            if (accessToken != null) {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
            setBody(
                GraphQlRequestBody(
                    operationName = operation.operationName,
                    query = operation.query,
                    variables = operation.variables
                )
            )
        }
        mapHttpResponse(response, operation, additionalSecrets)
    } catch (_: HttpRequestTimeoutException) {
        currentCoroutineContext().ensureActive()
        SaleorResult.Failure(SaleorNetworkError.Timeout)
    } catch (e: CancellationException) {
        throw e
    } catch (_: SocketTimeoutException) {
        currentCoroutineContext().ensureActive()
        SaleorResult.Failure(SaleorNetworkError.Timeout)
    } catch (_: ConnectTimeoutException) {
        currentCoroutineContext().ensureActive()
        SaleorResult.Failure(SaleorNetworkError.Timeout)
    } catch (e: InterruptedIOException) {
        currentCoroutineContext().ensureActive()
        SaleorResult.Failure(classifyIoException(e))
    } catch (e: IOException) {
        currentCoroutineContext().ensureActive()
        SaleorResult.Failure(classifyIoException(e))
    } catch (_: UnresolvedAddressException) {
        currentCoroutineContext().ensureActive()
        SaleorResult.Failure(SaleorNetworkError.NetworkUnavailable)
    }

    private suspend fun <T> mapHttpResponse(
        response: HttpResponse,
        operation: SaleorOperation<T>,
        additionalSecrets: Set<String>
    ): SaleorResult<T> = when (val statusCode = response.status.value) {
        in HTTP_OK_MIN..HTTP_OK_MAX -> {
            SaleorResponseParser.parseSuccessResponse(
                bodyText = response.bodyAsText(),
                operation = operation,
                additionalSecrets = additionalSecrets
            )
        }
        HTTP_UNAUTHORIZED -> {
            val code = SaleorResponseParser.extractErrorCodeOrNull(response.bodyAsText())
            SaleorResult.Failure(SaleorNetworkError.Unauthorized(code = code))
        }
        HTTP_FORBIDDEN -> {
            val code = SaleorResponseParser.extractErrorCodeOrNull(response.bodyAsText())
            SaleorResult.Failure(SaleorNetworkError.Forbidden(code = code))
        }
        HTTP_TOO_MANY_REQUESTS -> {
            val retryAfter = SaleorResponseParser.parseRetryAfterSeconds(
                headerValue = response.headers[HttpHeaders.RetryAfter]
            )
            SaleorResult.Failure(SaleorNetworkError.RateLimited(retryAfterSeconds = retryAfter))
        }
        in HTTP_SERVER_ERROR_MIN..HTTP_SERVER_ERROR_MAX -> {
            SaleorResult.Failure(SaleorNetworkError.ServerError(statusCode = statusCode))
        }
        else -> {
            // Запрещённые редиректы 3xx и прочие статусы 4xx не повторяются и не следуют по Location.
            SaleorResult.Failure(SaleorNetworkError.HttpClientError(statusCode = statusCode))
        }
    }

    private fun classifyIoException(error: IOException): SaleorNetworkError = if (error.hasTimeoutCause()) {
        SaleorNetworkError.Timeout
    } else {
        SaleorNetworkError.NetworkUnavailable
    }

    private fun Throwable.hasTimeoutCause(): Boolean {
        var current: Throwable? = this
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            val isTimeout = current is SocketTimeoutException ||
                current is HttpRequestTimeoutException ||
                current is ConnectTimeoutException ||
                (current is InterruptedIOException && current.message?.contains("timeout", ignoreCase = true) == true)
            if (isTimeout) return true
            current = current.cause
            depth++
        }
        return false
    }

    companion object {
        private const val HTTP_OK_MIN: Int = 200
        private const val HTTP_OK_MAX: Int = 299
        private const val HTTP_UNAUTHORIZED: Int = 401
        private const val HTTP_FORBIDDEN: Int = 403
        private const val HTTP_TOO_MANY_REQUESTS: Int = 429
        private const val HTTP_SERVER_ERROR_MIN: Int = 500
        private const val HTTP_SERVER_ERROR_MAX: Int = 599
        private const val MAX_CAUSE_DEPTH: Int = 8
    }
}

internal fun createOkHttpSaleorClient(config: SaleorNetworkConfig, logSink: ((String) -> Unit)?): HttpClient =
    HttpClient(OkHttp) {
        engine {
            config {
                // Отключаем редиректы и автоповторы на уровне OkHttp, чтобы токен не утёк и мутация не ушла дважды.
                followRedirects(false)
                followSslRedirects(false)
                retryOnConnectionFailure(false)
                connectTimeout(config.connectTimeoutMs, TimeUnit.MILLISECONDS)
                readTimeout(config.socketTimeoutMs, TimeUnit.MILLISECONDS)
                writeTimeout(config.socketTimeoutMs, TimeUnit.MILLISECONDS)
                callTimeout(config.requestTimeoutMs, TimeUnit.MILLISECONDS)
            }
        }
        configureSaleorKtorClient(config, logSink)
    }

internal fun createEngineSaleorClient(
    config: SaleorNetworkConfig,
    engine: HttpClientEngine,
    logSink: ((String) -> Unit)?
): HttpClient = HttpClient(engine) {
    configureSaleorKtorClient(config, logSink)
}

private fun HttpClientConfig<*>.configureSaleorKtorClient(config: SaleorNetworkConfig, logSink: ((String) -> Unit)?) {
    followRedirects = false
    expectSuccess = false

    install(ContentNegotiation) {
        json(saleorJson)
    }

    install(HttpTimeout) {
        connectTimeoutMillis = config.connectTimeoutMs
        requestTimeoutMillis = config.requestTimeoutMs
        socketTimeoutMillis = config.socketTimeoutMs
    }

    if (config.enableLogging) {
        val targetSink: (String) -> Unit = logSink ?: { message -> Logger.SIMPLE.log(message) }
        install(Logging) {
            level = LogLevel.ALL
            logger = object : Logger {
                override fun log(message: String) {
                    targetSink(SaleorLogSanitizer.sanitize(message))
                }
            }
            sanitizeHeader(placeholder = SaleorLogSanitizer.REDACTED) { headerName ->
                SaleorLogSanitizer.isSensitiveHeader(headerName)
            }
        }
    }
}
