package ru.oneklass.products.core.network.client

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/** Настройки сетевого клиента Saleor GraphQL без секретов и привязки к HTTP-движку. */
data class SaleorNetworkConfig(
    val endpointUrl: String,
    val connectTimeoutMs: Long = DEFAULT_CONNECT_TIMEOUT_MS,
    val requestTimeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS,
    val socketTimeoutMs: Long = DEFAULT_SOCKET_TIMEOUT_MS,
    val enableLogging: Boolean = false
) {
    init {
        validateEndpointUrl(endpointUrl)
        require(connectTimeoutMs > 0L) { "connectTimeoutMs must be positive." }
        require(requestTimeoutMs > 0L) { "requestTimeoutMs must be positive." }
        require(socketTimeoutMs > 0L) { "socketTimeoutMs must be positive." }
    }

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS: Long = 10_000L
        const val DEFAULT_REQUEST_TIMEOUT_MS: Long = 30_000L
        const val DEFAULT_SOCKET_TIMEOUT_MS: Long = 30_000L

        private val ALLOWED_SCHEMES = setOf("https", "http")

        private fun validateEndpointUrl(rawUrl: String) {
            require(rawUrl.isNotBlank() && rawUrl == rawUrl.trim()) {
                "endpointUrl must be non-blank and have no surrounding whitespace."
            }
            val uri = try {
                URI(rawUrl)
            } catch (e: URISyntaxException) {
                throw IllegalArgumentException("endpointUrl must be a valid URI.", e)
            }
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            require(scheme in ALLOWED_SCHEMES) {
                "endpointUrl scheme must be http or https."
            }
            require(!uri.host.isNullOrBlank()) {
                "endpointUrl must contain a non-blank host."
            }
            require(
                uri.rawUserInfo == null &&
                    uri.userInfo == null &&
                    uri.rawAuthority?.contains('@') != true
            ) {
                "endpointUrl must not contain embedded credentials."
            }
        }
    }
}

/** Источник актуального токена доступа для приватных операций Saleor. */
fun interface SaleorTokenProvider {
    suspend fun accessToken(): String?
}

/** Политика обработки ответа HTTP 200, содержащего одновременно data и errors. */
enum class PartialDataPolicy {
    /** Отклонять ответ как ошибку GraphQL. */
    REJECT,

    /** Возвращать данные вместе со списком частичных ошибок (допустимо только для чтения). */
    ALLOW_PARTIAL
}
