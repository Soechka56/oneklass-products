package ru.oneklass.products.feature.catalog.api.domain.model

/**
 * Детальное представление товара для карточки товара (PDP) с подтверждёнными полями Saleor.
 * Все денежные и складские инварианты согласованы с [CatalogProduct].
 */
data class CatalogProductDetails(
    val product: CatalogProduct,
    val description: String? = null,
    val categoryName: String? = null,
    val sku: String? = null,
    val imageUrls: List<String> = emptyList(),
    val isStale: Boolean = false,
    val allowsOrdering: Boolean = !isStale,
    val updatedAtEpochMs: Long = 0L
) {
    init {
        require(!isStale || !allowsOrdering) {
            "Stale product details must not allow ordering"
        }
        require(updatedAtEpochMs >= 0L) {
            "updatedAtEpochMs must be non-negative"
        }
    }
}
