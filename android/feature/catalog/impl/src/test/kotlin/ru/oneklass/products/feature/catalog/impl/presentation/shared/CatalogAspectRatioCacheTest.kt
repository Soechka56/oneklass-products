package ru.oneklass.products.feature.catalog.impl.presentation.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CatalogAspectRatioCacheTest {
    @Test
    fun `when aspect ratio inputs vary then invalid values return null and extremes clamp`() {
        assertNull(resolveClampedAspectRatio(0f, 100f))
        assertNull(resolveClampedAspectRatio(-10f, 100f))
        assertNull(resolveClampedAspectRatio(Float.NaN, 100f))
        assertNull(resolveClampedAspectRatio(Float.POSITIVE_INFINITY, 100f))
        assertEquals(0.45f, resolveClampedAspectRatio(10f, 100f))
        assertEquals(2.4f, resolveClampedAspectRatio(500f, 100f))
        assertEquals(1.5f, resolveClampedAspectRatio(300f, 200f))
    }

    @Test
    fun `when cache exceeds capacity then least recently used entry is evicted`() {
        val cache = CatalogAspectRatioCache(maxEntries = 2)
        cache.put("url-1", 0.8f)
        cache.put("url-2", 1.2f)
        assertEquals(0.8f, cache.get("url-1"))
        cache.put("url-3", 1.6f)

        assertEquals(2, cache.size)
        assertEquals(0.8f, cache.get("url-1"))
        assertNull(cache.get("url-2"))
        assertEquals(1.6f, cache.get("url-3"))
    }
}
