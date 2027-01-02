package ru.oneklass.products.feature.catalog.impl.data.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
internal data class SaleorCatalogDataDto(val products: SaleorProductsConnectionDto? = null)

@Serializable
internal data class SaleorProductsConnectionDto(
    val totalCount: Int? = null,
    val pageInfo: SaleorPageInfoDto? = null,
    val edges: List<SaleorProductEdgeDto?>? = null
)

@Serializable
internal data class SaleorPageInfoDto(val hasNextPage: Boolean? = null, val endCursor: String? = null)

@Serializable
internal data class SaleorProductEdgeDto(val node: SaleorProductNodeDto? = null)

@Serializable
internal data class SaleorProductNodeDto(
    val id: String? = null,
    val name: String? = null,
    val isAvailable: Boolean? = null,
    val thumbnail: SaleorImageDto? = null,
    val variants: List<SaleorProductVariantDto?>? = null
)

@Serializable
internal data class SaleorImageDto(val url: String? = null)

@Serializable
internal data class SaleorProductVariantDto(
    val id: String? = null,
    val name: String? = null,
    val quantityAvailable: Int? = null,
    val pricing: SaleorVariantPricingDto? = null
)

@Serializable
internal data class SaleorVariantPricingDto(val price: SaleorTaxedMoneyDto? = null)

@Serializable
internal data class SaleorTaxedMoneyDto(val gross: SaleorMoneyDto? = null)

@Serializable
internal data class SaleorMoneyDto(val amount: JsonElement? = null, val currency: String? = null)

@Serializable
internal data class SaleorCatalogCategoriesDataDto(val categories: SaleorCategoriesConnectionDto? = null)

@Serializable
internal data class SaleorCategoriesConnectionDto(val edges: List<SaleorCategoryEdgeDto?>? = null)

@Serializable
internal data class SaleorCategoryEdgeDto(val node: SaleorCategoryNodeDto? = null)

@Serializable
internal data class SaleorCategoryNodeDto(
    val id: String? = null,
    val name: String? = null,
    val products: SaleorCategoryProductsCountDto? = null
)

@Serializable
internal data class SaleorCategoryProductsCountDto(val totalCount: Int? = null)
