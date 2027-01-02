package ru.oneklass.products.feature.catalog.impl.data.mapper

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.network.client.PartialDataPolicy
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataErrorReason
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPriceSummary
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariantSelection
import ru.oneklass.products.feature.catalog.impl.data.api.SaleorCatalogQuery
import ru.oneklass.products.feature.catalog.impl.data.decodeCatalogDto

class SaleorCatalogMapperTest {
    private val defaultRequest = CatalogPageRequest(channelSlug = "default-channel")

    @Test
    fun `when pricing fields are null at any level then price stays null and ordering is forbidden`() {
        val dto = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 1,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": [
                  {
                    "node": {
                      "id": "UHJvZHVjdDox",
                      "name": "Milk",
                      "isAvailable": true,
                      "thumbnail": { "url": "https://cdn.example/milk.png" },
                      "variants": [
                        { "id": "VmFyaWFudDox", "name": "No pricing", "quantityAvailable": 5, "pricing": null },
                        { "id": "VmFyaWFudDoy", "name": "No price", "quantityAvailable": 5,
                          "pricing": { "price": null } },
                        { "id": "VmFyaWFudDoz", "name": "No gross", "quantityAvailable": 5,
                          "pricing": { "price": { "gross": null } } },
                        { "id": "VmFyaWFudDo0", "name": "No amount", "quantityAvailable": 5,
                          "pricing": { "price": { "gross": { "amount": null, "currency": "USD" } } } },
                        { "id": "VmFyaWFudDo1", "name": "No currency", "quantityAvailable": 5,
                          "pricing": { "price": { "gross": { "amount": 1.99, "currency": null } } } }
                      ]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )

        val product = SaleorCatalogMapper.mapNetworkPage(dto, defaultRequest, 1000L).result.products.single()

        assertEquals(5, product.variants.size)
        for (variant in product.variants) {
            assertNull(variant.price)
            assertFalse(variant.hasFreshPrice)
            assertFalse(variant.canOrder)
            assertNull(product.resolveVariantForCart(variant.variantId))
        }
        assertFalse(product.canOrder)
        assertEquals(CatalogPriceSummary.Unavailable, product.priceSummary)
    }

    @Test
    fun `when fractional prices arrive as json numbers then minor units decode without double loss`() {
        val usdDto = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 1,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": [
                  {
                    "node": {
                      "id": "UHJvZHVjdDoxNTI=",
                      "name": "Apple Juice",
                      "isAvailable": true,
                      "thumbnail": { "url": "https://cdn.example/juice.png" },
                      "variants": [
                        { "id": "UHJvZHVjdFZhcmlhbnQ6Mzg0", "name": "1L", "quantityAvailable": 50,
                          "pricing": { "price": { "gross": { "amount": 1.99, "currency": "USD" } } } },
                        { "id": "UHJvZHVjdFZhcmlhbnQ6Mzg1", "name": "19.99", "quantityAvailable": 5,
                          "pricing": { "price": { "gross": { "amount": 19.99, "currency": "USD" } } } },
                        { "id": "UHJvZHVjdFZhcmlhbnQ6Mzg2", "name": "0.10", "quantityAvailable": 5,
                          "pricing": { "price": { "gross": { "amount": 0.10, "currency": "USD" } } } },
                        { "id": "UHJvZHVjdFZhcmlhbnQ6Mzg3", "name": "129.90", "quantityAvailable": 5,
                          "pricing": { "price": { "gross": { "amount": 129.90, "currency": "USD" } } } }
                      ]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )
        val plnDto = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 1,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": [
                  {
                    "node": {
                      "id": "UHJvZHVjdDoxNTI=",
                      "name": "Apple Juice",
                      "isAvailable": true,
                      "thumbnail": null,
                      "variants": [
                        { "id": "UHJvZHVjdFZhcmlhbnQ6Mzg0", "name": "1L", "quantityAvailable": 50,
                          "pricing": { "price": { "gross": { "amount": 5.99, "currency": "PLN" } } } }
                      ]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )

        val usdVariants = SaleorCatalogMapper.mapNetworkPage(usdDto, defaultRequest, 1000L)
            .result.products.single().variants
        val plnVariant = SaleorCatalogMapper.mapNetworkPage(
            plnDto,
            CatalogPageRequest(channelSlug = "channel-pln"),
            1000L
        ).result.products.single().variants.single()

        assertEquals(Money.ofMinor(199L, CurrencyCode("USD"), Money.DEFAULT_SCALE), usdVariants[0].price)
        assertEquals(Money.ofMinor(1999L, CurrencyCode("USD"), Money.DEFAULT_SCALE), usdVariants[1].price)
        assertEquals(Money.ofMinor(10L, CurrencyCode("USD"), Money.DEFAULT_SCALE), usdVariants[2].price)
        assertEquals(Money.ofMinor(12990L, CurrencyCode("USD"), Money.DEFAULT_SCALE), usdVariants[3].price)
        assertEquals(Money.ofMinor(599L, CurrencyCode("PLN"), Money.DEFAULT_SCALE), plnVariant.price)
    }

    @Test
    fun `when price amount is boolean text string or negative then mapping fails with invalid price`() {
        val invalidAmounts = listOf("true", "false", "\"1.99\"", "\"free\"", "-0.01", "{}")

        for (rawAmount in invalidAmounts) {
            val dto = decodeCatalogDto(
                """
                {
                  "products": {
                    "totalCount": 1,
                    "pageInfo": { "hasNextPage": false, "endCursor": null },
                    "edges": [
                      {
                        "node": {
                          "id": "P:1",
                          "name": "Bad Price",
                          "isAvailable": true,
                          "variants": [
                            { "id": "V:1", "name": "Default", "quantityAvailable": 1,
                              "pricing": { "price": { "gross": { "amount": $rawAmount, "currency": "USD" } } } }
                          ]
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )

            val error = assertThrows(CatalogDataException::class.java) {
                SaleorCatalogMapper.mapNetworkPage(dto, defaultRequest, 1000L)
            }
            assertEquals("Expected INVALID_PRICE for $rawAmount", CatalogDataErrorReason.INVALID_PRICE, error.reason)
        }
    }

    @Test
    fun `when response mixes USD and PLN within product or across products then mapping fails`() {
        val mixedWithinProduct = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 1,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": [
                  {
                    "node": {
                      "id": "P:1",
                      "name": "Mixed Product",
                      "isAvailable": true,
                      "variants": [
                        { "id": "V:1", "name": "A", "quantityAvailable": 1,
                          "pricing": { "price": { "gross": { "amount": 1.99, "currency": "USD" } } } },
                        { "id": "V:2", "name": "B", "quantityAvailable": 1,
                          "pricing": { "price": { "gross": { "amount": 5.99, "currency": "PLN" } } } }
                      ]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )
        val mixedAcrossProducts = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 2,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": [
                  {
                    "node": {
                      "id": "P:1",
                      "name": "USD Product",
                      "isAvailable": true,
                      "variants": [
                        { "id": "V:1", "name": "A", "quantityAvailable": 1,
                          "pricing": { "price": { "gross": { "amount": 1.99, "currency": "USD" } } } }
                      ]
                    }
                  },
                  {
                    "node": {
                      "id": "P:2",
                      "name": "PLN Product",
                      "isAvailable": true,
                      "variants": [
                        { "id": "V:2", "name": "B", "quantityAvailable": 1,
                          "pricing": { "price": { "gross": { "amount": 5.99, "currency": "PLN" } } } }
                      ]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )

        val productError = assertThrows(CatalogDataException::class.java) {
            SaleorCatalogMapper.mapNetworkPage(mixedWithinProduct, defaultRequest, 1000L)
        }
        val pageError = assertThrows(CatalogDataException::class.java) {
            SaleorCatalogMapper.mapNetworkPage(mixedAcrossProducts, defaultRequest, 1000L)
        }

        assertEquals(CatalogDataErrorReason.MIXED_CURRENCY, productError.reason)
        assertEquals(CatalogDataErrorReason.MIXED_CURRENCY, pageError.reason)
    }

    @Test
    fun `when product has multiple variants then explicit choice is required and prices stay bound to variants`() {
        val dto = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 1,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": [
                  {
                    "node": {
                      "id": "P:coffee",
                      "name": "Arabica Coffee",
                      "isAvailable": true,
                      "variants": [
                        { "id": "V:250g", "name": "250g", "quantityAvailable": 10,
                          "pricing": { "price": { "gross": { "amount": 4.50, "currency": "USD" } } } },
                        { "id": "V:1kg", "name": "1kg", "quantityAvailable": 3,
                          "pricing": { "price": { "gross": { "amount": 15.90, "currency": "USD" } } } },
                        { "id": "V:unpriced", "name": "Gift Box", "quantityAvailable": 2,
                          "pricing": null }
                      ]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )

        val product = SaleorCatalogMapper.mapNetworkPage(dto, defaultRequest, 1000L).result.products.single()

        val selection = product.variantSelection
        assertTrue(selection is CatalogVariantSelection.RequiresExplicitChoice)
        val explicitChoice = selection as CatalogVariantSelection.RequiresExplicitChoice
        assertEquals(listOf("V:250g", "V:1kg", "V:unpriced"), explicitChoice.variants.map { it.variantId })
        assertNull(product.resolveVariantForCart(selectedVariantId = null))
        assertEquals(Money.ofMinor(450L, CurrencyCode("USD")), product.priceForVariant("V:250g"))
        assertEquals(Money.ofMinor(1590L, CurrencyCode("USD")), product.priceForVariant("V:1kg"))
        assertNull(product.priceForVariant("V:unpriced"))
        assertNull(product.priceForVariant("V:unknown"))
        assertEquals(
            CatalogPriceSummary.Range(
                minPrice = Money.ofMinor(450L, CurrencyCode("USD")),
                maxPrice = Money.ofMinor(1590L, CurrencyCode("USD"))
            ),
            product.priceSummary
        )
        val chosen = product.resolveVariantForCart(selectedVariantId = "V:1kg")
        assertEquals("V:1kg", chosen?.variantId)
        assertEquals(Money.ofMinor(1590L, CurrencyCode("USD")), chosen?.price)
        assertNull(product.resolveVariantForCart(selectedVariantId = "V:unpriced"))
    }

    @Test
    fun `when product has single variant or null variants then selection returns single or unavailable`() {
        val dto = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 2,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": [
                  {
                    "node": {
                      "id": "P:single",
                      "name": "Apple Juice",
                      "isAvailable": true,
                      "variants": [
                        { "id": "V:single", "name": "", "quantityAvailable": 50,
                          "pricing": { "price": { "gross": { "amount": 1.99, "currency": "USD" } } } }
                      ]
                    }
                  },
                  {
                    "node": {
                      "id": "P:empty",
                      "name": "No Variants",
                      "isAvailable": true,
                      "variants": null
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )

        val products = SaleorCatalogMapper.mapNetworkPage(dto, defaultRequest, 1000L).result.products

        assertTrue(products[0].variantSelection is CatalogVariantSelection.Single)
        assertEquals("V:single", products[0].resolveVariantForCart()?.variantId)
        assertEquals(
            CatalogPriceSummary.Exact("V:single", Money.ofMinor(199L, CurrencyCode("USD"))),
            products[0].priceSummary
        )
        assertEquals(CatalogVariantSelection.Unavailable, products[1].variantSelection)
        assertEquals(CatalogPriceSummary.Unavailable, products[1].priceSummary)
        assertNull(products[1].resolveVariantForCart())
        assertFalse(products[1].canOrder)
    }

    @Test
    fun `when thumbnail is null or blank then thumbnailUrl is null without affecting availability`() {
        val dto = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 2,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": [
                  {
                    "node": {
                      "id": "P:no-thumb",
                      "name": "Bread",
                      "isAvailable": true,
                      "thumbnail": { "url": "   " },
                      "variants": [
                        { "id": "V:1", "name": "Loaf", "quantityAvailable": 4,
                          "pricing": { "price": { "gross": { "amount": 2.00, "currency": "USD" } } } }
                      ]
                    }
                  },
                  {
                    "node": {
                      "id": "P:has-thumb-unavail",
                      "name": "Seasonal Berry",
                      "isAvailable": false,
                      "thumbnail": { "url": "https://cdn.example/berry.jpg" },
                      "variants": [
                        { "id": "V:2", "name": "Pack", "quantityAvailable": 4,
                          "pricing": { "price": { "gross": { "amount": 3.00, "currency": "USD" } } } }
                      ]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )

        val products = SaleorCatalogMapper.mapNetworkPage(dto, defaultRequest, 1000L).result.products

        assertNull(products[0].thumbnailUrl)
        assertEquals(CatalogAvailability.AVAILABLE, products[0].availability)
        assertTrue(products[0].canOrder)

        assertEquals("https://cdn.example/berry.jpg", products[1].thumbnailUrl)
        assertEquals(CatalogAvailability.UNAVAILABLE, products[1].availability)
        assertFalse(products[1].canOrder)
        assertNull(products[1].resolveVariantForCart())
    }

    @Test
    fun `when availability and stock are null then states stay unknown and distinct from zero`() {
        val dto = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 1,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": [
                  {
                    "node": {
                      "id": "P:unknown",
                      "name": "Farm Cheese",
                      "isAvailable": null,
                      "thumbnail": null,
                      "variants": [
                        { "id": "V:unknown-stock", "name": "Untracked", "quantityAvailable": null,
                          "pricing": { "price": { "gross": { "amount": 6.50, "currency": "USD" } } } },
                        { "id": "V:zero-stock", "name": "Sold Out", "quantityAvailable": 0,
                          "pricing": { "price": { "gross": { "amount": 6.50, "currency": "USD" } } } },
                        { "id": "V:in-stock", "name": "Fresh", "quantityAvailable": 12,
                          "pricing": { "price": { "gross": { "amount": 6.50, "currency": "USD" } } } }
                      ]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )

        val product = SaleorCatalogMapper.mapNetworkPage(dto, defaultRequest, 1000L).result.products.single()

        assertEquals(CatalogAvailability.UNKNOWN, product.availability)
        assertFalse(product.canOrder)
        assertNull(product.resolveVariantForCart("V:in-stock"))

        assertEquals(CatalogStockState.Unknown, product.variants[0].stockState)
        assertNull(product.variants[0].quantityAvailable)
        assertEquals(CatalogStockState.OutOfStock, product.variants[1].stockState)
        assertEquals(0, product.variants[1].quantityAvailable)
        assertFalse(product.variants[1].canOrder)
        assertEquals(CatalogStockState.InStock(12), product.variants[2].stockState)
        assertEquals(12, product.variants[2].quantityAvailable)
    }

    @Test
    fun `when edges are empty with zero totalCount then valid empty page is returned`() {
        val dto = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 0,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": []
              }
            }
            """.trimIndent()
        )

        val mapped = SaleorCatalogMapper.mapNetworkPage(dto, defaultRequest, 2500L)

        assertTrue(mapped.result.products.isEmpty())
        assertEquals(0, mapped.result.totalCount)
        assertFalse(mapped.result.hasNextPage)
        assertNull(mapped.result.nextCursor)
        assertFalse(mapped.result.isStale)
        assertTrue(mapped.result.allowsOrdering)
        assertNull(mapped.currency)
    }

    @Test
    fun `when products is null or cursor contract is violated then mapping fails`() {
        val nullProducts = decodeCatalogDto("""{ "products": null }""")
        val missingCursor = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 10,
                "pageInfo": { "hasNextPage": true, "endCursor": null },
                "edges": []
              }
            }
            """.trimIndent()
        )
        val cursorLoop = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 10,
                "pageInfo": { "hasNextPage": true, "endCursor": "cursor-1" },
                "edges": []
              }
            }
            """.trimIndent()
        )

        assertEquals(
            CatalogDataErrorReason.MISSING_PRODUCTS,
            assertThrows(CatalogDataException::class.java) {
                SaleorCatalogMapper.mapNetworkPage(nullProducts, defaultRequest, 1000L)
            }.reason
        )
        assertEquals(
            CatalogDataErrorReason.MISSING_CURSOR,
            assertThrows(CatalogDataException::class.java) {
                SaleorCatalogMapper.mapNetworkPage(missingCursor, defaultRequest, 1000L)
            }.reason
        )
        assertEquals(
            CatalogDataErrorReason.CURSOR_LOOP,
            assertThrows(CatalogDataException::class.java) {
                SaleorCatalogMapper.mapNetworkPage(
                    cursorLoop,
                    CatalogPageRequest(channelSlug = "default-channel", pageIndex = 1, afterCursor = "cursor-1"),
                    1000L
                )
            }.reason
        )
    }

    @Test
    fun `when variantId collides with productId or duplicates appear then mapping fails`() {
        val collision = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 1,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": [
                  {
                    "node": {
                      "id": "SAME_ID",
                      "name": "Item",
                      "isAvailable": true,
                      "variants": [
                        { "id": "SAME_ID", "name": "V", "quantityAvailable": 1, "pricing": null }
                      ]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )
        val duplicateVariant = decodeCatalogDto(
            """
            {
              "products": {
                "totalCount": 1,
                "pageInfo": { "hasNextPage": false, "endCursor": null },
                "edges": [
                  {
                    "node": {
                      "id": "P:1",
                      "name": "Item",
                      "isAvailable": true,
                      "variants": [
                        { "id": "V:dup", "name": "A", "quantityAvailable": 1, "pricing": null },
                        { "id": "V:dup", "name": "B", "quantityAvailable": 2, "pricing": null }
                      ]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )

        assertEquals(
            CatalogDataErrorReason.ID_COLLISION,
            assertThrows(CatalogDataException::class.java) {
                SaleorCatalogMapper.mapNetworkPage(collision, defaultRequest, 1000L)
            }.reason
        )
        assertEquals(
            CatalogDataErrorReason.DUPLICATE_ID,
            assertThrows(CatalogDataException::class.java) {
                SaleorCatalogMapper.mapNetworkPage(duplicateVariant, defaultRequest, 1000L)
            }.reason
        )
    }

    @Test
    fun `when product variants mix money scales in same currency then domain invariant rejects it`() {
        assertThrows(IllegalArgumentException::class.java) {
            CatalogProduct(
                productId = "P:scale",
                name = "Mixed Scale",
                availability = CatalogAvailability.AVAILABLE,
                thumbnailUrl = null,
                variants = listOf(
                    CatalogVariant(
                        variantId = "V:1",
                        name = "Scale 2",
                        price = Money.ofMinor(10000L, CurrencyCode.RUB, scale = 2),
                        stockState = CatalogStockState.InStock(1)
                    ),
                    CatalogVariant(
                        variantId = "V:2",
                        name = "Scale 0",
                        price = Money.ofMinor(100L, CurrencyCode.RUB, scale = 0),
                        stockState = CatalogStockState.InStock(1)
                    )
                )
            )
        }
    }

    @Test
    fun `when query operation is built then auth is disabled and cursor is preserved verbatim`() {
        val rawCursor = " WyJhcHBsZSJd== "
        val request = CatalogPageRequest(
            channelSlug = "default-channel",
            query = "  Apple Juice  ",
            pageIndex = 1,
            pageSize = 15,
            afterCursor = rawCursor
        )

        val operation = SaleorCatalogQuery.createOperation(request)

        assertFalse(operation.requiresAuth)
        assertFalse(operation.isMutation)
        assertEquals(PartialDataPolicy.REJECT, operation.partialDataPolicy)
        assertEquals("default-channel", operation.variables["channel"]?.jsonPrimitive?.content)
        assertEquals("15", operation.variables["first"]?.jsonPrimitive?.content)
        assertEquals(rawCursor, operation.variables["after"]?.jsonPrimitive?.content)
        assertEquals("Apple Juice", operation.variables["search"]?.jsonPrimitive?.content)
        assertNull(operation.variables["filter"])
    }
}
