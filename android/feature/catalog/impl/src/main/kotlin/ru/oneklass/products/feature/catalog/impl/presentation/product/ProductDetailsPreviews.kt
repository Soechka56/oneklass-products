package ru.oneklass.products.feature.catalog.impl.presentation.product

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant

private object ProductPreviewSamples {
    val multiVariantProduct = CatalogProduct(
        productId = "prod-milk",
        name = "Молоко отборное пастеризованное 3,2%",
        availability = CatalogAvailability.AVAILABLE,
        thumbnailUrl = null,
        variants = listOf(
            CatalogVariant(
                variantId = "var-milk-1",
                name = "0,9 л, бутылка",
                price = Money.ofMinor(8950L, CurrencyCode.RUB),
                stockState = CatalogStockState.InStock(10)
            ),
            CatalogVariant(
                variantId = "var-milk-2",
                name = "1,4 л, семейная бутылка",
                price = Money.ofMinor(13490L, CurrencyCode.RUB),
                stockState = CatalogStockState.OutOfStock
            ),
            CatalogVariant(
                variantId = "var-milk-3",
                name = "0,5 л, для кофе",
                price = null,
                stockState = CatalogStockState.Unknown,
                hasFreshPrice = false
            )
        )
    )

    val longNameProduct = CatalogProduct(
        productId = "prod-long",
        name = "Йогурт греческий натуральный термостатный без добавления сахара и ароматизаторов",
        availability = CatalogAvailability.AVAILABLE,
        thumbnailUrl = null,
        variants = listOf(
            CatalogVariant(
                variantId = "var-long-1",
                name = "Большая семейная упаковка повышенной ёмкости 750 г",
                price = Money.ofMinor(19999L, CurrencyCode.RUB),
                stockState = CatalogStockState.InStock(2)
            ),
            CatalogVariant(
                variantId = "var-long-2",
                name = "Классическая порционная баночка для завтрака 250 г",
                price = Money.ofMinor(8900L, CurrencyCode.RUB),
                stockState = CatalogStockState.InStock(8)
            )
        )
    )

    val noVariantsProduct = CatalogProduct(
        productId = "prod-empty",
        name = "Сезонный фермерский сыр",
        availability = CatalogAvailability.UNAVAILABLE,
        thumbnailUrl = null,
        variants = emptyList()
    )

    val staleProduct = multiVariantProduct.copy(
        variants = listOf(
            CatalogVariant(
                variantId = "var-stale-1",
                name = "1 л",
                price = Money.ofMinor(9990L, CurrencyCode.RUB),
                stockState = CatalogStockState.Unknown,
                hasFreshPrice = false
            )
        )
    )

    val richExtraInfo = ProductExtraInfo(
        unitLabel = "бут.",
        sku = "MLK-0032",
        categoryLabel = "Молочные продукты",
        storageConditions = "Хранить при температуре от +2 °C до +6 °C.",
        shelfLife = "10 суток в закрытой упаковке.",
        ingredients = "Нормализованное цельное молоко.",
        description = "Пример описания товара для предварительного просмотра экрана.",
        isFinalPrice = true,
        nutrition = ProductNutritionInfo(
            basisLabel = "На 100 г",
            caloriesKcal = "58",
            proteinGrams = "3,0 г",
            fatGrams = "3,2 г",
            carbsGrams = "4,7 г"
        )
    )
}

@Preview(name = "ProductDetails MultiVariant Light 390dp", widthDp = 390, heightDp = 820)
@Composable
private fun ProductDetailsLightPreview() {
    OneKlassTheme(dark = false) {
        ProductDetailsScreen(
            state = ProductDetailsUiState.Content(
                product = ProductPreviewSamples.multiVariantProduct,
                selectedVariantId = "var-milk-1",
                quantitiesByVariantId = mapOf("var-milk-1" to 2),
                extraInfo = ProductPreviewSamples.richExtraInfo
            ),
            onIntent = {}
        )
    }
}

@Preview(
    name = "ProductDetails MultiVariant Dark 390dp",
    widthDp = 390,
    heightDp = 820,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun ProductDetailsDarkPreview() {
    OneKlassTheme(dark = true) {
        ProductDetailsScreen(
            state = ProductDetailsUiState.Content(
                product = ProductPreviewSamples.multiVariantProduct,
                selectedVariantId = "var-milk-1",
                quantitiesByVariantId = mapOf("var-milk-1" to 2),
                extraInfo = ProductPreviewSamples.richExtraInfo
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "ProductDetails LongText 320dp Font 1.5x", widthDp = 320, heightDp = 820, fontScale = 1.5f)
@Composable
private fun ProductDetailsLongTextLightPreview() {
    OneKlassTheme(dark = false) {
        ProductDetailsScreen(
            state = ProductDetailsUiState.Content(
                product = ProductPreviewSamples.longNameProduct,
                selectedVariantId = null,
                extraInfo = ProductPreviewSamples.richExtraInfo
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "ProductDetails Wide 600dp", widthDp = 600, heightDp = 760)
@Composable
private fun ProductDetailsWide600Preview() {
    OneKlassTheme(dark = false) {
        ProductDetailsScreen(
            state = ProductDetailsUiState.Content(
                product = ProductPreviewSamples.multiVariantProduct,
                selectedVariantId = "var-milk-1",
                extraInfo = ProductPreviewSamples.richExtraInfo
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "ProductDetails Unavailable 320dp", widthDp = 320, heightDp = 680)
@Composable
private fun ProductDetailsNoVariantsPreview() {
    OneKlassTheme(dark = false) {
        ProductDetailsScreen(
            state = ProductDetailsUiState.Content(
                product = ProductPreviewSamples.noVariantsProduct,
                extraInfo = ProductExtraInfo(sku = "CHEESE-01")
            ),
            onIntent = {}
        )
    }
}

@Preview(
    name = "ProductDetails Stale Dark 390dp",
    widthDp = 390,
    heightDp = 760,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun ProductDetailsStaleDarkPreview() {
    OneKlassTheme(dark = true) {
        ProductDetailsScreen(
            state = ProductDetailsUiState.Content(
                product = ProductPreviewSamples.staleProduct,
                selectedVariantId = "var-stale-1",
                quantitiesByVariantId = mapOf("var-stale-1" to 1),
                isStale = true,
                allowsOrdering = false
            ),
            onIntent = {}
        )
    }
}
