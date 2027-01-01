package ru.oneklass.products.core.network.client

import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import ru.oneklass.products.core.network.exception.SaleorGraphQlError
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult

internal val saleorJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = false
    explicitNulls = false
    encodeDefaults = true
}

internal object SaleorResponseParser {
    private val UNAUTHORIZED_ERROR_CODES = setOf(
        "INVALIDTOKENERROR",
        "EXPIREDSIGNATUREERROR",
        "JSONWEBTOKENEXPIRED",
        "JSONWEBTOKENERROR",
        "INVALIDSIGNATUREERROR",
        "DECODEERROR",
        "UNAUTHENTICATED"
    )

    private val FORBIDDEN_ERROR_CODES = setOf(
        "PERMISSIONDENIED",
        "FORBIDDEN"
    )

    fun <T> parseSuccessResponse(
        bodyText: String,
        operation: SaleorOperation<T>,
        additionalSecrets: Set<String>
    ): SaleorResult<T> {
        val root = parseEnvelopeObject(bodyText)
        val graphQlErrors = root?.let { parseGraphQlErrors(it, additionalSecrets) }
        return if (root == null || graphQlErrors == null) {
            SaleorResult.Failure(SaleorNetworkError.InvalidJson)
        } else {
            resolveEnvelopeData(
                dataElement = root["data"],
                graphQlErrors = graphQlErrors,
                operation = operation,
                additionalSecrets = additionalSecrets
            )
        }
    }

    fun extractErrorCodeOrNull(bodyText: String): String? = parseEnvelopeObject(bodyText)
        ?.let { parseGraphQlErrors(it, emptySet()) }
        ?.firstNotNullOfOrNull { it.code }

    fun parseRetryAfterSeconds(headerValue: String?, now: Instant = Instant.now()): Long? {
        val trimmed = headerValue?.trim().orEmpty()
        val numericSeconds = trimmed.toLongOrNull()
        return when {
            trimmed.isEmpty() -> null
            numericSeconds != null -> numericSeconds.takeIf { it >= 0L }
            else -> parseHttpDateRetryAfter(trimmed, now)
        }
    }

    fun classifyGraphQlErrors(errors: List<SaleorGraphQlError>): SaleorNetworkError {
        val unauthorizedError = errors.firstOrNull { it.code?.uppercase(Locale.ROOT) in UNAUTHORIZED_ERROR_CODES }
        val forbiddenError = errors.firstOrNull { it.code?.uppercase(Locale.ROOT) in FORBIDDEN_ERROR_CODES }
        return when {
            unauthorizedError != null -> SaleorNetworkError.Unauthorized(code = unauthorizedError.code)
            forbiddenError != null -> SaleorNetworkError.Forbidden(code = forbiddenError.code)
            else -> SaleorNetworkError.GraphQlErrors(errors)
        }
    }

    private fun <T> resolveEnvelopeData(
        dataElement: JsonElement?,
        graphQlErrors: List<SaleorGraphQlError>,
        operation: SaleorOperation<T>,
        additionalSecrets: Set<String>
    ): SaleorResult<T> {
        val partialFailure = if (graphQlErrors.isNotEmpty()) {
            evaluatePartialDataErrors(operation, graphQlErrors)
        } else {
            null
        }
        return when {
            dataElement == null || dataElement is JsonNull -> {
                if (graphQlErrors.isNotEmpty()) {
                    SaleorResult.Failure(classifyGraphQlErrors(graphQlErrors))
                } else {
                    SaleorResult.Failure(SaleorNetworkError.EmptyData)
                }
            }
            partialFailure != null -> SaleorResult.Failure(partialFailure)
            else -> decodeAndValidateMutationErrors(dataElement, graphQlErrors, operation, additionalSecrets)
        }
    }

    private fun <T> decodeAndValidateMutationErrors(
        dataElement: JsonElement,
        graphQlErrors: List<SaleorGraphQlError>,
        operation: SaleorOperation<T>,
        additionalSecrets: Set<String>
    ): SaleorResult<T> {
        val decoded = decodeData(dataElement, operation)
        return if (decoded == null) {
            val error = if (graphQlErrors.isNotEmpty()) {
                classifyGraphQlErrors(graphQlErrors)
            } else {
                SaleorNetworkError.InvalidJson
            }
            SaleorResult.Failure(error)
        } else {
            val mutationErrors = operation.extractMutationErrors(decoded).map { error ->
                error.copy(
                    safeMessage = SaleorLogSanitizer.sanitizeErrorMessage(error.safeMessage, additionalSecrets)
                )
            }
            if (mutationErrors.isNotEmpty()) {
                SaleorResult.Failure(SaleorNetworkError.MutationErrors(mutationErrors))
            } else {
                SaleorResult.Success(data = decoded, partialErrors = graphQlErrors)
            }
        }
    }

    private fun parseHttpDateRetryAfter(rawDate: String, now: Instant): Long? = try {
        val retryAt = ZonedDateTime.parse(rawDate, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        ChronoUnit.SECONDS.between(now, retryAt).coerceAtLeast(0L)
    } catch (_: DateTimeParseException) {
        null
    }

    private fun evaluatePartialDataErrors(
        operation: SaleorOperation<*>,
        errors: List<SaleorGraphQlError>
    ): SaleorNetworkError? = if (operation.isMutation || operation.partialDataPolicy == PartialDataPolicy.REJECT) {
        classifyGraphQlErrors(errors)
    } else {
        // Даже при ALLOW_PARTIAL истёкший или невалидный токен не должен маскироваться под успех.
        errors.firstOrNull { it.code?.uppercase(Locale.ROOT) in UNAUTHORIZED_ERROR_CODES }
            ?.let { SaleorNetworkError.Unauthorized(code = it.code) }
    }

    private fun parseEnvelopeObject(bodyText: String): JsonObject? {
        val parsed = if (bodyText.isBlank()) {
            null
        } else {
            try {
                saleorJson.parseToJsonElement(bodyText) as? JsonObject
            } catch (_: SerializationException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        return parsed?.takeIf { "data" in it || "errors" in it }
    }

    private fun parseGraphQlErrors(root: JsonObject, additionalSecrets: Set<String>): List<SaleorGraphQlError>? {
        val rawErrors = root["errors"]
        return when {
            rawErrors == null || rawErrors is JsonNull -> emptyList()
            rawErrors !is JsonArray -> null
            else -> parseGraphQlErrorArray(rawErrors, additionalSecrets)
        }
    }

    private fun parseGraphQlErrorArray(array: JsonArray, additionalSecrets: Set<String>): List<SaleorGraphQlError>? {
        val parsed = ArrayList<SaleorGraphQlError>(array.size)
        for (item in array) {
            val errorObj = item as? JsonObject ?: return null
            val rawMessage = (errorObj["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val safeMessage = SaleorLogSanitizer.sanitizeErrorMessage(rawMessage, additionalSecrets)
            parsed += SaleorGraphQlError(
                code = extractGraphQlErrorCode(errorObj),
                path = extractGraphQlErrorPath(errorObj),
                safeMessage = safeMessage
            )
        }
        return parsed
    }

    private fun extractGraphQlErrorCode(errorObj: JsonObject): String? {
        val extensions = errorObj["extensions"] as? JsonObject
        val directCode = (extensions?.get("code") as? JsonPrimitive)
            ?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val exceptionCode = ((extensions?.get("exception") as? JsonObject)?.get("code") as? JsonPrimitive)
            ?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        return directCode ?: exceptionCode
    }

    private fun extractGraphQlErrorPath(errorObj: JsonObject): List<String> {
        val pathArray = errorObj["path"] as? JsonArray ?: return emptyList()
        return pathArray.mapNotNull { segment ->
            (segment as? JsonPrimitive)?.contentOrNull
        }
    }

    private fun <T> decodeData(dataElement: JsonElement, operation: SaleorOperation<T>): T? = try {
        saleorJson.decodeFromJsonElement(operation.dataDeserializer, dataElement)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
