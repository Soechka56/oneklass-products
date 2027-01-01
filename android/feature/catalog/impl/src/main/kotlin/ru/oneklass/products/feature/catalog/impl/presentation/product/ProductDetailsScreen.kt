package ru.oneklass.products.feature.catalog.impl.presentation.product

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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.layout.WindowLayout
import ru.oneklass.products.core.designsystem.layout.windowLayoutFor
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.catalog.impl.R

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
internal const val TAG_PRODUCT_SINGLE_COLUMN = "product_single_column"

@Composable
fun ProductDetailsScreen(
    state: ProductDetailsUiState,
    onIntent: (ProductDetailsIntent) -> Unit,
    modifier: Modifier = Modifier,
    showTopBar: Boolean = true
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
            if (showTopBar) {
                ProductTopBar(
                    title = topBarTitle,
                    onBackClick = { onIntent(ProductDetailsIntent.BackClicked) }
                )
            }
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
    val screenPad = dimensionResource(DsR.dimen.ds_screen_padding)
    val sectionGap = dimensionResource(DsR.dimen.ds_section_gap)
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
            // widthIn должен идти до fillMaxSize, иначе жёсткое ограничение родителя игнорирует maxWidth.
            val contentModifier = if (layout == WindowLayout.Wide) {
                Modifier
                    .widthIn(max = dimensionResource(R.dimen.product_wide_single_max_width))
                    .fillMaxSize()
            } else {
                Modifier.fillMaxSize()
            }
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = contentModifier.testTag(TAG_PRODUCT_SINGLE_COLUMN),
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
            state = state,
            snapshot = snapshot,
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
    val pad = dimensionResource(DsR.dimen.ds_screen_padding)
    val gap = dimensionResource(DsR.dimen.ds_item_gap)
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
