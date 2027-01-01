package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import ru.oneklass.products.feature.picking.impl.R

private const val SKELETON_COUNT = 3
private const val WIDE_QUEUE_COLUMNS = 2
private const val SKELETON_SHORT_WIDTH_FRACTION = 0.55f
private const val SKELETON_LONG_WIDTH_FRACTION = 0.85f

@Composable
fun PickingQueueScreen(
    state: PickingQueueUiState,
    onIntent: (PickingQueueIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val screenPadding = dimensionResource(DsR.dimen.ds_screen_padding)
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = palette.ink
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val columns = if (windowLayoutFor(maxWidth) == WindowLayout.Wide) WIDE_QUEUE_COLUMNS else 1
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(screenPadding),
                horizontalArrangement = Arrangement.spacedBy(itemGap),
                verticalArrangement = Arrangement.spacedBy(itemGap)
            ) {
                item(
                    key = "queue_header",
                    contentType = "header",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    QueueHeader(
                        storeLabel = state.storeLabel,
                        isRefreshing = state.isRefreshing
                    )
                }
                queueBody(state = state, onIntent = onIntent)
            }
        }
    }
}

private fun LazyGridScope.queueBody(state: PickingQueueUiState, onIntent: (PickingQueueIntent) -> Unit) {
    when (val content = state.content) {
        PickingQueueContentState.Loading -> items(
            count = SKELETON_COUNT,
            key = { index -> "skeleton_$index" },
            contentType = { "skeleton" }
        ) {
            QueueSkeletonCard()
        }
        PickingQueueContentState.UnknownStore -> queueStateMessageItem("unknown_store") {
            StateMessageCard(
                icon = Icons.Outlined.Storefront,
                title = stringResource(R.string.assembly_queue_unknown_store_title),
                body = stringResource(R.string.assembly_queue_unknown_store_body),
                actionLabel = if (state.canSelectStore) {
                    stringResource(R.string.assembly_queue_select_store)
                } else {
                    null
                },
                onAction = if (state.canSelectStore) {
                    { onIntent(PickingQueueIntent.SelectStore) }
                } else {
                    null
                }
            )
        }
        is PickingQueueContentState.AccessRevoked -> queueStateMessageItem("access_revoked") {
            StateMessageCard(
                icon = Icons.Outlined.Lock,
                title = stringResource(R.string.assembly_queue_access_revoked_title),
                body = stringResource(R.string.assembly_queue_access_revoked_body),
                iconTint = palette.danger,
                iconBackground = palette.dangerBg,
                actionLabel = if (content.canRefresh) {
                    stringResource(R.string.assembly_queue_refresh)
                } else {
                    null
                },
                onAction = if (content.canRefresh) {
                    { onIntent(PickingQueueIntent.Refresh) }
                } else {
                    null
                }
            )
        }
        is PickingQueueContentState.ServiceUnavailable -> queueStateMessageItem("service_unavailable") {
            StateMessageCard(
                icon = Icons.Outlined.CloudOff,
                title = stringResource(R.string.assembly_queue_service_unavailable_title),
                body = stringResource(R.string.assembly_queue_service_unavailable_body),
                iconTint = palette.danger,
                iconBackground = palette.dangerBg,
                actionLabel = if (content.canRetry) {
                    stringResource(R.string.assembly_queue_retry)
                } else {
                    null
                },
                onAction = if (content.canRetry) {
                    { onIntent(PickingQueueIntent.Retry) }
                } else {
                    null
                }
            )
        }
        is PickingQueueContentState.Ready -> queueReadyBody(
            items = content.items,
            selectedFilter = state.selectedFilter,
            onIntent = onIntent
        )
    }
}

private fun LazyGridScope.queueStateMessageItem(key: String, content: @Composable () -> Unit) {
    item(
        key = key,
        contentType = "state_message",
        span = { GridItemSpan(maxLineSpan) }
    ) {
        content()
    }
}

private fun LazyGridScope.queueReadyBody(
    items: List<PickingQueueItemUi>,
    selectedFilter: PickingQueueFilter,
    onIntent: (PickingQueueIntent) -> Unit
) {
    item(
        key = "queue_filters",
        contentType = "filters",
        span = { GridItemSpan(maxLineSpan) }
    ) {
        QueueFilterRow(
            selectedFilter = selectedFilter,
            onSelectFilter = { filter -> onIntent(PickingQueueIntent.SelectFilter(filter)) }
        )
    }
    val visibleItems = filterQueueItems(items = items, filter = selectedFilter)
    if (visibleItems.isEmpty()) {
        queueStateMessageItem("queue_empty") {
            QueueEmptyCard(
                filtered = selectedFilter != PickingQueueFilter.ALL,
                onResetFilter = { onIntent(PickingQueueIntent.SelectFilter(PickingQueueFilter.ALL)) }
            )
        }
    } else {
        items(
            items = visibleItems,
            key = { item -> item.taskId },
            contentType = { "queue_item" }
        ) { item ->
            QueueOrderCard(item = item, onIntent = onIntent)
        }
    }
}

@Composable
private fun QueueEmptyCard(filtered: Boolean, onResetFilter: () -> Unit) {
    StateMessageCard(
        icon = if (filtered) Icons.Outlined.SearchOff else Icons.Outlined.Inventory2,
        title = stringResource(
            if (filtered) {
                R.string.assembly_queue_filtered_empty_title
            } else {
                R.string.assembly_queue_empty_title
            }
        ),
        body = stringResource(
            if (filtered) {
                R.string.assembly_queue_filtered_empty_body
            } else {
                R.string.assembly_queue_empty_body
            }
        ),
        actionLabel = if (filtered) {
            stringResource(R.string.assembly_queue_reset_filter)
        } else {
            null
        },
        onAction = if (filtered) onResetFilter else null
    )
}

@Composable
private fun QueueHeader(storeLabel: String?, isRefreshing: Boolean) {
    val spaceXs = dimensionResource(DsR.dimen.ds_xs)
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = spaceXs),
        verticalArrangement = Arrangement.spacedBy(spaceXs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            GroupTitle(
                text = stringResource(R.string.assembly_queue_title),
                modifier = Modifier.weight(1f)
            )
            if (isRefreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(dimensionResource(DsR.dimen.ds_progress_small)),
                    color = palette.primary,
                    strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke)
                )
            }
        }
        storeLabel?.takeIf { it.isNotBlank() }?.let { store ->
            Hint(text = stringResource(R.string.assembly_queue_subtitle_store, store))
        }
    }
}

@Composable
private fun QueueFilterRow(selectedFilter: PickingQueueFilter, onSelectFilter: (PickingQueueFilter) -> Unit) {
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val chipPadH = dimensionResource(R.dimen.assembly_chip_padding_h)
    val chipHeight = dimensionResource(R.dimen.assembly_chip_visual_height)
    val touchMin = dimensionResource(DsR.dimen.ds_touch)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(itemGap)
    ) {
        items(
            items = PickingQueueFilter.entries,
            key = { filter -> filter.name },
            contentType = { "filter_chip" }
        ) { filter ->
            val selected = filter == selectedFilter
            Box(
                modifier = Modifier
                    .heightIn(min = touchMin)
                    .selectable(
                        selected = selected,
                        role = Role.Tab,
                        onClick = { onSelectFilter(filter) }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.heightIn(min = chipHeight),
                    shape = RoundedCornerShape(percent = 50),
                    color = if (selected) palette.ink else palette.surface,
                    contentColor = if (selected) palette.surface else palette.ink,
                    border = BorderStroke(
                        width = lineWidth,
                        color = if (selected) palette.ink else palette.line
                    )
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = chipPadH),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = filterLabel(filter),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueOrderCard(item: PickingQueueItemUi, onIntent: (PickingQueueIntent) -> Unit) {
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val touchMin = dimensionResource(DsR.dimen.ds_touch)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val action = item.primaryAction
    val canLaunch = canLaunchQueueAction(item)
    Panel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            FulfillmentTag(
                type = item.fulfillmentType,
                modifier = Modifier.weight(1f)
            )
            item.lineCount?.takeIf { it >= 0 }?.let { count ->
                Hint(text = pluralStringResource(R.plurals.assembly_lines_count, count, count))
            }
        }
        Text(
            text = stringResource(R.string.assembly_queue_order_title, item.orderNumber),
            style = MaterialTheme.typography.titleMedium
        )
        StatusBadge(style = orderStatusStyle(item.status, item.fulfillmentType))
        QueueClaimStatusRow(claimState = item.claimState)
        if (action != null && item.claimState != PickingClaimState.CLAIMED_BY_OTHER) {
            val label = queueActionLabel(action.kind, item.fulfillmentType)
            val onClick = {
                when (action.kind) {
                    PickingQueueActionKind.CLAIM -> onIntent(PickingQueueIntent.ClaimTask(item.taskId))
                    PickingQueueActionKind.OPEN_TASK,
                    PickingQueueActionKind.OPEN_DETAILS
                    -> onIntent(PickingQueueIntent.OpenTask(item.taskId))
                    PickingQueueActionKind.OPEN_HANDOVER -> onIntent(PickingQueueIntent.OpenHandover(item.taskId))
                }
            }
            if (action.kind == PickingQueueActionKind.CLAIM) {
                Action(
                    title = label,
                    onClick = onClick,
                    enabled = canLaunch,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                OutlinedButton(
                    onClick = onClick,
                    enabled = canLaunch,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = touchMin),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(
                        width = lineWidth,
                        color = if (canLaunch) palette.lineStrong else palette.line
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = palette.surfaceTint,
                        contentColor = palette.ink,
                        disabledContainerColor = palette.surfaceSoft,
                        disabledContentColor = palette.muted
                    )
                ) {
                    Text(label)
                }
            }
        }
    }
}

@Composable
private fun QueueClaimStatusRow(claimState: PickingClaimState) {
    val spaceXs = dimensionResource(DsR.dimen.ds_xs)
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val iconSize = dimensionResource(DsR.dimen.ds_step_icon)
    when (claimState) {
        PickingClaimState.PENDING -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(dimensionResource(DsR.dimen.ds_progress_small)),
                color = palette.primary,
                strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke)
            )
            Hint(text = stringResource(R.string.assembly_queue_claim_pending))
        }
        PickingClaimState.CLAIMED_BY_OTHER -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spaceXs)
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = palette.muted
            )
            Hint(text = stringResource(R.string.assembly_queue_claim_other))
        }
        PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spaceXs)
        ) {
            Icon(
                imageVector = Icons.Outlined.PersonOutline,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = palette.muted
            )
            Hint(text = stringResource(R.string.assembly_queue_claim_mine))
        }
        PickingClaimState.UNAVAILABLE -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spaceXs)
        ) {
            Icon(
                imageVector = Icons.Outlined.HourglassTop,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = palette.muted
            )
            Hint(text = stringResource(R.string.assembly_queue_claim_unavailable))
        }
        PickingClaimState.AVAILABLE -> Unit
    }
}

@Composable
private fun QueueSkeletonCard() {
    val loadingLabel = stringResource(R.string.assembly_queue_loading)
    val titleHeight = dimensionResource(R.dimen.assembly_skeleton_title_height)
    val lineHeight = dimensionResource(R.dimen.assembly_skeleton_line_height)
    Panel(
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = loadingLabel
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(SKELETON_SHORT_WIDTH_FRACTION)
                .height(lineHeight)
                .background(palette.surfaceSoft, MaterialTheme.shapes.extraSmall)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(SKELETON_LONG_WIDTH_FRACTION)
                .height(titleHeight)
                .background(palette.surfaceSoft, MaterialTheme.shapes.extraSmall)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(dimensionResource(DsR.dimen.ds_touch))
                .background(palette.surfaceSoft, MaterialTheme.shapes.small)
        )
    }
}
