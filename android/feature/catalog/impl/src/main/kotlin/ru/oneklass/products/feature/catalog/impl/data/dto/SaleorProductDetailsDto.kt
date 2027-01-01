package ru.oneklass.products.feature.catalog.impl.data.dto

import kotlinx.serialization.Serializable

@Serializable
internal data class SaleorCategoryDto(val id: String? = null, val name: String? = null)

@Serializable
internal data class SaleorProductMediaDto(val url: String? = null, val alt: String? = null, val type: String? = null)

@Serializable
internal data class SaleorProductDetailsVariantDto(
    val id: String? = null,
    val name: String? = null,
    val sku: String? = null,
    val quantityAvailable: Int? = null,
    val pricing: SaleorVariantPricingDto? = null
)

@Serializable
internal data class SaleorProductDetailsNodeDto(
    val id: String? = null,
    val name: String? = null,
    val description: String? = null,
    val isAvailable: Boolean? = null,
    val category: SaleorCategoryDto? = null,
    val thumbnail: SaleorImageDto? = null,
    val media: List<SaleorProductMediaDto?>? = null,
    val variants: List<SaleorProductDetailsVariantDto?>? = null
)

@Serializable
internal data class SaleorProductDetailsResponseDto(val product: SaleorProductDetailsNodeDto? = null)
