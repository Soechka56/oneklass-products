package ru.oneklass.products.feature.catalog.impl.presentation.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.layout.WindowLayout
import ru.oneklass.products.core.designsystem.layout.windowLayoutFor
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.catalog.impl.R
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogAspectRatioCache
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogPaginationSignal
import ru.oneklass.products.feature.catalog.impl.presentation.shared.shouldRequestNextCatalogPage

internal const val KEY_CONTEXT = "browse_header_context"
internal const val KEY_CATEGORIES = "browse_header_categories"
internal const val KEY_STALE_BANNER = "browse_banner_stale"
internal const val KEY_REFRESH_ERROR = "browse_banner_refresh_error"
private const val KEY_SKELETON_PREFIX = "browse_skeleton_"
private const val KEY_INITIAL_ERROR = "browse_state_initial_error"
private const val KEY_EMPTY_STATE = "browse_state_empty"
private const val KEY_FOOTER_LOADING = "browse_footer_loading"
private const val KEY_FOOTER_ERROR = "browse_footer_error"
internal const val KEY_FOOTER_MORE = "browse_footer_more"

private const val CONTENT_TYPE_HEADER = "header"
private const val CONTENT_TYPE_BANNER = "banner"
private const val CONTENT_TYPE_PRODUCT = "product"
private const val CONTENT_TYPE_SKELETON = "skeleton"
private const val CONTENT_TYPE_STATE = "state"
private const val CONTENT_TYPE_FOOTER = "footer"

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
    val aspectRatioCache = remember { CatalogAspectRatioCache() }
    val productIds = remember(state.items) { state.items.map { it.product.productId } }
    val shouldLoadMore by remember(
        gridState,
        state.hasNextPage,
        state.isLoadingInitial,
        state.isRefreshing,
        state.isLoadingNextPage,
        state.isStale,
        state.nextPageError,
        productIds
    ) {
        derivedStateOf {
            val visibleKeys = gridState.layoutInfo.visibleItemsInfo.map { it.key }
            shouldRequestNextCatalogPage(
                CatalogPaginationSignal(
                    hasNextPage = state.hasNextPage,
                    isLoadingInitial = state.isLoadingInitial,
                    isRefreshing = state.isRefreshing,
                    isLoadingNextPage = state.isLoadingNextPage,
                    isStale = state.isStale,
                    hasNextPageError = state.nextPageError != null,
                    productIds = productIds,
                    visibleKeys = visibleKeys
                )
            )
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            onIntent(CatalogBrowseIntent.LoadNextPage)
        }
    }

    val paddingH = dimensionResource(DsR.dimen.ds_screen_padding)
    val paddingTop = dimensionResource(R.dimen.browse_screen_padding_top)
    val paddingBottom = dimensionResource(R.dimen.browse_screen_padding_bottom)
    val sectionGap = dimensionResource(DsR.dimen.ds_section_gap)
    val gapCompact = dimensionResource(R.dimen.browse_grid_gap_compact)
    val gapWide = dimensionResource(R.dimen.browse_grid_gap_wide)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg)
    ) {
        val isWide = windowLayoutFor(maxWidth) == WindowLayout.Wide
        val gridGap = if (isWide) gapWide else gapCompact
        val columnCount = catalogColumnsFor(
            availableWidth = maxWidth,
            horizontalPadding = paddingH,
            gridGap = gridGap
        )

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
                    aspectRatioCache = aspectRatioCache,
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
    aspectRatioCache: CatalogAspectRatioCache,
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
                    allowsOrdering = state.allowsOrdering,
                    isStale = state.isStale,
                    cartQuantitiesByVariantId = state.cartQuantitiesByVariantId,
                    pendingVariantIds = state.pendingVariantIds
                )
                CatalogProductTileContent(
                    item = tile,
                    actionState = actionState,
                    allowsOrdering = state.effectiveAllowsOrdering,
                    onIntent = onIntent,
                    cachedAspectRatio = cleanUrl?.let(aspectRatioCache::get),
                    onAspectRatioResolved = aspectRatioCache::put,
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
        state.hasNextPage && !state.isStale && !state.isRefreshing -> {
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
