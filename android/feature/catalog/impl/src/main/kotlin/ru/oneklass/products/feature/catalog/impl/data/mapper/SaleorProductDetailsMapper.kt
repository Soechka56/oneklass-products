package ru.oneklass.products.feature.catalog.impl.data.mapper

import java.math.BigDecimal
import java.util.Currency
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataErrorReason
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProductDetails
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorProductDetailsNodeDto
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorProductDetailsVariantDto
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorVariantPricingDto

internal object SaleorProductDetailsMapper {
    private const val CURRENCY_CODE_LENGTH: Int = 3
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val descriptionJson = Json { ignoreUnknownKeys = true }

    fun mapProductDetails(
        node: SaleorProductDetailsNodeDto,
        channelSlug: String,
        updatedAtEpochMs: Long
    ): CatalogProductDetails {
        val productId = node.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: failData(CatalogDataErrorReason.INVALID_RESPONSE_SHAPE, "Saleor product is missing id")
        val productName = node.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: failData(CatalogDataErrorReason.INVALID_RESPONSE_SHAPE, "Saleor product is missing name")

        val seenVariantIds = HashSet<String>()
        val mappedVariants = node.variants.orEmpty().map { dto ->
            val variant = dto ?: failData(CatalogDataErrorReason.INVALID_RESPONSE_SHAPE, "Null variant entry")
            mapVariant(variant, productId, seenVariantIds)
        }
        SaleorCatalogMapper.ensureSingleCurrency(current = null, variants = mappedVariants, channelSlug = channelSlug)

        val mediaUrls = node.media
            .orEmpty()
            .mapNotNull { it?.url?.trim()?.takeIf(String::isNotEmpty) }
            .distinct()
        val thumbnailUrl = node.thumbnail?.url?.trim()?.takeIf { it.isNotEmpty() } ?: mediaUrls.firstOrNull()
        val primarySku = node.variants.orEmpty().firstNotNullOfOrNull { it?.sku?.trim()?.takeIf(String::isNotEmpty) }

        val product = CatalogProduct(
            productId = productId,
            name = productName,
            availability = SaleorCatalogMapper.mapAvailability(node.isAvailable),
            thumbnailUrl = thumbnailUrl,
            variants = mappedVariants
        )

        return CatalogProductDetails(
            product = product,
            description = parseEditorJsDescription(node.description),
            categoryName = node.category?.name?.trim()?.takeIf { it.isNotEmpty() },
            sku = primarySku,
            imageUrls = mediaUrls,
            isStale = false,
            allowsOrdering = true,
            updatedAtEpochMs = updatedAtEpochMs
        )
    }

    internal fun parseEditorJsDescription(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parsed = if (trimmed.startsWith('{')) {
            try {
                descriptionJson.parseToJsonElement(trimmed) as? JsonObject
            } catch (_: SerializationException) {
                null
            }
        } else {
            null
        }
        val blocks = parsed?.get("blocks") as? JsonArray
        val text = if (blocks != null) {
            blocks.mapNotNull(::extractBlockText).joinToString(separator = "\n\n")
        } else {
            sanitizeInlineText(trimmed)
        }
        return text.trim().takeIf { it.isNotEmpty() }
    }

    private fun extractBlockText(block: JsonElement): String? {
        val data = (block as? JsonObject)?.get("data") as? JsonObject ?: return null
        val direct = (data["text"] as? JsonPrimitive)?.contentOrNull?.let(::sanitizeInlineText)
        val listItems = (data["items"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(::sanitizeInlineText) }
            ?.takeIf { it.isNotEmpty() }
            ?.joinToString(separator = "\n") { "• $it" }
        return direct?.takeIf { it.isNotEmpty() } ?: listItems
    }

    private fun sanitizeInlineText(raw: String): String = raw
        .replace(HTML_TAG_REGEX, "")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace(WHITESPACE_REGEX, " ")
        .trim()

    private fun mapVariant(
        dto: SaleorProductDetailsVariantDto,
        productId: String,
        seenVariantIds: MutableSet<String>
    ): CatalogVariant {
        val variantId = dto.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: failData(CatalogDataErrorReason.INVALID_RESPONSE_SHAPE, "Variant is missing id")
        if (variantId == productId) {
            failData(CatalogDataErrorReason.ID_COLLISION, "Variant id collides with productId")
        }
        if (!seenVariantIds.add(variantId)) {
            failData(CatalogDataErrorReason.DUPLICATE_ID, "Duplicate variantId in product details")
        }
        val price = parsePrice(dto.pricing)
        return CatalogVariant(
            variantId = variantId,
            name = dto.name.orEmpty(),
            price = price,
            stockState = SaleorCatalogMapper.mapStockState(dto.quantityAvailable),
            hasFreshPrice = price != null
        )
    }

    private fun parsePrice(pricing: SaleorVariantPricingDto?): Money? {
        val gross = pricing?.price?.gross
        val currency = gross?.currency?.let(::parseCurrency)
        val rawAmount = gross?.amount?.let(::parseDecimalAmount)
        return if (currency == null || rawAmount == null) {
            null
        } else {
            val fractionDigits = runCatching {
                Currency.getInstance(currency.code).defaultFractionDigits
            }.getOrNull()
            val scale = if (fractionDigits != null && fractionDigits in 0..Money.MAX_SCALE) {
                fractionDigits
            } else {
                Money.DEFAULT_SCALE
            }
            try {
                Money.fromDecimalString(rawAmount = rawAmount, currency = currency, scale = scale)
            } catch (error: ArithmeticException) {
                failData(CatalogDataErrorReason.INVALID_PRICE, "Saleor price overflows Money", error)
            } catch (error: IllegalArgumentException) {
                failData(CatalogDataErrorReason.INVALID_PRICE, "Saleor price is invalid", error)
            }
        }
    }

    private fun parseDecimalAmount(element: JsonElement): String? {
        if (element is JsonNull) return null
        val primitive = element as? JsonPrimitive
            ?: failData(CatalogDataErrorReason.INVALID_PRICE, "Saleor gross.amount must be numeric")
        if (primitive.isString || primitive.booleanOrNull != null) {
            failData(CatalogDataErrorReason.INVALID_PRICE, "Saleor gross.amount must be numeric literal")
        }
        val raw = primitive.content.trim()
        val parsed = try {
            BigDecimal(raw)
        } catch (error: NumberFormatException) {
            failData(CatalogDataErrorReason.INVALID_PRICE, "Invalid decimal amount", error)
        }
        if (parsed < BigDecimal.ZERO) {
            failData(CatalogDataErrorReason.INVALID_PRICE, "Price amount must be non-negative")
        }
        return raw
    }

    private fun parseCurrency(rawCurrency: String): CurrencyCode {
        if (rawCurrency.length != CURRENCY_CODE_LENGTH || rawCurrency.any { it !in 'A'..'Z' }) {
            failData(CatalogDataErrorReason.INVALID_CURRENCY, "Invalid currency code '$rawCurrency'")
        }
        return CurrencyCode(rawCurrency)
    }

    private fun failData(reason: CatalogDataErrorReason, message: String, cause: Throwable? = null): Nothing =
        throw CatalogDataException(reason = reason, message = message, cause = cause)
}
