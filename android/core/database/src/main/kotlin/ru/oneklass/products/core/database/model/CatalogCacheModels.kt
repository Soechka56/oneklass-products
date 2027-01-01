package ru.oneklass.products.core.database.model

import ru.oneklass.products.core.model.Money

/** Кэшированный вариант товара в конкретном канале продаж. */
data class CachedCatalogVariant(
    val variantId: String,
    val name: String,
    val price: Money?,
    val quantityAvailable: Int?
) {
    init {
        require(variantId.isNotBlank()) { "CachedCatalogVariant.variantId must not be blank" }
    }
}

/** Кэшированный товар каталога с вариантами в исходном порядке. */
data class CachedCatalogProduct(
    val productId: String,
    val name: String,
    val isAvailable: Boolean?,
    val thumbnailUrl: String?,
    val variants: List<CachedCatalogVariant>
) {
    init {
        require(productId.isNotBlank()) { "CachedCatalogProduct.productId must not be blank" }
        val uniqueVariantIds = variants.mapTo(HashSet(variants.size)) { it.variantId }
        require(uniqueVariantIds.size == variants.size) {
            "CachedCatalogProduct($productId) contains duplicate variantId"
        }
    }
}

/** Одна кэшированная страница каталога с курсорами и отметкой времени обновления. */
data class CachedCatalogPage(
    val pageIndex: Int,
    val products: List<CachedCatalogProduct>,
    val pageCursor: String?,
    val nextCursor: String?,
    val hasNextPage: Boolean,
    val totalCount: Int?,
    val updatedAtEpochMs: Long
) {
    init {
        require(pageIndex >= 0) { "CachedCatalogPage.pageIndex must be non-negative: $pageIndex" }
        require(updatedAtEpochMs >= 0L) {
            "CachedCatalogPage.updatedAtEpochMs must be non-negative: $updatedAtEpochMs"
        }
        if (totalCount != null) {
            require(totalCount >= 0) { "CachedCatalogPage.totalCount must be non-negative: $totalCount" }
        }
    }
}

/** Снимок кэшированных страниц каталога для конкретной области [scope]. */
data class CachedCatalogSnapshot(
    val scope: CatalogCacheScope,
    val pages: List<CachedCatalogPage>,
    val nextCursor: String?,
    val hasNextPage: Boolean,
    val totalCount: Int?,
    val updatedAtEpochMs: Long
) {
    /** Упорядоченный список товаров по страницам без дублирования по `productId`. */
    val products: List<CachedCatalogProduct>
        get() {
            val byId = LinkedHashMap<String, CachedCatalogProduct>()
            for (page in pages) {
                for (product in page.products) {
                    byId[product.productId] = product
                }
            }
            return byId.values.toList()
        }
}
