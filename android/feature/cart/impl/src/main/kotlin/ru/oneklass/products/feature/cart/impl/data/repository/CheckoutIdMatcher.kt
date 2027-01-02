package ru.oneklass.products.feature.cart.impl.data.repository

import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import kotlinx.coroutines.CancellationException
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException

internal fun SessionReader.ensureActiveCustomerSession(origin: AccessScope) {
    if (!isCurrent(origin)) {
        throw CancellationException("Customer session changed")
    }
}

internal object CheckoutIdMatcher {
    private const val REDACTED_TOKEN: String = "[REDACTED]"
    private const val RELAY_CHECKOUT_PREFIX: String = "Checkout:"
    private val UUID_REGEX = Regex(
        "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    )

    fun matches(checkoutId: String, orderCheckoutId: String?): Boolean {
        val expected = checkoutId.trim()
        val candidate = orderCheckoutId?.trim()
        return when {
            expected.isEmpty() || candidate.isNullOrEmpty() -> false
            expected == candidate -> true
            else -> {
                val expectedUuid = extractUuid(expected)
                expectedUuid != null && expectedUuid == extractUuid(candidate)
            }
        }
    }

    fun extractUuid(raw: String): String? {
        val trimmed = raw.trim()
        val candidate = when {
            trimmed.isEmpty() -> null
            UUID_REGEX.matches(trimmed) -> trimmed
            trimmed.startsWith(RELAY_CHECKOUT_PREFIX) -> trimmed.removePrefix(RELAY_CHECKOUT_PREFIX)
            else -> decodeBase64Utf8OrNull(trimmed)
                ?.takeIf { it.startsWith(RELAY_CHECKOUT_PREFIX) }
                ?.removePrefix(RELAY_CHECKOUT_PREFIX)
        }
        return candidate?.takeIf { UUID_REGEX.matches(it) }?.lowercase(Locale.ROOT)
    }

    fun sanitizeException(error: CartOperationException, checkoutId: String?): CartOperationException {
        val rawMessage = error.message.orEmpty()
        val sanitized = redactCheckoutId(rawMessage, checkoutId)
        return if (sanitized == rawMessage) {
            error
        } else {
            CartOperationException(
                reason = error.reason,
                message = sanitized,
                errorCode = error.errorCode,
                availableQuantity = error.availableQuantity,
                cause = error.cause
            )
        }
    }

    fun redactCheckoutId(text: String, checkoutId: String?): String {
        val secret = checkoutId?.trim()?.takeIf { it.isNotEmpty() } ?: return text
        var result = text.replace(secret, REDACTED_TOKEN)
        val uuid = extractUuid(secret)
        if (uuid != null) {
            result = result.replace("$RELAY_CHECKOUT_PREFIX$uuid", REDACTED_TOKEN, ignoreCase = true)
            result = result.replace(uuid, REDACTED_TOKEN, ignoreCase = true)
        }
        return result
    }

    private fun decodeBase64Utf8OrNull(value: String): String? {
        val bytes = try {
            if ('-' in value || '_' in value) {
                Base64.getUrlDecoder().decode(value)
            } else {
                Base64.getDecoder().decode(value)
            }
        } catch (_: IllegalArgumentException) {
            return null
        }
        return String(bytes, StandardCharsets.UTF_8)
    }
}
