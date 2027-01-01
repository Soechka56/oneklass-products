package ru.oneklass.products.feature.cart.impl.data.mapper

import java.math.BigDecimal
import java.util.Currency
import java.util.Locale
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.network.exception.SaleorMutationError
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartLine
import ru.oneklass.products.feature.cart.api.domain.model.CartLineIssue
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutLineDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorCheckoutLineProblemDto
import ru.oneklass.products.feature.cart.impl.data.dto.SaleorMoneyDto

internal data class MappedCheckout(val checkoutId: String, val snapshot: CartSnapshot)

internal object SaleorCheckoutMapper {
    private const val CURRENCY_CODE_LENGTH: Int = 3
    private const val PROBLEM_INSUFFICIENT_STOCK: String = "CheckoutLineProblemInsufficientStock"
    private const val PROBLEM_VARIANT_UNAVAILABLE: String = "CheckoutLineProblemVariantNotAvailable"

    fun mapCheckout(
        dto: SaleorCheckoutDto,
        scope: CartScopeKey,
        previousSnapshot: CartSnapshot?,
        updatedAtEpochMs: Long
    ): MappedCheckout {
        val checkoutId = dto.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: invalidResponse("Saleor checkout response is missing checkout id")
        val responseChannel = dto.channel?.slug?.trim()?.takeIf { it.isNotEmpty() }
        if (responseChannel != null && responseChannel != scope.channelSlug) {
            invalidResponse("Saleor checkout channel mismatch for active scope")
        }

        val rawLines = dto.lines ?: invalidResponse("Saleor checkout lines must not be null")
        val seenLineIds = HashSet<String>(rawLines.size)
        val seenVariantIds = HashSet<String>(rawLines.size)
        var checkoutCurrency: CurrencyCode? = null
        val mappedLines = ArrayList<CartLine>(rawLines.size)

        for (rawLine in rawLines) {
            val lineDto = rawLine ?: invalidResponse("Saleor checkout contains null line entry")
            val line = mapLine(
                dto = lineDto,
                checkoutId = checkoutId,
                seenLineIds = seenLineIds,
                seenVariantIds = seenVariantIds,
                previousLine = previousSnapshot?.lineForVariant(lineDto.variant?.id.orEmpty())
            )
            checkoutCurrency = verifySameCurrency(checkoutCurrency, line.unitPrice.currency)
            checkoutCurrency = verifySameCurrency(checkoutCurrency, line.totalPrice.currency)
            mappedLines += line
        }

        val subtotal = dto.subtotalPrice?.gross?.let(::parseMoneyOrNull)?.also {
            checkoutCurrency = verifySameCurrency(checkoutCurrency, it.currency)
        }
        val shipping = dto.shippingPrice?.gross?.let(::parseMoneyOrNull)?.also {
            checkoutCurrency = verifySameCurrency(checkoutCurrency, it.currency)
        }
        val total = dto.totalPrice?.gross?.let(::parseMoneyOrNull)?.also {
            verifySameCurrency(checkoutCurrency, it.currency)
        }

        val serverQuantity = dto.quantity
        if (serverQuantity != null && serverQuantity < 0) {
            invalidResponse("Saleor checkout quantity must be non-negative")
        }
        val computedQuantity = mappedLines.sumOf { it.quantity }
        val resolvedTotalQuantity = serverQuantity ?: computedQuantity

        return MappedCheckout(
            checkoutId = checkoutId,
            snapshot = CartSnapshot(
                scope = scope,
                lines = mappedLines,
                totalQuantity = resolvedTotalQuantity,
                subtotalPrice = subtotal,
                shippingPrice = shipping,
                totalPrice = total,
                hasActiveCheckout = true,
                updatedAtEpochMs = updatedAtEpochMs
            )
        )
    }

    fun mapNetworkError(error: SaleorNetworkError): CartOperationException = when (error) {
        SaleorNetworkError.Timeout -> CartOperationException(
            reason = CartErrorReason.TIMEOUT,
            message = "Saleor checkout request timed out"
        )
        SaleorNetworkError.NetworkUnavailable -> CartOperationException(
            reason = CartErrorReason.NETWORK_UNAVAILABLE,
            message = "Network unavailable while updating Saleor checkout"
        )
        is SaleorNetworkError.Unauthorized -> CartOperationException(
            reason = CartErrorReason.UNAUTHORIZED,
            message = "Unauthorized Saleor checkout operation",
            errorCode = error.code
        )
        is SaleorNetworkError.Forbidden -> CartOperationException(
            reason = CartErrorReason.FORBIDDEN,
            message = "Forbidden Saleor checkout operation",
            errorCode = error.code
        )
        is SaleorNetworkError.RateLimited -> CartOperationException(
            reason = CartErrorReason.RATE_LIMITED,
            message = "Saleor checkout request rate limited"
        )
        is SaleorNetworkError.ServerError -> CartOperationException(
            reason = CartErrorReason.SERVER_ERROR,
            message = "Saleor server error HTTP ${error.statusCode}"
        )
        is SaleorNetworkError.HttpClientError -> CartOperationException(
            reason = CartErrorReason.INVALID_RESPONSE,
            message = "Saleor HTTP error ${error.statusCode}"
        )
        SaleorNetworkError.InvalidJson,
        SaleorNetworkError.EmptyData -> CartOperationException(
            reason = CartErrorReason.INVALID_RESPONSE,
            message = "Invalid Saleor checkout response"
        )
        is SaleorNetworkError.GraphQlErrors -> CartOperationException(
            reason = CartErrorReason.GRAPHQL_ERROR,
            message = error.errors.firstOrNull()?.safeMessage?.ifBlank { "Saleor GraphQL error" }
                ?: "Saleor GraphQL error",
            errorCode = error.errors.firstOrNull()?.code
        )
        is SaleorNetworkError.MutationErrors -> mapMutationErrors(error.errors)
    }

    fun attachAdjustmentIssueIfNeeded(
        snapshot: CartSnapshot,
        requestedVariantId: String?,
        requestedQty: Int?
    ): CartSnapshot {
        val confirmedLine = if (requestedVariantId != null && requestedQty != null && requestedQty > 0) {
            snapshot.lineForVariant(requestedVariantId)
        } else {
            null
        }
        return if (confirmedLine == null || requestedQty == null || confirmedLine.quantity == requestedQty) {
            snapshot
        } else {
            val adjustedIssue = CartLineIssue.QuantityAdjusted(
                requestedQuantity = requestedQty,
                confirmedQuantity = confirmedLine.quantity
            )
            val updatedLines = snapshot.lines.map { line ->
                if (line.variantId == requestedVariantId) line.copy(issues = line.issues + adjustedIssue) else line
            }
            snapshot.copy(lines = updatedLines)
        }
    }

    private fun mapMutationErrors(errors: List<SaleorMutationError>): CartOperationException {
        val primary = errors.firstOrNull()
        val normalizedCode = primary?.code?.uppercase(Locale.ROOT)
        val reason = when (normalizedCode) {
            "INSUFFICIENT_STOCK" -> CartErrorReason.INSUFFICIENT_STOCK
            "QUANTITY_GREATER_THAN_LIMIT" -> CartErrorReason.QUANTITY_LIMIT_EXCEEDED
            "PRODUCT_UNAVAILABLE_FOR_PURCHASE",
            "PRODUCT_NOT_PUBLISHED",
            "UNAVAILABLE_VARIANT_IN_CHANNEL",
            "CHANNEL_INACTIVE" -> CartErrorReason.VARIANT_UNAVAILABLE
            "NOT_FOUND" -> CartErrorReason.CHECKOUT_NOT_FOUND
            else -> CartErrorReason.GRAPHQL_ERROR
        }
        val safeMessage = primary?.safeMessage?.takeIf { it.isNotBlank() } ?: "Saleor checkout mutation failed"
        return CartOperationException(reason = reason, message = safeMessage, errorCode = primary?.code)
    }

    private fun mapLine(
        dto: SaleorCheckoutLineDto,
        checkoutId: String,
        seenLineIds: MutableSet<String>,
        seenVariantIds: MutableSet<String>,
        previousLine: CartLine?
    ): CartLine {
        val lineId = dto.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: invalidResponse("Saleor checkout line is missing id")
        val variant = dto.variant ?: invalidResponse("Saleor checkout line is missing variant")
        val variantId = variant.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: invalidResponse("Saleor checkout line is missing variantId")
        val product = variant.product ?: invalidResponse("Saleor checkout line is missing product")
        val productId = product.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: invalidResponse("Saleor checkout line is missing productId")
        val productName = product.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: invalidResponse("Saleor checkout line is missing product name")
        val quantity = dto.quantity?.takeIf { it > 0 }
            ?: invalidResponse("Saleor checkout line quantity must be positive")
        val quantityAvailable = variant.quantityAvailable
        if (quantityAvailable != null && quantityAvailable < 0) {
            invalidResponse("Saleor variant quantityAvailable must be non-negative")
        }

        validateDistinctLineIds(checkoutId, lineId, variantId, productId, seenLineIds, seenVariantIds)

        val unitPrice = dto.unitPrice?.gross?.let(::parseMoneyOrNull)
            ?: invalidResponse("Saleor checkout line is missing unitPrice")
        val totalPrice = dto.totalPrice?.gross?.let(::parseMoneyOrNull)
            ?: invalidResponse("Saleor checkout line is missing totalPrice")
        val priorUnitPrice = dto.priorUnitPrice?.let(::parseMoneyOrNull)
        val priorTotalPrice = dto.priorTotalPrice?.let(::parseMoneyOrNull)

        val issues = collectLineIssues(
            problems = dto.problems.orEmpty(),
            unitPrice = unitPrice,
            priorUnitPrice = priorUnitPrice,
            previousUnitPrice = previousLine?.unitPrice
        )
        val resolvedPriorUnitPrice = priorUnitPrice ?: previousLine?.unitPrice?.takeIf { it != unitPrice }

        return CartLine(
            lineId = lineId,
            productId = productId,
            variantId = variantId,
            productName = productName,
            variantName = variant.name.orEmpty(),
            thumbnailUrl = product.thumbnail?.url?.trim()?.takeIf { it.isNotEmpty() },
            quantity = quantity,
            unitPrice = unitPrice,
            priorUnitPrice = resolvedPriorUnitPrice,
            totalPrice = totalPrice,
            priorTotalPrice = priorTotalPrice,
            quantityAvailable = quantityAvailable,
            issues = issues
        )
    }

    private fun validateDistinctLineIds(
        checkoutId: String,
        lineId: String,
        variantId: String,
        productId: String,
        seenLineIds: MutableSet<String>,
        seenVariantIds: MutableSet<String>
    ) {
        if (lineId == checkoutId || variantId == checkoutId || productId == checkoutId) {
            invalidResponse("Saleor checkout line identifier collides with checkoutId")
        }
        if (lineId == variantId || lineId == productId || variantId == productId) {
            invalidResponse("Saleor lineId, variantId and productId must be distinct")
        }
        if (!seenLineIds.add(lineId)) {
            invalidResponse("Duplicate checkout lineId in Saleor response")
        }
        if (!seenVariantIds.add(variantId)) {
            invalidResponse("Duplicate variantId in Saleor checkout lines")
        }
    }

    private fun collectLineIssues(
        problems: List<SaleorCheckoutLineProblemDto?>,
        unitPrice: Money,
        priorUnitPrice: Money?,
        previousUnitPrice: Money?
    ): List<CartLineIssue> = buildList {
        val baselinePrice = priorUnitPrice ?: previousUnitPrice
        if (baselinePrice != null && baselinePrice != unitPrice) {
            add(CartLineIssue.PriceChanged(previousUnitPrice = baselinePrice, currentUnitPrice = unitPrice))
        }
        for (problem in problems) {
            when (problem?.typeName) {
                PROBLEM_INSUFFICIENT_STOCK -> {
                    val available = problem.availableQuantity
                    if (available != null && available < 0) {
                        invalidResponse("Negative availableQuantity in checkout problem")
                    }
                    add(CartLineIssue.InsufficientStock(availableQuantity = available))
                }
                PROBLEM_VARIANT_UNAVAILABLE -> add(CartLineIssue.VariantUnavailable)
            }
        }
    }

    private fun parseMoneyOrNull(moneyDto: SaleorMoneyDto): Money? {
        val rawCurrency = moneyDto.currency?.trim()?.takeIf { it.isNotEmpty() }
        val rawAmount = parseNonNegativeDecimalOrNull(moneyDto.amount)
        return if (rawCurrency == null || rawAmount == null) {
            null
        } else {
            val currency = parseCurrency(rawCurrency)
            val scale = resolveCurrencyScale(currency)
            try {
                Money.fromDecimalString(rawAmount = rawAmount, currency = currency, scale = scale)
            } catch (error: ArithmeticException) {
                invalidResponse("Saleor money amount overflows Money representation", error)
            } catch (error: IllegalArgumentException) {
                invalidResponse("Saleor money amount is invalid for ${currency.code}", error)
            }
        }
    }

    private fun parseNonNegativeDecimalOrNull(element: JsonElement?): String? {
        if (element == null || element is JsonNull) return null
        val primitive = element as? JsonPrimitive
            ?: invalidResponse("Saleor money amount must be a numeric JSON primitive")
        if (primitive.isString || primitive.booleanOrNull != null) {
            invalidResponse("Saleor money amount must be a numeric literal")
        }
        val raw = primitive.content.trim()
        val parsed = try {
            BigDecimal(raw)
        } catch (error: NumberFormatException) {
            invalidResponse("Saleor money amount is not a finite decimal", error)
        }
        if (parsed < BigDecimal.ZERO) {
            invalidResponse("Saleor checkout money amount must be non-negative")
        }
        return raw
    }

    private fun parseCurrency(rawCurrency: String): CurrencyCode {
        if (rawCurrency.length != CURRENCY_CODE_LENGTH || rawCurrency.any { it !in 'A'..'Z' }) {
            invalidResponse("Invalid ISO-4217 currency code in Saleor checkout")
        }
        return CurrencyCode(rawCurrency)
    }

    private fun resolveCurrencyScale(currency: CurrencyCode): Int {
        val fractionDigits = runCatching {
            Currency.getInstance(currency.code).defaultFractionDigits
        }.getOrNull()
        return if (fractionDigits != null && fractionDigits in 0..Money.MAX_SCALE) {
            fractionDigits
        } else {
            Money.DEFAULT_SCALE
        }
    }

    private fun verifySameCurrency(current: CurrencyCode?, next: CurrencyCode): CurrencyCode {
        if (current != null && current != next) {
            invalidResponse("Mixed currencies inside a single Saleor checkout")
        }
        return next
    }

    private fun invalidResponse(message: String, cause: Throwable? = null): Nothing =
        throw CartOperationException(reason = CartErrorReason.INVALID_RESPONSE, message = message, cause = cause)
}
