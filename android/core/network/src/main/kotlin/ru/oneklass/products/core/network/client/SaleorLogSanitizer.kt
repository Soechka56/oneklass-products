package ru.oneklass.products.core.network.client

import java.util.Locale
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal object SaleorLogSanitizer {
    const val REDACTED: String = "[REDACTED]"
    const val REDACTED_AUTH_BODY: String = "[REDACTED_AUTH_BODY]"
    private const val MIN_SECRET_LENGTH: Int = 4
    private const val MAX_SAFE_MESSAGE_LENGTH: Int = 500

    private val SENSITIVE_HEADERS = setOf(
        "authorization",
        "cookie",
        "set-cookie",
        "proxy-authorization",
        "x-auth-token",
        "x-api-key"
    )

    private val SENSITIVE_JSON_FIELDS = setOf(
        "password",
        "oldpassword",
        "newpassword",
        "token",
        "accesstoken",
        "access_token",
        "refreshtoken",
        "refresh_token",
        "csrftoken",
        "csrf_token",
        "email",
        "pickupcode",
        "pickup_code",
        "authorization",
        "cookie",
        "set-cookie",
        "secret",
        "checkoutid",
        "checkout_id"
    )

    private const val HEADER_PATTERN =
        "Authorization|Cookie|Set-Cookie|Proxy-Authorization|X-Auth-Token|X-Api-Key"

    private const val FIELD_PATTERN =
        "password|oldPassword|newPassword|token|accessToken|access_token|" +
            "refreshToken|refresh_token|csrfToken|csrf_token|email|" +
            "pickupCode|pickup_code|authorization|cookie|secret|" +
            "checkoutId|checkout_id"

    private const val PLAIN_KEY_PATTERN =
        "password|oldPassword|newPassword|token|accessToken|access_token|" +
            "refreshToken|refresh_token|csrfToken|csrf_token|" +
            "pickupCode|pickup_code|authorization|cookie|secret|" +
            "checkoutId|checkout_id"

    private val SENSITIVE_HEADER_LINE_REGEX = Regex(
        """(?im)^(\s*(?:(?:->|<-)\s*)?(?:$HEADER_PATTERN)\s*:\s*).*$"""
    )
    private val AUTH_SCHEME_REGEX = Regex(
        """(?i)\b(Bearer|JWT)\s+[^\s,;\]}"']+"""
    )
    private val RAW_JWT_REGEX = Regex(
        """\beyJ[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}\b"""
    )
    private val SALEOR_CHECKOUT_RELAY_ID_REGEX = Regex(
        """Q2hlY2tvdXQ6[A-Za-z0-9+/=_-]+"""
    )
    private val JSON_STRING_FIELD_REGEX = Regex(
        """(?i)("(?:$FIELD_PATTERN)"\s*:\s*)"(?:\\.|[^"\\])*""""
    )
    private val JSON_PRIMITIVE_FIELD_REGEX = Regex(
        """(?i)("(?:$FIELD_PATTERN)"\s*:\s*)(?!null\b|"\[REDACTED\]")([^\s,}\]]+)"""
    )
    private val KEY_VALUE_FIELD_REGEX = Regex(
        """(?i)\b($PLAIN_KEY_PATTERN)\b(\s*[=:]\s*)""" +
            """(?!\[REDACTED\])(?:"(?:\\.|[^"\\])*"|'[^']*'|[^\s,;}\]]+)"""
    )
    private val EMAIL_REGEX = Regex(
        """\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b"""
    )
    private val BODY_BLOCK_REGEX = Regex(
        """(?s)(BODY START\r?\n)(.*?)(\r?\nBODY END)"""
    )
    private val AUTH_BODY_MARKER_REGEX = Regex(
        """(?i)\b(?:tokenCreate|tokenRefresh|tokenVerify|tokensDeactivateAll|""" +
            """SaleorTokenCreate|SaleorTokenRefresh|SaleorTokenVerify|SaleorTokensDeactivateAll|""" +
            """passwordChange|setPassword)\b"""
    )

    fun isSensitiveHeader(headerName: String): Boolean = headerName.lowercase(Locale.ROOT) in SENSITIVE_HEADERS

    fun extractSensitiveValues(variables: JsonObject, accessToken: String?): Set<String> {
        val secrets = linkedSetOf<String>()
        collectSensitiveValues(variables, secrets)
        accessToken?.trim()?.takeIf { it.length >= MIN_SECRET_LENGTH }?.let(secrets::add)
        return secrets
    }

    fun sanitize(raw: String, additionalSecrets: Set<String> = emptySet()): String {
        if (raw.isEmpty()) return ""
        val withSanitizedBodies = sanitizeBodyBlocks(raw)
        val redactedLines = withSanitizedBodies.lineSequence()
            .map(::sanitizeJsonLineIfValid)
            .joinToString(separator = "\n")
        return sanitizePlainText(redactedLines, additionalSecrets)
    }

    private fun sanitizeBodyBlocks(raw: String): String = BODY_BLOCK_REGEX.replace(raw) { match ->
        val prefix = match.groupValues[1]
        val body = match.groupValues[2]
        val suffix = match.groupValues[3]
        val sanitizedBody = if (AUTH_BODY_MARKER_REGEX.containsMatchIn(body)) {
            REDACTED_AUTH_BODY
        } else {
            sanitizeJsonLineIfValid(body)
        }
        "$prefix$sanitizedBody$suffix"
    }

    fun sanitizeErrorMessage(raw: String, additionalSecrets: Set<String> = emptySet()): String =
        sanitize(raw.trim(), additionalSecrets).take(MAX_SAFE_MESSAGE_LENGTH)

    private fun sanitizeJsonLineIfValid(line: String): String {
        val trimmed = line.trim()
        val isRedactedPlaceholder = trimmed == REDACTED || trimmed == REDACTED_AUTH_BODY
        val looksLikeJson = trimmed.startsWith('{') || trimmed.startsWith('[')
        val parsed = if (!isRedactedPlaceholder && looksLikeJson) {
            try {
                saleorJson.parseToJsonElement(trimmed)
            } catch (_: SerializationException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        } else {
            null
        }
        return if (parsed != null) {
            saleorJson.encodeToString(JsonElement.serializer(), redactJsonElement(parsed))
        } else {
            line
        }
    }

    private fun redactJsonElement(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(
            element.mapValues { (key, value) ->
                if (key.lowercase(Locale.ROOT) in SENSITIVE_JSON_FIELDS) {
                    redactSensitiveValue(value)
                } else {
                    redactJsonElement(value)
                }
            }
        )
        is JsonArray -> JsonArray(element.map(::redactJsonElement))
        is JsonPrimitive -> {
            if (element.isString) {
                JsonPrimitive(sanitizePlainText(element.content, emptySet()))
            } else {
                element
            }
        }
    }

    private fun redactSensitiveValue(value: JsonElement): JsonElement = when (value) {
        is JsonNull -> JsonNull
        is JsonPrimitive -> JsonPrimitive(REDACTED)
        is JsonArray -> JsonArray(value.map(::redactSensitiveValue))
        is JsonObject -> JsonObject(value.mapValues { (_, nested) -> redactSensitiveValue(nested) })
    }

    private fun sanitizePlainText(text: String, additionalSecrets: Set<String>): String {
        var sanitized = text
        sanitized = SENSITIVE_HEADER_LINE_REGEX.replace(sanitized, "$1$REDACTED")
        sanitized = AUTH_SCHEME_REGEX.replace(sanitized, "$1 $REDACTED")
        sanitized = RAW_JWT_REGEX.replace(sanitized, REDACTED)
        sanitized = SALEOR_CHECKOUT_RELAY_ID_REGEX.replace(sanitized, REDACTED)
        sanitized = JSON_STRING_FIELD_REGEX.replace(sanitized, "$1\"$REDACTED\"")
        sanitized = JSON_PRIMITIVE_FIELD_REGEX.replace(sanitized, "$1\"$REDACTED\"")
        sanitized = KEY_VALUE_FIELD_REGEX.replace(sanitized, "$1$2$REDACTED")
        sanitized = EMAIL_REGEX.replace(sanitized, REDACTED)

        if (additionalSecrets.isNotEmpty()) {
            val orderedSecrets = additionalSecrets
                .asSequence()
                .filter { it.length >= MIN_SECRET_LENGTH }
                .sortedByDescending { it.length }
            for (secret in orderedSecrets) {
                sanitized = sanitized.replace(secret, REDACTED)
            }
        }
        return sanitized
    }

    private fun collectSensitiveValues(element: JsonElement, target: MutableSet<String>) {
        when (element) {
            is JsonObject -> {
                for ((key, value) in element) {
                    if (key.lowercase(Locale.ROOT) in SENSITIVE_JSON_FIELDS) {
                        collectAllPrimitives(value, target)
                    } else {
                        collectSensitiveValues(value, target)
                    }
                }
            }
            is JsonArray -> element.forEach { collectSensitiveValues(it, target) }
            is JsonPrimitive -> {
                if (element.isString) {
                    SALEOR_CHECKOUT_RELAY_ID_REGEX.findAll(element.content).forEach { match ->
                        target.add(match.value)
                    }
                }
            }
        }
    }

    private fun collectAllPrimitives(element: JsonElement, target: MutableSet<String>) {
        when (element) {
            is JsonNull -> Unit
            is JsonPrimitive -> {
                element.contentOrNull?.trim()?.takeIf { it.length >= MIN_SECRET_LENGTH }?.let(target::add)
            }
            is JsonArray -> element.forEach { collectAllPrimitives(it, target) }
            is JsonObject -> element.values.forEach { collectAllPrimitives(it, target) }
        }
    }
}
