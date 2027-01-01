package ru.oneklass.products.feature.catalog.api.navigation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.serialization.NavBackStackSerializer
import androidx.navigation3.runtime.serialization.NavKeySerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CatalogNavKeyTest {
    @Test
    fun `when navigation restores then it preserves catalog root and opaque product ID`() {
        val key = CatalogNavKey.Product("UHJvZHVjdDoxMjM=/+")
        val stack = NavBackStack<NavKey>(CatalogNavKey.Root, key)
        val serializer = NavBackStackSerializer(NavKeySerializer<NavKey>())

        val saved = Json.encodeToString(serializer, stack)
        val restored = Json.decodeFromString(serializer, saved)

        assertEquals(listOf(CatalogNavKey.Root, key), restored.toList())
    }

    @Test
    fun `when product ID is blank then construction and restoration reject it`() {
        assertThrows(IllegalArgumentException::class.java) {
            CatalogNavKey.Product(" ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            Json.decodeFromString<CatalogNavKey.Product>("""{"productId":""}""")
        }
    }
}
