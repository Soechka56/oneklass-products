package ru.oneklass.products.feature.catalog.impl.presentation.browse

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.impl.R
import ru.oneklass.products.feature.catalog.impl.domain.CatalogAvailability
import ru.oneklass.products.feature.catalog.impl.domain.CatalogProduct
import ru.oneklass.products.feature.catalog.impl.domain.CatalogStockState
import ru.oneklass.products.feature.catalog.impl.domain.CatalogVariant

private object CatalogPreviewFixtures {
    const val BOTTLE_ASPECT_RATIO = 120f / 260f
    const val PACK_ASPECT_RATIO = 240f / 110f
    const val MULTI_ASPECT_RATIO = 1.2f
    const val PREVIEW_TILE_WIDTH_DP = 180
    const val PREVIEW_TILE_PADDING_DP = 8
    const val BOTTLE_STOCK = 12
    const val PACK_STOCK = 8
    const val MULTI_STOCK_SMALL = 5
    const val MULTI_STOCK_LARGE = 3
    const val ITEM_COUNT = 15
    const val BASE_PRICE_MINOR = 199L
    const val PRICE_STEP_MINOR = 50L
    const val ITEM_STOCK = 10
    const val MULTI_PRICE_LARGE_MINOR = 349L
    const val PACK_PRICE_MINOR = 599L
    const val OOS_PRICE_MINOR = 2539L
    const val BOTTLE_CART_QTY = 2
    val usd = CurrencyCode("USD")
    val pln = CurrencyCode("PLN")

    val categories = listOf(
        CatalogCategory(id = "cat-dairy", name = "Молочное"),
        CatalogCategory(id = "cat-bakery", name = "Выпечка"),
        CatalogCategory(id = "cat-drinks", name = "Напитки"),
        CatalogCategory(id = "cat-long", name = "Кондитерские изделия и десерты")
    )

    val bottleProduct = CatalogTileUiModel(
        product = CatalogProduct(
            productId = "p-bottle",
            name = "Квас классический натурального брожения",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant(
                    variantId = "v-bottle",
                    name = "1 л",
                    price = Money.ofMinor(BASE_PRICE_MINOR, usd),
                    stockState = CatalogStockState.InStock(BOTTLE_STOCK)
                )
            )
        ),
        unit = "1 л",
        imageAspectRatio = BOTTLE_ASPECT_RATIO
    )

    val packProduct = CatalogTileUiModel(
        product = CatalogProduct(
            productId = "p-pack",
            name = "Батон нарезной в семейной упаковке",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant(
                    variantId = "v-pack",
                    name = "400 г",
                    price = Money.ofMinor(PACK_PRICE_MINOR, pln),
                    stockState = CatalogStockState.InStock(PACK_STOCK)
                )
            )
        ),
        unit = "400 г",
        isFinalPrice = true,
        imageAspectRatio = PACK_ASPECT_RATIO
    )

    val noPhotoMissingPrice = CatalogTileUiModel(
        product = CatalogProduct(
            productId = "p-no-price",
            name = "Кефир фермерский густой с очень длинным названием для проверки переноса строк на узком экране",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant(
                    variantId = "v-no-price",
                    name = "900 мл",
                    price = null,
                    stockState = CatalogStockState.Unknown,
                    hasFreshPrice = false
                )
            )
        ),
        unit = "900 мл"
    )

    val multiVariantProduct = CatalogTileUiModel(
        product = CatalogProduct(
            productId = "p-multi",
            name = "Шоколад молочный классический",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant(
                    variantId = "v-multi-1",
                    name = "90 г",
                    price = Money.ofMinor(BASE_PRICE_MINOR, usd),
                    stockState = CatalogStockState.InStock(MULTI_STOCK_SMALL)
                ),
                CatalogVariant(
                    variantId = "v-multi-2",
                    name = "180 г",
                    price = Money.ofMinor(MULTI_PRICE_LARGE_MINOR, usd),
                    stockState = CatalogStockState.InStock(MULTI_STOCK_LARGE)
                )
            )
        ),
        unit = "90 / 180 г",
        imageAspectRatio = MULTI_ASPECT_RATIO
    )

    val outOfStockProduct = CatalogTileUiModel(
        product = CatalogProduct(
            productId = "p-oos",
            name = "Масло сливочное крестьянское 72,5%",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant(
                    variantId = "v-oos",
                    name = "180 г",
                    price = Money.ofMinor(OOS_PRICE_MINOR, CurrencyCode.RUB),
                    stockState = CatalogStockState.OutOfStock
                )
            )
        ),
        unit = "180 г"
    )

    val sampleCatalogState = CatalogBrowseUiState(
        items = listOf(
            bottleProduct,
            packProduct,
            multiVariantProduct,
            noPhotoMissingPrice,
            outOfStockProduct
        ),
        storeName = "1К · ул. Баумана, 12",
        fulfillmentType = FulfillmentType.PICKUP,
        canChangeFulfillment = true,
        canSelectStore = true,
        categories = categories,
        cartQuantitiesByVariantId = mapOf("v-bottle" to BOTTLE_CART_QTY, "v-oos" to 1),
        pendingVariantIds = setOf("v-pack"),
        hasNextPage = true
    )

    val fifteenItems: List<CatalogTileUiModel> = List(ITEM_COUNT) { index ->
        val template = when (index % 3) {
            0 -> bottleProduct
            1 -> packProduct
            else -> noPhotoMissingPrice
        }
        val productId = "p-item-$index"
        val variantId = "v-item-$index"
        val price = if (index % 3 == 2) null else Money.ofMinor(BASE_PRICE_MINOR + index * PRICE_STEP_MINOR, usd)
        template.copy(
            product = template.product.copy(
                productId = productId,
                name = "${index + 1}. ${template.product.name}",
                variants = listOf(
                    CatalogVariant(
                        variantId = variantId,
                        name = "1 шт",
                        price = price,
                        stockState = CatalogStockState.InStock(ITEM_STOCK),
                        hasFreshPrice = price != null
                    )
                )
            )
        )
    }

    val longTextState = sampleCatalogState.copy(
        storeName = "1К · Гипермаркет на проспекте Победы, корпус 2, вход со стороны парковки",
        query = "фермерский кефир густой",
        selectedCategoryId = "cat-long",
        items = listOf(
            noPhotoMissingPrice,
            bottleProduct.copy(unit = "1,5 л бутылка стекло"),
            packProduct.copy(isAdultOnly = true)
        )
    )
}

@Composable
private fun previewPainters(items: List<CatalogTileUiModel>): Map<String, Painter> {
    val bottlePainter = painterResource(R.drawable.browse_preview_bottle)
    val packPainter = painterResource(R.drawable.browse_preview_pack)
    return buildMap {
        items.forEach { tile ->
            val id = tile.product.productId
            when {
                id.contains("bottle") || tile.imageAspectRatio == CatalogPreviewFixtures.BOTTLE_ASPECT_RATIO -> {
                    put(id, bottlePainter)
                }
                id.contains("pack") || tile.imageAspectRatio == CatalogPreviewFixtures.PACK_ASPECT_RATIO -> {
                    put(id, packPainter)
                }
            }
        }
    }
}

@Preview(name = "Catalog Light 390", widthDp = 390, heightDp = 760)
@Composable
private fun CatalogLightPreview() {
    val state = CatalogPreviewFixtures.sampleCatalogState
    OneKlassTheme(dark = false) {
        CatalogScreenContent(
            state = state,
            onIntent = {},
            previewPaintersByProductId = previewPainters(state.items)
        )
    }
}

@Preview(name = "Catalog Dark 390", widthDp = 390, heightDp = 760, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CatalogDarkPreview() {
    val state = CatalogPreviewFixtures.sampleCatalogState
    OneKlassTheme(dark = true) {
        CatalogScreenContent(
            state = state,
            onIntent = {},
            previewPaintersByProductId = previewPainters(state.items)
        )
    }
}

@Preview(name = "Catalog Compact 320 Font 1.5x", widthDp = 320, heightDp = 760, fontScale = 1.5f)
@Composable
private fun CatalogLongTextPreview() {
    val state = CatalogPreviewFixtures.longTextState
    OneKlassTheme(dark = false) {
        CatalogScreenContent(
            state = state,
            onIntent = {},
            previewPaintersByProductId = previewPainters(state.items)
        )
    }
}

@Preview(name = "Catalog Boundary 599", widthDp = 599, heightDp = 640)
@Composable
private fun CatalogWidth599Preview() {
    val state = CatalogPreviewFixtures.sampleCatalogState.copy(items = CatalogPreviewFixtures.fifteenItems)
    OneKlassTheme(dark = false) {
        CatalogScreenContent(
            state = state,
            onIntent = {},
            previewPaintersByProductId = previewPainters(state.items)
        )
    }
}

@Preview(name = "Catalog Wide 600", widthDp = 600, heightDp = 640)
@Composable
private fun CatalogWidth600Preview() {
    val state = CatalogPreviewFixtures.sampleCatalogState.copy(items = CatalogPreviewFixtures.fifteenItems)
    OneKlassTheme(dark = false) {
        CatalogScreenContent(
            state = state,
            onIntent = {},
            previewPaintersByProductId = previewPainters(state.items)
        )
    }
}

@Preview(name = "Catalog Stale & Pagination Error", widthDp = 390, heightDp = 760)
@Composable
private fun CatalogStaleAndNextPageErrorPreview() {
    val state = CatalogPreviewFixtures.sampleCatalogState.copy(
        isStale = true,
        allowsOrdering = false,
        staleUpdatedLabel = "14:20",
        nextPageError = CatalogBrowseErrorKind.NETWORK,
        pendingVariantIds = emptySet()
    )
    OneKlassTheme(dark = false) {
        CatalogScreenContent(
            state = state,
            onIntent = {},
            previewPaintersByProductId = previewPainters(state.items)
        )
    }
}

@Preview(name = "Catalog Loading", widthDp = 390, heightDp = 640)
@Composable
private fun CatalogLoadingPreview() {
    OneKlassTheme(dark = false) {
        CatalogScreenContent(
            state = CatalogBrowseUiState(isLoadingInitial = true),
            onIntent = {}
        )
    }
}

@Preview(name = "Catalog Empty Search", widthDp = 390, heightDp = 540)
@Composable
private fun CatalogEmptySearchPreview() {
    OneKlassTheme(dark = false) {
        CatalogScreenContent(
            state = CatalogBrowseUiState(query = "манго", categories = CatalogPreviewFixtures.categories),
            onIntent = {}
        )
    }
}

@Preview(name = "Catalog Error", widthDp = 390, heightDp = 540)
@Composable
private fun CatalogErrorPreview() {
    OneKlassTheme(dark = false) {
        CatalogScreenContent(
            state = CatalogBrowseUiState(initialError = CatalogBrowseErrorKind.NETWORK),
            onIntent = {}
        )
    }
}

@Preview(name = "Catalog Tile Bottle Light")
@Composable
private fun CatalogTileLightPreview() {
    val item = CatalogPreviewFixtures.bottleProduct
    OneKlassTheme(dark = false) {
        Box(
            modifier = Modifier
                .width(CatalogPreviewFixtures.PREVIEW_TILE_WIDTH_DP.dp)
                .padding(CatalogPreviewFixtures.PREVIEW_TILE_PADDING_DP.dp)
        ) {
            CatalogProductTileContent(
                item = item,
                actionState = resolveTileActionState(
                    product = item.product,
                    allowsOrdering = true,
                    isStale = false,
                    cartQuantitiesByVariantId = mapOf("v-bottle" to CatalogPreviewFixtures.BOTTLE_CART_QTY),
                    pendingVariantIds = emptySet()
                ),
                onIntent = {},
                previewPainter = painterResource(R.drawable.browse_preview_bottle)
            )
        }
    }
}

@Preview(name = "Catalog Tile Pack Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CatalogTileDarkPreview() {
    val item = CatalogPreviewFixtures.packProduct
    OneKlassTheme(dark = true) {
        Box(
            modifier = Modifier
                .width(CatalogPreviewFixtures.PREVIEW_TILE_WIDTH_DP.dp)
                .padding(CatalogPreviewFixtures.PREVIEW_TILE_PADDING_DP.dp)
        ) {
            CatalogProductTileContent(
                item = item,
                actionState = resolveTileActionState(
                    product = item.product,
                    allowsOrdering = true,
                    isStale = false,
                    cartQuantitiesByVariantId = emptyMap(),
                    pendingVariantIds = emptySet()
                ),
                onIntent = {},
                previewPainter = painterResource(R.drawable.browse_preview_pack)
            )
        }
    }
}
