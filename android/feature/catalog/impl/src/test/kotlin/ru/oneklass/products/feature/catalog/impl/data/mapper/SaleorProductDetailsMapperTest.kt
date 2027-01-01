package ru.oneklass.products.feature.catalog.impl.data.mapper

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorProductDetailsNodeDto

class SaleorProductDetailsMapperTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `when Saleor product has EditorJS description media and variants then details map accurately`() {
        val raw = """
            {
              "id": "UHJvZHVjdDoxNTI=",
              "name": "Apple Juice",
              "description": "{\"blocks\":[{\"type\":\"paragraph\",\"data\":{\"text\":\"<b>Fell straight</b> from the tree.\"}}]}",
              "isAvailable": true,
              "category": { "id": "Q2F0OjE=", "name": "Juices" },
              "thumbnail": { "url": "https://cdn.example.test/thumb.jpg" },
              "media": [{ "url": "https://cdn.example.test/full.jpg", "alt": "", "type": "IMAGE" }],
              "variants": [
                {
                  "id": "UHJvZHVjdFZhcmlhbnQ6Mzg0",
                  "name": "1L",
                  "sku": "AJ-1L",
                  "quantityAvailable": 50,
                  "pricing": { "price": { "gross": { "amount": 1.99, "currency": "USD" } } }
                }
              ]
            }
        """.trimIndent()
        val dto = json.decodeFromString(SaleorProductDetailsNodeDto.serializer(), raw)

        val details = SaleorProductDetailsMapper.mapProductDetails(dto, "default-channel", updatedAtEpochMs = 42L)

        assertEquals("Apple Juice", details.product.name)
        assertEquals(CatalogAvailability.AVAILABLE, details.product.availability)
        assertEquals("Fell straight from the tree.", details.description)
        assertEquals("Juices", details.categoryName)
        assertEquals("AJ-1L", details.sku)
        assertEquals(listOf("https://cdn.example.test/full.jpg"), details.imageUrls)
        val variant = details.product.variants.single()
        assertEquals(Money.ofMinor(199L, CurrencyCode("USD")), variant.price)
        assertEquals(CatalogStockState.InStock(50), variant.stockState)
        assertTrue(details.allowsOrdering)
    }
}
