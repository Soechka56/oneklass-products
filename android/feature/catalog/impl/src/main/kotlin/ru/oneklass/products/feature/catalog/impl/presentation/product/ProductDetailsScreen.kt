package ru.oneklass.products.feature.catalog.impl.presentation.product

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.Action
import ru.oneklass.products.core.designsystem.GroupTitle
import ru.oneklass.products.core.designsystem.Hint
import ru.oneklass.products.core.designsystem.Panel
import ru.oneklass.products.core.designsystem.WindowLayout
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.designsystem.windowLayoutFor
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.impl.R
import ru.oneklass.products.feature.catalog.impl.domain.CatalogAvailability
import ru.oneklass.products.feature.catalog.impl.domain.CatalogProduct
import ru.oneklass.products.feature.catalog.impl.domain.CatalogStockState
import ru.oneklass.products.feature.catalog.impl.domain.CatalogVariant

private const val WIDE_LEFT_WEIGHT = 1.08f
private const val WIDE_RIGHT_WEIGHT = 0.92f
private const val KEY_PHOTO = "product_photo"
private const val KEY_MAIN_INFO = "product_main_info"
private const val KEY_NUTRITION = "product_nutrition"
private const val KEY_STORAGE = "product_storage"
private const val KEY_INGREDIENTS = "product_ingredients"
private const val KEY_DESCRIPTION = "product_description"
private const val TYPE_PHOTO = "photo"
private const val TYPE_MAIN_INFO = "main_info"
private const val TYPE_NUTRITION = "nutrition"
private const val TYPE_INFO_SECTION = "info_section"

@Composable
fun ProductDetailsScreen(
    state: ProductDetailsUiState,
    onIntent: (ProductDetailsIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val contentState = state as? ProductDetailsUiState.Content
    val snapshot = remember(contentState) {
        contentState?.let(::resolveProductDetails)
    }
    val topBarTitle = contentState?.product?.name ?: stringResource(R.string.product_screen_title)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),
        topBar = {
            ProductTopBar(
                title = topBarTitle,
                onBackClick = { onIntent(ProductDetailsIntent.BackClicked) }
            )
        },
        bottomBar = {
            if (snapshot != null && contentState != null) {
                ProductBottomDock(
                    snapshot = snapshot,
                    quantityError = contentState.quantityError,
                    onQuantityChange = { variantId, quantity ->
                        onIntent(
                            ProductDetailsIntent.QuantityChanged(
                                productId = contentState.product.productId,
                                variantId = variantId,
                                quantity = quantity
                            )
                        )
                    }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (state) {
                ProductDetailsUiState.Loading -> ProductLoadingContent()
                is ProductDetailsUiState.Unavailable -> ProductMessageContent(
                    icon = Icons.Outlined.Inventory2,
                    title = stringResource(R.string.product_unavailable_title),
                    subtitle = state.message ?: stringResource(R.string.product_unavailable_subtitle),
                    showRetry = state.canRetry,
                    onRetry = { onIntent(ProductDetailsIntent.RetryClicked) }
                )
                is ProductDetailsUiState.Error -> ProductMessageContent(
                    icon = Icons.Outlined.CloudOff,
                    title = stringResource(R.string.product_error_title),
                    subtitle = state.message ?: stringResource(R.string.product_error_subtitle),
                    showRetry = state.canRetry,
                    onRetry = { onIntent(ProductDetailsIntent.RetryClicked) }
                )
                is ProductDetailsUiState.Content -> {
                    val activeSnapshot = snapshot ?: return@Box
                    ProductDetailsBody(
                        state = state,
                        snapshot = activeSnapshot,
                        onSelectVariant = { variantId ->
                            if (variantId != state.selectedVariantId) {
                                onIntent(ProductDetailsIntent.VariantSelected(variantId))
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ProductDetailsBody(
    state: ProductDetailsUiState.Content,
    snapshot: ProductDetailsSnapshot,
    onSelectVariant: (String) -> Unit
) {
    val screenPad = dimensionResource(R.dimen.product_screen_padding)
    val sectionGap = dimensionResource(R.dimen.product_section_gap)
    val wideGap = dimensionResource(R.dimen.product_wide_gap)
    val info = snapshot.normalizedInfo
    val primaryListState = rememberLazyListState()
    val secondaryListState = rememberLazyListState()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val layout = windowLayoutFor(maxWidth)
        if (layout == WindowLayout.Wide && info.hasAnyRightPaneSection) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = screenPad),
                horizontalArrangement = Arrangement.spacedBy(wideGap)
            ) {
                LazyColumn(
                    modifier = Modifier.weight(WIDE_LEFT_WEIGHT),
                    state = primaryListState,
                    contentPadding = PaddingValues(vertical = screenPad),
                    verticalArrangement = Arrangement.spacedBy(sectionGap)
                ) {
                    primaryItems(state, snapshot, onSelectVariant)
                }
                LazyColumn(
                    modifier = Modifier.weight(WIDE_RIGHT_WEIGHT),
                    state = secondaryListState,
                    contentPadding = PaddingValues(vertical = screenPad),
                    verticalArrangement = Arrangement.spacedBy(sectionGap)
                ) {
                    optionalInfoItems(info)
                }
            }
        } else {
            val contentModifier = if (layout == WindowLayout.Wide) {
                Modifier
                    .fillMaxSize()
                    .widthIn(max = dimensionResource(R.dimen.product_wide_single_max_width))
            } else {
                Modifier.fillMaxSize()
            }
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = contentModifier,
                    state = primaryListState,
                    contentPadding = PaddingValues(all = screenPad),
                    verticalArrangement = Arrangement.spacedBy(sectionGap)
                ) {
                    primaryItems(state, snapshot, onSelectVariant)
                    optionalInfoItems(info)
                }
            }
        }
    }
}

private fun LazyListScope.primaryItems(
    state: ProductDetailsUiState.Content,
    snapshot: ProductDetailsSnapshot,
    onSelectVariant: (String) -> Unit
) {
    item(key = KEY_PHOTO, contentType = TYPE_PHOTO) {
        ProductHeroPhotoPanel(
            productName = snapshot.product.name,
            thumbnailUrl = snapshot.product.thumbnailUrl,
            isFinalPrice = snapshot.normalizedInfo.isFinalPrice,
            isAdultOnly = snapshot.normalizedInfo.isAdultOnly
        )
    }
    item(key = KEY_MAIN_INFO, contentType = TYPE_MAIN_INFO) {
        ProductMainInfoPanel(
            snapshot = snapshot,
            selectedVariantId = state.selectedVariantId,
            quantitiesByVariantId = state.quantitiesByVariantId,
            onSelectVariant = onSelectVariant
        )
    }
}

private fun LazyListScope.optionalInfoItems(info: NormalizedProductInfo) {
    info.nutrition?.let { nutrition ->
        item(key = KEY_NUTRITION, contentType = TYPE_NUTRITION) {
            ProductNutritionPanel(section = nutrition)
        }
    }
    if (info.hasStorageSection) {
        item(key = KEY_STORAGE, contentType = TYPE_INFO_SECTION) {
            ProductExpandableInfoPanel(
                title = stringResource(R.string.product_section_storage),
                initiallyExpanded = true
            ) {
                info.storageConditions?.let { conditions ->
                    InfoFieldBlock(
                        title = stringResource(R.string.product_section_storage_title),
                        body = conditions
                    )
                }
                info.shelfLife?.let { shelfLife ->
                    InfoFieldBlock(
                        title = stringResource(R.string.product_section_shelf_life_title),
                        body = shelfLife
                    )
                }
            }
        }
    }
    info.ingredients?.let { ingredients ->
        item(key = KEY_INGREDIENTS, contentType = TYPE_INFO_SECTION) {
            ProductExpandableInfoPanel(
                title = stringResource(R.string.product_section_ingredients),
                initiallyExpanded = false
            ) {
                Text(
                    text = ingredients,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.muted
                )
            }
        }
    }
    info.description?.let { description ->
        item(key = KEY_DESCRIPTION, contentType = TYPE_INFO_SECTION) {
            ProductExpandableInfoPanel(
                title = stringResource(R.string.product_section_description),
                initiallyExpanded = false
            ) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.muted
                )
            }
        }
    }
}

@Composable
private fun InfoFieldBlock(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.product_compact_gap) / 2)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = palette.ink
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.muted
        )
    }
}

@Composable
private fun ProductLoadingContent() {
    val description = stringResource(R.string.product_loading_description)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(color = palette.primary)
    }
}

@Composable
private fun ProductMessageContent(
    icon: ImageVector,
    title: String,
    subtitle: String,
    showRetry: Boolean,
    onRetry: () -> Unit
) {
    val pad = dimensionResource(R.dimen.product_screen_padding)
    val gap = dimensionResource(R.dimen.product_item_gap)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(pad),
        contentAlignment = Alignment.Center
    ) {
        Panel(modifier = Modifier.widthIn(max = dimensionResource(R.dimen.product_wide_single_max_width))) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(gap)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(dimensionResource(R.dimen.product_state_icon)),
                    tint = palette.muted
                )
                GroupTitle(text = title)
                Hint(text = subtitle, modifier = Modifier.fillMaxWidth())
                if (showRetry) {
                    Action(
                        title = stringResource(R.string.product_retry_action),
                        onClick = onRetry,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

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

@Preview(
    name = "ProductDetails LongText Dark 320dp",
    widthDp = 320,
    heightDp = 820,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun ProductDetailsLongTextDarkPreview() {
    OneKlassTheme(dark = true) {
        ProductDetailsScreen(
            state = ProductDetailsUiState.Content(
                product = ProductPreviewSamples.longNameProduct,
                selectedVariantId = "var-long-1",
                quantitiesByVariantId = mapOf("var-long-1" to 2),
                extraInfo = ProductPreviewSamples.richExtraInfo
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "ProductDetails Compact 599dp", widthDp = 599, heightDp = 760)
@Composable
private fun ProductDetailsCompact599Preview() {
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
