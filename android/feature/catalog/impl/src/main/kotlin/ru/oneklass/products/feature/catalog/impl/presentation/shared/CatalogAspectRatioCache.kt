package ru.oneklass.products.feature.catalog.impl.presentation.shared

private const val MIN_ASPECT_RATIO = 0.45f
private const val MAX_ASPECT_RATIO = 2.4f
private const val DEFAULT_MAX_CACHE_ENTRIES = 200
private const val LRU_LOAD_FACTOR = 0.75f
internal const val DEFAULT_MEDIA_ASPECT_RATIO = 4f / 3f

internal fun resolveClampedAspectRatio(widthPx: Float, heightPx: Float): Float? {
    if (!widthPx.isPositiveFinite() || !heightPx.isPositiveFinite()) return null
    return (widthPx / heightPx).coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
}

private fun Float.isPositiveFinite(): Boolean = isFinite() && this > 0f

internal class CatalogAspectRatioCache(private val maxEntries: Int = DEFAULT_MAX_CACHE_ENTRIES) {
    init {
        require(maxEntries > 0) { "CatalogAspectRatioCache.maxEntries must be positive: $maxEntries" }
    }

    private val entries = object : LinkedHashMap<String, Float>(maxEntries, LRU_LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Float>?): Boolean = size > maxEntries
    }

    fun get(url: String): Float? = entries[url]

    fun put(url: String, ratio: Float) {
        if (url.isBlank() || !ratio.isPositiveFinite()) return
        entries[url] = ratio.coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
    }

    val size: Int
        get() = entries.size
}
