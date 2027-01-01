package ru.oneklass.products.feature.catalog.impl.presentation.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import ru.oneklass.products.core.designsystem.Action
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.WindowLayout
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.designsystem.windowLayoutFor
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.feature.catalog.impl.R

private const val KEY_CONTEXT = "browse_header_context"
private const val KEY_CATEGORIES = "browse_header_categories"
private const val KEY_STALE_BANNER = "browse_banner_stale"
private const val KEY_REFRESH_ERROR = "browse_banner_refresh_error"
private const val KEY_SKELETON_PREFIX = "browse_skeleton_"
private const val KEY_INITIAL_ERROR = "browse_state_initial_error"
private const val KEY_EMPTY_STATE = "browse_state_empty"
private const val KEY_FOOTER_LOADING = "browse_footer_loading"
private const val KEY_FOOTER_ERROR = "browse_footer_error"
private const val KEY_FOOTER_MORE = "browse_footer_more"
private const val KEY_CATEGORY_ALL = "browse_category_all"
private const val KEY_CATEGORY_PREFIX = "browse_category_"

private const val CONTENT_TYPE_HEADER = "header"
private const val CONTENT_TYPE_BANNER = "banner"
private const val CONTENT_TYPE_PRODUCT = "product"
private const val CONTENT_TYPE_SKELETON = "skeleton"
private const val CONTENT_TYPE_STATE = "state"
private const val CONTENT_TYPE_FOOTER = "footer"
private const val CONTENT_TYPE_CATEGORY = "category"

@Composable
fun CatalogScreen(
    state: CatalogBrowseUiState,
    onIntent: (CatalogBrowseIntent) -> Unit,
    modifier: Modifier = Modifier,
    gridState: LazyStaggeredGridState = rememberLazyStaggeredGridState()
) {
    CatalogScreenContent(
        state = state,
        onIntent = onIntent,
        modifier = modifier,
        gridState = gridState,
        previewPaintersByProductId = emptyMap()
    )
}

@Composable
internal fun CatalogScreenContent(
    state: CatalogBrowseUiState,
    onIntent: (CatalogBrowseIntent) -> Unit,
    modifier: Modifier = Modifier,
    gridState: LazyStaggeredGridState = rememberLazyStaggeredGridState(),
    previewPaintersByProductId: Map<String, Painter> = emptyMap()
) {
    // Кэш пропорций живёт только внутри экрана и предотвращает скачки высоты при обратном скролле.
    val resolvedAspectRatios = remember { mutableStateMapOf<String, Float>() }
    val shouldLoadMore by remember(
        gridState,
        state.hasNextPage,
        state.isLoadingInitial,
        state.isLoadingNextPage,
        state.nextPageError,
        state.items.size
    ) {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index } ?: -1
            shouldRequestNextPage(
                hasNextPage = state.hasNextPage,
                isLoadingInitial = state.isLoadingInitial,
                isLoadingNextPage = state.isLoadingNextPage,
                nextPageError = state.nextPageError,
                itemCount = state.items.size,
                lastVisibleIndex = lastVisible
            )
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            onIntent(CatalogBrowseIntent.LoadNextPage)
        }
    }

    val paddingH = dimensionResource(R.dimen.browse_screen_padding_h)
    val paddingTop = dimensionResource(R.dimen.browse_screen_padding_top)
    val paddingBottom = dimensionResource(R.dimen.browse_screen_padding_bottom)
    val sectionGap = dimensionResource(R.dimen.browse_section_gap)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg)
    ) {
        val columnCount = catalogColumnsFor(maxWidth)
        val gridGap = if (windowLayoutFor(maxWidth) == WindowLayout.Wide) {
            dimensionResource(R.dimen.browse_grid_gap_wide)
        } else {
            dimensionResource(R.dimen.browse_grid_gap_compact)
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Строка поиска закреплена вне сетки, чтобы скролл и обновление количества не сбрасывали фокус ввода.
            CatalogSearchField(
                query = state.query,
                onQueryChange = { onIntent(CatalogBrowseIntent.ChangeQuery(it)) },
                onClear = { onIntent(CatalogBrowseIntent.ClearQuery) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = paddingH, end = paddingH, top = paddingTop, bottom = sectionGap)
            )
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(columnCount),
                state = gridState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = paddingH,
                    end = paddingH,
                    bottom = paddingBottom
                ),
                verticalItemSpacing = gridGap,
                horizontalArrangement = Arrangement.spacedBy(gridGap)
            ) {
                catalogHeaderItems(state = state, onIntent = onIntent)
                catalogBodyItems(
                    state = state,
                    onIntent = onIntent,
                    resolvedAspectRatios = resolvedAspectRatios,
                    previewPaintersByProductId = previewPaintersByProductId
                )
            }
        }
    }
}

private fun LazyStaggeredGridScope.catalogHeaderItems(
    state: CatalogBrowseUiState,
    onIntent: (CatalogBrowseIntent) -> Unit
) {
    item(
        key = KEY_CONTEXT,
        span = StaggeredGridItemSpan.FullLine,
        contentType = CONTENT_TYPE_HEADER
    ) {
        CatalogContextSection(
            storeName = state.storeName,
            fulfillmentType = state.fulfillmentType,
            deliveryAddress = state.deliveryAddress,
            canChangeFulfillment = state.canChangeFulfillment,
            canSelectStore = state.canSelectStore,
            onIntent = onIntent
        )
    }
    if (shouldShowCategoryChips(state.categories)) {
        item(
            key = KEY_CATEGORIES,
            span = StaggeredGridItemSpan.FullLine,
            contentType = CONTENT_TYPE_HEADER
        ) {
            CatalogCategoryChips(
                categories = state.categories,
                selectedCategoryId = state.selectedCategoryId,
                onSelectCategory = { onIntent(CatalogBrowseIntent.SelectCategory(it)) }
            )
        }
    }
    if (state.isStale && state.items.isNotEmpty()) {
        item(
            key = KEY_STALE_BANNER,
            span = StaggeredGridItemSpan.FullLine,
            contentType = CONTENT_TYPE_BANNER
        ) {
            CatalogStaleBanner(
                updatedLabel = state.staleUpdatedLabel,
                isRefreshing = state.isRefreshing,
                onRefresh = { onIntent(CatalogBrowseIntent.Refresh) }
            )
        }
    }
    if (state.refreshError != null && state.items.isNotEmpty()) {
        item(
            key = KEY_REFRESH_ERROR,
            span = StaggeredGridItemSpan.FullLine,
            contentType = CONTENT_TYPE_BANNER
        ) {
            CatalogRefreshErrorBanner(
                errorKind = state.refreshError,
                onRetry = { onIntent(CatalogBrowseIntent.Refresh) }
            )
        }
    }
}

private fun LazyStaggeredGridScope.catalogBodyItems(
    state: CatalogBrowseUiState,
    onIntent: (CatalogBrowseIntent) -> Unit,
    resolvedAspectRatios: MutableMap<String, Float>,
    previewPaintersByProductId: Map<String, Painter>
) {
    when {
        state.isLoadingInitial && state.items.isEmpty() -> {
            items(
                count = catalogSkeletonRatios.size,
                key = { index -> "$KEY_SKELETON_PREFIX$index" },
                contentType = { CONTENT_TYPE_SKELETON }
            ) { index ->
                CatalogSkeletonTile(aspectRatio = catalogSkeletonRatios[index])
            }
        }
        state.initialError != null && state.items.isEmpty() -> {
            item(
                key = KEY_INITIAL_ERROR,
                span = StaggeredGridItemSpan.FullLine,
                contentType = CONTENT_TYPE_STATE
            ) {
                CatalogInitialErrorPanel(
                    errorKind = state.initialError,
                    onRetry = { onIntent(CatalogBrowseIntent.Retry) }
                )
            }
        }
        state.items.isEmpty() -> {
            item(
                key = KEY_EMPTY_STATE,
                span = StaggeredGridItemSpan.FullLine,
                contentType = CONTENT_TYPE_STATE
            ) {
                CatalogEmptyPanel(
                    hasActiveFilters = state.hasActiveFilters,
                    onResetFilters = { onIntent(CatalogBrowseIntent.ResetFilters) },
                    onRefresh = { onIntent(CatalogBrowseIntent.Retry) }
                )
            }
        }
        else -> {
            items(
                items = state.items,
                key = { tile -> tile.product.productId },
                contentType = { CONTENT_TYPE_PRODUCT }
            ) { tile ->
                val cleanUrl = tile.product.thumbnailUrl?.trim()?.takeIf { it.isNotEmpty() }
                val actionState = resolveTileActionState(
                    product = tile.product,
                    allowsOrdering = state.effectiveAllowsOrdering,
                    isStale = state.isStale,
                    cartQuantitiesByVariantId = state.cartQuantitiesByVariantId,
                    pendingVariantIds = state.pendingVariantIds
                )
                CatalogProductTileContent(
                    item = tile,
                    actionState = actionState,
                    onIntent = onIntent,
                    cachedAspectRatio = cleanUrl?.let { resolvedAspectRatios[it] },
                    onAspectRatioResolved = { url, ratio -> resolvedAspectRatios[url] = ratio },
                    previewPainter = previewPaintersByProductId[tile.product.productId]
                )
            }
            catalogFooterItems(state = state, onIntent = onIntent)
        }
    }
}

private fun LazyStaggeredGridScope.catalogFooterItems(
    state: CatalogBrowseUiState,
    onIntent: (CatalogBrowseIntent) -> Unit
) {
    when {
        state.isLoadingNextPage -> {
            item(
                key = KEY_FOOTER_LOADING,
                span = StaggeredGridItemSpan.FullLine,
                contentType = CONTENT_TYPE_FOOTER
            ) {
                CatalogNextPageLoading()
            }
        }
        state.nextPageError != null -> {
            item(
                key = KEY_FOOTER_ERROR,
                span = StaggeredGridItemSpan.FullLine,
                contentType = CONTENT_TYPE_FOOTER
            ) {
                CatalogNextPageErrorFooter(
                    onRetry = { onIntent(CatalogBrowseIntent.RetryNextPage) }
                )
            }
        }
        state.hasNextPage -> {
            item(
                key = KEY_FOOTER_MORE,
                span = StaggeredGridItemSpan.FullLine,
                contentType = CONTENT_TYPE_FOOTER
            ) {
                Action(
                    title = stringResource(R.string.browse_action_load_more),
                    onClick = { onIntent(CatalogBrowseIntent.LoadNextPage) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun CatalogContextSection(
    storeName: String?,
    fulfillmentType: FulfillmentType,
    deliveryAddress: String?,
    canChangeFulfillment: Boolean,
    canSelectStore: Boolean,
    onIntent: (CatalogBrowseIntent) -> Unit
) {
    val gap = dimensionResource(R.dimen.browse_context_gap)
    val placeLabel = when (fulfillmentType) {
        FulfillmentType.PICKUP -> storeName?.trim()?.takeIf { it.isNotEmpty() }
            ?: stringResource(R.string.browse_location_choose_store)
        FulfillmentType.DELIVERY -> deliveryAddress?.trim()?.takeIf { it.isNotEmpty() }
            ?: stringResource(R.string.browse_location_choose_address)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        CatalogFulfillmentToggle(
            selectedType = fulfillmentType,
            enabled = canChangeFulfillment,
            onSelect = { onIntent(CatalogBrowseIntent.SelectFulfillment(it)) }
        )
        CatalogLocationRow(
            placeLabel = placeLabel,
            enabled = canSelectStore,
            onClick = { onIntent(CatalogBrowseIntent.OpenLocationPicker) }
        )
    }
}

@Composable
private fun CatalogFulfillmentToggle(
    selectedType: FulfillmentType,
    enabled: Boolean,
    onSelect: (FulfillmentType) -> Unit
) {
    val pad = dimensionResource(R.dimen.browse_segment_padding)
    val radius = dimensionResource(DsR.dimen.ds_small_radius)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surfaceSoft, RoundedCornerShape(radius))
            .padding(pad),
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_xs))
    ) {
        CatalogSegmentTab(
            label = stringResource(R.string.browse_fulfillment_pickup),
            isSelected = selectedType == FulfillmentType.PICKUP,
            enabled = enabled,
            onClick = { onSelect(FulfillmentType.PICKUP) },
            modifier = Modifier.weight(1f)
        )
        CatalogSegmentTab(
            label = stringResource(R.string.browse_fulfillment_delivery),
            isSelected = selectedType == FulfillmentType.DELIVERY,
            enabled = enabled,
            onClick = { onSelect(FulfillmentType.DELIVERY) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CatalogSegmentTab(
    label: String,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val touch = dimensionResource(DsR.dimen.ds_touch)
    val visualHeight = dimensionResource(R.dimen.browse_segment_visual_height)
    val shape = RoundedCornerShape(dimensionResource(DsR.dimen.ds_control_corner))
    val containerModifier = modifier
        .heightIn(min = touch)
        .clip(shape)
        .semantics {
            selected = isSelected
            role = Role.Tab
            if (!enabled) disabled()
        }
        .let { base ->
            if (enabled) base.clickable(onClick = onClick) else base
        }

    Box(modifier = containerModifier, contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = visualHeight)
                .background(if (isSelected) palette.surface else palette.surfaceSoft, shape)
                .padding(horizontal = dimensionResource(DsR.dimen.ds_xs)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = StoreType.control,
                color = if (isSelected) palette.ink else palette.muted,
                maxLines = 2,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun CatalogLocationRow(placeLabel: String, enabled: Boolean, onClick: () -> Unit) {
    val touch = dimensionResource(DsR.dimen.ds_touch)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val iconBox = dimensionResource(R.dimen.browse_location_icon_box)
    val iconSize = dimensionResource(R.dimen.browse_location_icon_size)
    val padH = dimensionResource(R.dimen.browse_location_padding_h)
    val padV = dimensionResource(R.dimen.browse_location_padding_v)
    val shape = RoundedCornerShape(dimensionResource(DsR.dimen.ds_small_radius))
    val cd = if (enabled) {
        stringResource(R.string.browse_location_action_cd, placeLabel)
    } else {
        stringResource(R.string.browse_location_unavailable_cd, placeLabel)
    }
    val rowModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = touch)
        .clip(shape)
        .background(palette.surface, shape)
        .border(lineWidth, palette.line, shape)
        .let { base ->
            if (enabled) {
                base.clickable(role = Role.Button, onClickLabel = cd, onClick = onClick)
            } else {
                base.semantics { contentDescription = cd }
            }
        }
        .padding(horizontal = padH, vertical = padV)

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.browse_section_gap))
    ) {
        Box(
            modifier = Modifier
                .size(iconBox)
                .background(palette.primarySoft, RoundedCornerShape(dimensionResource(DsR.dimen.ds_tag_inset))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.LocationOn,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = palette.primary
            )
        }
        Text(
            text = placeLabel,
            modifier = Modifier.weight(1f),
            style = StoreType.control,
            color = palette.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (enabled) {
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = palette.muted
            )
        }
    }
}

@Composable
private fun CatalogSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val touch = dimensionResource(DsR.dimen.ds_touch)
    val iconSize = dimensionResource(R.dimen.browse_search_icon_size)
    val clearVisual = dimensionResource(R.dimen.browse_search_clear_visual)
    val searchCd = stringResource(R.string.browse_search_cd)
    val clearCd = stringResource(R.string.browse_search_clear_cd)
    val shape = RoundedCornerShape(dimensionResource(DsR.dimen.ds_small_radius))

    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .heightIn(min = touch)
            .semantics { contentDescription = searchCd },
        placeholder = {
            Text(
                text = stringResource(R.string.browse_search_placeholder),
                style = StoreType.search,
                color = palette.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = palette.muted
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = touch, minHeight = touch)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = clearCd, onClick = onClear),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(clearVisual)
                            .background(palette.surfaceSoft, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = clearCd,
                            modifier = Modifier.size(dimensionResource(DsR.dimen.ds_step_icon)),
                            tint = palette.ink
                        )
                    }
                }
            }
        } else {
            null
        },
        singleLine = true,
        textStyle = StoreType.search.copy(color = palette.ink),
        shape = shape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = palette.surface,
            unfocusedContainerColor = palette.surface,
            focusedBorderColor = palette.primary,
            unfocusedBorderColor = palette.line,
            focusedTextColor = palette.ink,
            unfocusedTextColor = palette.ink,
            cursorColor = palette.primary
        )
    )
}

@Composable
private fun CatalogCategoryChips(
    categories: List<CatalogCategory>,
    selectedCategoryId: String?,
    onSelectCategory: (String?) -> Unit
) {
    val gap = dimensionResource(R.dimen.browse_chip_gap)
    val cd = stringResource(R.string.browse_categories_cd)
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = cd },
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        item(key = KEY_CATEGORY_ALL, contentType = CONTENT_TYPE_CATEGORY) {
            CatalogCategoryChip(
                label = stringResource(R.string.browse_category_all),
                isSelected = selectedCategoryId == null,
                onClick = { onSelectCategory(null) }
            )
        }
        items(
            items = categories,
            key = { category -> "$KEY_CATEGORY_PREFIX${category.id}" },
            contentType = { CONTENT_TYPE_CATEGORY }
        ) { category ->
            CatalogCategoryChip(
                label = category.name,
                isSelected = selectedCategoryId == category.id,
                onClick = { onSelectCategory(category.id) }
            )
        }
    }
}

@Composable
private fun CatalogCategoryChip(label: String, isSelected: Boolean, onClick: () -> Unit) {
    val touch = dimensionResource(DsR.dimen.ds_touch)
    val visualHeight = dimensionResource(R.dimen.browse_chip_visual_height)
    val padH = dimensionResource(R.dimen.browse_chip_padding_h)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val backgroundColor = if (isSelected) palette.ink else palette.surface
    val borderColor = if (isSelected) palette.ink else palette.line
    val textColor = if (isSelected) palette.surface else palette.ink

    Box(
        modifier = Modifier
            .heightIn(min = touch)
            .clip(CircleShape)
            .semantics {
                selected = isSelected
                role = Role.Tab
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = visualHeight)
                .background(backgroundColor, CircleShape)
                .border(lineWidth, borderColor, CircleShape)
                .padding(horizontal = padH),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = StoreType.control,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
