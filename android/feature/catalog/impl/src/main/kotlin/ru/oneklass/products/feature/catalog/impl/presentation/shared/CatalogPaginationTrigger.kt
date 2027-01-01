package ru.oneklass.products.feature.catalog.impl.presentation.shared

internal const val DEFAULT_CATALOG_PREFETCH_THRESHOLD = 4

internal data class CatalogPaginationSignal(
    val hasNextPage: Boolean,
    val isLoadingInitial: Boolean,
    val isRefreshing: Boolean,
    val isLoadingNextPage: Boolean,
    val isStale: Boolean,
    val hasNextPageError: Boolean,
    val productIds: List<String>,
    val visibleKeys: Collection<Any>,
    val prefetchThreshold: Int = DEFAULT_CATALOG_PREFETCH_THRESHOLD
)

internal fun shouldRequestNextCatalogPage(signal: CatalogPaginationSignal): Boolean {
    val canLoad = signal.hasNextPage &&
        !signal.isLoadingInitial &&
        !signal.isRefreshing &&
        !signal.isLoadingNextPage &&
        !signal.isStale &&
        !signal.hasNextPageError &&
        signal.productIds.isNotEmpty() &&
        signal.visibleKeys.isNotEmpty()
    if (!canLoad) return false

    // Сопоставляем только видимые ключи товаров, игнорируя индексы заголовков, баннеров и футера.
    val visibleKeySet = if (signal.visibleKeys is Set<*>) signal.visibleKeys else signal.visibleKeys.toHashSet()
    var maxVisibleProductIndex = -1
    for (index in signal.productIds.indices) {
        if (signal.productIds[index] in visibleKeySet) {
            maxVisibleProductIndex = index
        }
    }
    val thresholdIndex = (signal.productIds.size - signal.prefetchThreshold).coerceAtLeast(0)
    return maxVisibleProductIndex >= thresholdIndex
}
