package ru.oneklass.products.feature.catalog.impl.data.mapper

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import ru.oneklass.products.core.network.client.PartialDataPolicy
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogCategoryInfo
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.impl.data.api.SaleorCatalogCategoriesQuery
import ru.oneklass.products.feature.catalog.impl.data.api.SaleorCatalogQuery
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorCatalogCategoriesDataDto

class SaleorCatalogCategoriesMapperTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `when categoryId is set then query adds filter categories variable and omits it when null`() {
        val unfiltered = SaleorCatalogQuery.createOperation(CatalogPageRequest(channelSlug = "default-channel"))
        assertNull(unfiltered.variables["filter"])

        val filtered = SaleorCatalogQuery.createOperation(
            CatalogPageRequest(
                channelSlug = "default-channel",
                categoryId = "Q2F0ZWdvcnk6Nw=="
            )
        )
        val filterCategories = filtered.variables["filter"]?.jsonObject?.get("categories")?.jsonArray
        assertEquals(listOf("Q2F0ZWdvcnk6Nw=="), filterCategories?.map { it.jsonPrimitive.content })
    }

    @Test
    fun `when categories query builds and maps response then empty and duplicate entries are filtered`() {
        val categoriesOp = SaleorCatalogCategoriesQuery.createOperation("default-channel")
        assertFalse(categoriesOp.requiresAuth)
        assertFalse(categoriesOp.isMutation)
        assertEquals(PartialDataPolicy.REJECT, categoriesOp.partialDataPolicy)
        assertEquals("default-channel", categoriesOp.variables["channel"]?.jsonPrimitive?.content)

        val dto = json.decodeFromString(
            SaleorCatalogCategoriesDataDto.serializer(),
            """
            {
              "categories": {
                "edges": [
                  { "node": { "id": "cat-1", "name": "Groceries", "products": { "totalCount": 5 } } },
                  { "node": { "id": "cat-empty", "name": "Empty", "products": { "totalCount": 0 } } },
                  { "node": { "id": "cat-null", "name": "NoCount", "products": null } },
                  { "node": { "id": "cat-1", "name": "Groceries Dup", "products": { "totalCount": 3 } } },
                  { "node": { "id": "cat-2", "name": "Beverages", "products": { "totalCount": 2 } } }
                ]
              }
            }
            """.trimIndent()
        )
        assertEquals(
            listOf(CatalogCategoryInfo("cat-1", "Groceries"), CatalogCategoryInfo("cat-2", "Beverages")),
            SaleorCatalogMapper.mapCategories(dto)
        )
    }
}
