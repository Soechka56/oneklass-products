package ru.oneklass.products.feature.catalog.impl.data.mapper

import java.math.BigDecimal
import java.util.Currency
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogCategoryInfo
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataErrorReason
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageResult
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorCatalogCategoriesDataDto
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorCatalogDataDto
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorProductNodeDto
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorProductVariantDto
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorProductsConnectionDto
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorVariantPricingDto

internal data class MappedCatalogPage(val result: CatalogPageResult, val currency: CurrencyCode?)

internal object SaleorCatalogMapper {
    private const val CURRENCY_CODE_LENGTH = 3

    fun mapNetworkPage(
        data: SaleorCatalogDataDto,
        request: CatalogPageRequest,
        updatedAtEpochMs: Long
    ): MappedCatalogPage {
        val connection = data.products ?: failData(
            CatalogDataErrorReason.MISSING_PRODUCTS,
            "Saleor response has null products connection for channel '${request.channelSlug}'"
        )
        val (hasNextPage, endCursor, totalCount) = validateConnectionMeta(connection, request)
        val edges = connection.edges ?: failData(
            CatalogDataErrorReason.INVALID_RESPONSE_SHAPE,
            "Saleor products.edges must not be null"
        )

        val products = ArrayList<CatalogProduct>(edges.size)
        val seenProductIds = HashSet<String>(edges.size)
        val seenVariantIds = HashSet<String>()
        var pageCurrency: CurrencyCode? = null

        for (edge in edges) {
            val node = edge?.node ?: failData(
                CatalogDataErrorReason.INVALID_RESPONSE_SHAPE,
                "Saleor product edge node must not be null"
            )
            val (product, resolvedCurrency) = node.toDomainProduct(
                seenProductIds = seenProductIds,
                seenVariantIds = seenVariantIds,
                currentCurrency = pageCurrency,
                channelSlug = request.channelSlug
            )
            pageCurrency = resolvedCurrency
            products += product
        }

        val collision = seenVariantIds.firstOrNull { it in seenProductIds }
        if (collision != null) {
            failData(
                CatalogDataErrorReason.ID_COLLISION,
                "Saleor variantId '$collision' collides with productId in channel '${request.channelSlug}'"
            )
        }

        return MappedCatalogPage(
            result = CatalogPageResult(
                products = products,
                nextCursor = endCursor,
                hasNextPage = hasNextPage,
                totalCount = totalCount,
                isStale = false,
                updatedAtEpochMs = updatedAtEpochMs,
                allowsOrdering = true
            ),
            currency = pageCurrency
        )
    }

    fun mapCategories(data: SaleorCatalogCategoriesDataDto): List<CatalogCategoryInfo> {
        val unique = LinkedHashMap<String, CatalogCategoryInfo>()
        data.categories?.edges
            .orEmpty()
            .asSequence()
            .mapNotNull { it?.node }
            .filter { (it.products?.totalCount ?: 0) > 0 }
            .forEach { node ->
                val id = node.id?.trim().orEmpty()
                val name = node.name?.trim().orEmpty()
                if (id.isNotEmpty() && name.isNotEmpty()) {
                    unique.putIfAbsent(id, CatalogCategoryInfo(id = id, name = name))
                }
            }
        return unique.values.toList()
    }

    internal fun ensureSingleCurrency(
        current: CurrencyCode?,
        variants: List<CatalogVariant>,
        channelSlug: String
    ): CurrencyCode? {
        var resolved = current
        for (variant in variants) {
            val variantCurrency = variant.price?.currency ?: continue
            if (resolved == null) {
                resolved = variantCurrency
            } else if (resolved != variantCurrency) {
                failData(
                    CatalogDataErrorReason.MIXED_CURRENCY,
                    "Mixed currencies in channel '$channelSlug': ${resolved.code} vs ${variantCurrency.code}"
                )
            }
        }
        return resolved
    }

    internal fun mapAvailability(isAvailable: Boolean?): CatalogAvailability = when (isAvailable) {
        true -> CatalogAvailability.AVAILABLE
        false -> CatalogAvailability.UNAVAILABLE
        null -> CatalogAvailability.UNKNOWN
    }

    internal fun mapStockState(quantityAvailable: Int?): CatalogStockState = when {
        quantityAvailable == null -> CatalogStockState.Unknown
        quantityAvailable == 0 -> CatalogStockState.OutOfStock
        quantityAvailable > 0 -> CatalogStockState.InStock(quantityAvailable)
        else -> failData(
            CatalogDataErrorReason.INVALID_QUANTITY,
            "Saleor quantityAvailable must be non-negative, got $quantityAvailable"
        )
    }

    private fun validateConnectionMeta(
        connection: SaleorProductsConnectionDto,
        request: CatalogPageRequest
    ): Triple<Boolean, String?, Int?> {
        val pageInfo = connection.pageInfo ?: failData(
            CatalogDataErrorReason.INVALID_RESPONSE_SHAPE,
            "Saleor products connection is missing pageInfo"
        )
        val hasNextPage = pageInfo.hasNextPage ?: failData(
            CatalogDataErrorReason.INVALID_RESPONSE_SHAPE,
            "Saleor pageInfo.hasNextPage must not be null"
        )
        val endCursor = pageInfo.endCursor
        if (hasNextPage && endCursor.isNullOrEmpty()) {
            failData(
                CatalogDataErrorReason.MISSING_CURSOR,
                "Saleor pageInfo.endCursor is required when hasNextPage is true"
            )
        }
        if (hasNextPage && endCursor == request.afterCursor) {
            failData(
                CatalogDataErrorReason.CURSOR_LOOP,
                "Saleor pagination returned identical endCursor as request afterCursor"
            )
        }
        val totalCount = connection.totalCount
        if (totalCount != null && totalCount < 0) {
            failData(
                CatalogDataErrorReason.INVALID_RESPONSE_SHAPE,
                "Saleor products.totalCount must be non-negative, got $totalCount"
            )
        }
        return Triple(hasNextPage, endCursor, totalCount)
    }

    private fun SaleorProductNodeDto.toDomainProduct(
        seenProductIds: MutableSet<String>,
        seenVariantIds: MutableSet<String>,
        currentCurrency: CurrencyCode?,
        channelSlug: String
    ): Pair<CatalogProduct, CurrencyCode?> {
        val productId = id?.takeIf { it.isNotBlank() } ?: failData(
            CatalogDataErrorReason.INVALID_RESPONSE_SHAPE,
            "Saleor product node is missing non-blank id"
        )
        if (!seenProductIds.add(productId)) {
            failData(CatalogDataErrorReason.DUPLICATE_ID, "Duplicate productId '$productId' in Saleor response")
        }
        val productName = name?.takeIf { it.isNotBlank() } ?: failData(
            CatalogDataErrorReason.INVALID_RESPONSE_SHAPE,
            "Saleor product '$productId' is missing non-blank name"
        )

        val mappedVariants = variants.orEmpty().map { variantDto ->
            val variant = variantDto ?: failData(
                CatalogDataErrorReason.INVALID_RESPONSE_SHAPE,
                "Saleor product '$productId' contains null variant entry"
            )
            variant.toDomainVariant(productId, seenVariantIds)
        }
        val resolvedCurrency = ensureSingleCurrency(currentCurrency, mappedVariants, channelSlug)

        val product = CatalogProduct(
            productId = productId,
            name = productName,
            availability = mapAvailability(isAvailable),
            thumbnailUrl = thumbnail?.url?.trim()?.takeIf { it.isNotEmpty() },
            variants = mappedVariants
        )
        return product to resolvedCurrency
    }

    private fun SaleorProductVariantDto.toDomainVariant(
        productId: String,
        seenVariantIds: MutableSet<String>
    ): CatalogVariant {
        val variantId = id?.takeIf { it.isNotBlank() } ?: failData(
            CatalogDataErrorReason.INVALID_RESPONSE_SHAPE,
            "Saleor variant of product '$productId' is missing non-blank id"
        )
        if (variantId == productId) {
            failData(CatalogDataErrorReason.ID_COLLISION, "Saleor variantId '$variantId' equals productId")
        }
        if (!seenVariantIds.add(variantId)) {
            failData(CatalogDataErrorReason.DUPLICATE_ID, "Duplicate variantId '$variantId' in Saleor response")
        }

        val price = parsePrice(pricing)
        return CatalogVariant(
            variantId = variantId,
            name = name.orEmpty(),
            price = price,
            stockState = mapStockState(quantityAvailable),
            hasFreshPrice = price != null
        )
    }

    private fun parsePrice(pricing: SaleorVariantPricingDto?): Money? {
        val gross = pricing?.price?.gross
        val currency = gross?.currency?.let(::parseCurrency)
        val rawAmount = gross?.amount?.let(::parseDecimalAmountString)
        return if (currency == null || rawAmount == null) {
            null
        } else {
            val scale = resolveCurrencyScale(currency)
            try {
                Money.fromDecimalString(rawAmount = rawAmount, currency = currency, scale = scale)
            } catch (error: ArithmeticException) {
                failData(
                    CatalogDataErrorReason.INVALID_PRICE,
                    "Saleor price amount '$rawAmount' overflows Money representation",
                    error
                )
            } catch (error: IllegalArgumentException) {
                failData(
                    CatalogDataErrorReason.INVALID_PRICE,
                    "Saleor price amount '$rawAmount' is invalid for ${currency.code}",
                    error
                )
            }
        }
    }

    // Декодируем сырое число JSON через BigDecimal без промежуточного преобразования в Double/Float.
    private fun parseDecimalAmountString(element: JsonElement): String? {
        if (element is JsonNull) return null
        val primitive = element as? JsonPrimitive ?: failData(
            CatalogDataErrorReason.INVALID_PRICE,
            "Saleor gross.amount must be a JSON numeric primitive"
        )
        if (primitive.isString || primitive.booleanOrNull != null) {
            failData(
                CatalogDataErrorReason.INVALID_PRICE,
                "Saleor gross.amount must be a numeric literal, not string or boolean"
            )
        }
        val raw = primitive.content.trim()
        val parsed = try {
            BigDecimal(raw)
        } catch (error: NumberFormatException) {
            failData(
                CatalogDataErrorReason.INVALID_PRICE,
                "Saleor gross.amount '$raw' is not a valid finite decimal",
                error
            )
        }
        if (parsed < BigDecimal.ZERO) {
            failData(
                CatalogDataErrorReason.INVALID_PRICE,
                "Saleor gross.amount must be non-negative, got '$raw'"
            )
        }
        return raw
    }

    private fun parseCurrency(rawCurrency: String): CurrencyCode {
        if (rawCurrency.length != CURRENCY_CODE_LENGTH || rawCurrency.any { it !in 'A'..'Z' }) {
            failData(CatalogDataErrorReason.INVALID_CURRENCY, "Invalid ISO-4217 currency code '$rawCurrency'")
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

    private fun failData(reason: CatalogDataErrorReason, message: String, cause: Throwable? = null): Nothing =
        throw CatalogDataException(reason = reason, message = message, cause = cause)
}
