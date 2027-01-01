package ru.oneklass.products.feature.catalog.impl.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogBrowseIntent
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogBrowseUiState
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogProductTile
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogScreen
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogTileUiModel
import ru.oneklass.products.feature.catalog.impl.presentation.product.ProductDetailsIntent
import ru.oneklass.products.feature.catalog.impl.presentation.product.ProductDetailsScreen
import ru.oneklass.products.feature.catalog.impl.presentation.product.ProductDetailsUiState
import ru.oneklass.products.feature.catalog.impl.presentation.product.TAG_PRODUCT_SINGLE_COLUMN

class CatalogUiInstrumentedTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun pendingZeroQuantityTileDoesNotShowOutOfStockAndBlocksClicks() {
        val intents = mutableListOf<CatalogBrowseIntent>()
        val product = sampleSingleProduct()

        composeRule.setContent {
            OneKlassTheme(dark = false) {
                CatalogProductTile(
                    item = CatalogTileUiModel(product = product, unit = "1 л"),
                    allowsOrdering = true,
                    isStale = false,
                    cartQuantitiesByVariantId = emptyMap(),
                    pendingVariantIds = setOf("A"),
                    onIntent = { intents += it }
                )
            }
        }

        composeRule.onNodeWithText("Нет в наличии").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Обновляем количество товара Молоко")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .performClick()

        assertEquals(emptyList<CatalogBrowseIntent>(), intents)
    }

    @Test
    fun pendingZeroQuantityProductDetailsDockDoesNotShowOutOfStockAndBlocksClicks() {
        val intents = mutableListOf<ProductDetailsIntent>()
        val product = sampleSingleProduct()

        composeRule.setContent {
            OneKlassTheme(dark = false) {
                ProductDetailsScreen(
                    state = ProductDetailsUiState.Content(
                        product = product,
                        quantitiesByVariantId = emptyMap(),
                        pendingVariantIds = setOf("A")
                    ),
                    onIntent = { intents += it }
                )
            }
        }

        composeRule.onNodeWithText("Нет в наличии").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Обновляем…")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .performClick()

        assertEquals(emptyList<ProductDetailsIntent>(), intents)
    }

    @Test
    fun wideSingleColumnProductDetailsRespects560DpMaxWidth() {
        val product = sampleSingleProduct()

        composeRule.setContent {
            OneKlassTheme(dark = false) {
                Box(modifier = Modifier.width(840.dp)) {
                    ProductDetailsScreen(
                        state = ProductDetailsUiState.Content(product = product),
                        onIntent = {}
                    )
                }
            }
        }

        val bounds = composeRule.onNodeWithTag(TAG_PRODUCT_SINGLE_COLUMN)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("Expected <= 560.dp, got ${bounds.width}", bounds.width <= 560.dp)
    }

    @Test
    fun freshOrderingDisabledProductDoesNotShowStaleBanner() {
        val product = sampleSingleProduct()

        composeRule.setContent {
            OneKlassTheme(dark = false) {
                ProductDetailsScreen(
                    state = ProductDetailsUiState.Content(
                        product = product,
                        isStale = false,
                        allowsOrdering = false
                    ),
                    onIntent = {}
                )
            }
        }

        composeRule.onNodeWithText("Данные устарели", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Оформление заказа сейчас недоступно", substring = true).assertIsDisplayed()
    }

    @Test
    fun staleCatalogDoesNotAutoDispatchLoadNextPage() {
        val intents = mutableListOf<CatalogBrowseIntent>()
        val items = (1..3).map { index ->
            CatalogTileUiModel(
                product = sampleSingleProduct(productId = "P$index", variantId = "V$index")
            )
        }

        composeRule.setContent {
            OneKlassTheme(dark = false) {
                CatalogScreen(
                    state = CatalogBrowseUiState(
                        items = items,
                        hasNextPage = true,
                        isStale = true,
                        allowsOrdering = false
                    ),
                    onIntent = { intents += it }
                )
            }
        }

        composeRule.waitForIdle()
        assertEquals(0, intents.count { it is CatalogBrowseIntent.LoadNextPage })
    }

    private fun sampleSingleProduct(productId: String = "P", variantId: String = "A"): CatalogProduct = CatalogProduct(
        productId = productId,
        name = "Молоко",
        availability = CatalogAvailability.AVAILABLE,
        thumbnailUrl = null,
        variants = listOf(
            CatalogVariant(
                variantId = variantId,
                name = "1 л",
                price = Money.ofMinor(8950L, CurrencyCode.RUB),
                stockState = CatalogStockState.InStock(5)
            )
        )
    )
}
