package ru.oneklass.products.core.network.exception

/** Бизнес-ошибка мутации Saleor с безопасным для логов и UI сообщением. */
data class SaleorMutationError(val field: String?, val code: String?, val safeMessage: String)

/** Ошибка верхнего уровня GraphQL-ответа Saleor. */
data class SaleorGraphQlError(val code: String?, val path: List<String>, val safeMessage: String)

/** Классифицированная ошибка выполнения GraphQL-операции Saleor. */
sealed interface SaleorNetworkError {
    /** Превышен таймаут подключения, чтения или всего запроса. */
    data object Timeout : SaleorNetworkError

    /** Сеть недоступна или соединение разорвано на транспортном уровне. */
    data object NetworkUnavailable : SaleorNetworkError

    /** Отсутствует, недействителен или истёк токен доступа (HTTP 401 или ошибка JWT в GraphQL). */
    data class Unauthorized(val code: String? = null) : SaleorNetworkError

    /** Недостаточно прав для выполнения операции (HTTP 403 или PermissionDenied). */
    data class Forbidden(val code: String? = null) : SaleorNetworkError

    /** Превышен лимит запросов (HTTP 429). */
    data class RateLimited(val retryAfterSeconds: Long? = null) : SaleorNetworkError

    /** Ошибка на стороне сервера (HTTP 5xx). */
    data class ServerError(val statusCode: Int) : SaleorNetworkError

    /** Клиентская ошибка HTTP 4xx (кроме 401/403/429) или отклонённый редирект 3xx. */
    data class HttpClientError(val statusCode: Int) : SaleorNetworkError

    /** Ответ не является корректным JSON-конвертом GraphQL или не соответствует схеме данных. */
    data object InvalidJson : SaleorNetworkError

    /** Ошибки верхнего уровня GraphQL без допустимых частичных данных. */
    data class GraphQlErrors(val errors: List<SaleorGraphQlError>) : SaleorNetworkError

    /** Ответ HTTP 200 содержит пустое поле data без ошибок GraphQL. */
    data object EmptyData : SaleorNetworkError

    /** Бизнес-ошибки, возвращённые внутри полезной нагрузки мутации Saleor. */
    data class MutationErrors(val errors: List<SaleorMutationError>) : SaleorNetworkError
}

/** Результат выполнения GraphQL-операции Saleor без выброса транспортных исключений. */
sealed interface SaleorResult<out T> {
    /** Успешный ответ с десериализованными данными и возможными частичными ошибками чтения. */
    data class Success<out T>(val data: T, val partialErrors: List<SaleorGraphQlError> = emptyList()) : SaleorResult<T>

    /** Классифицированная ошибка запроса. */
    data class Failure(val error: SaleorNetworkError) : SaleorResult<Nothing>
}
