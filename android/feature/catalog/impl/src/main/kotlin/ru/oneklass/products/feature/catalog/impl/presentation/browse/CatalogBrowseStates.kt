package ru.oneklass.products.feature.catalog.impl.presentation.browse

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.catalog.impl.R

private const val SKELETON_PRICE_WIDTH = 0.55f
private const val SKELETON_TITLE_WIDTH = 0.9f
internal val catalogSkeletonRatios = listOf(0.75f, 1.35f, 1.0f, 0.85f, 1.5f, 1.2f)

@Composable
internal fun CatalogStaleBanner(updatedLabel: String?, isRefreshing: Boolean, onRefresh: () -> Unit) {
    val cleanUpdated = updatedLabel?.trim()?.takeIf { it.isNotEmpty() }
    val message = if (cleanUpdated != null) {
        stringResource(R.string.browse_stale_message_with_time, cleanUpdated)
    } else {
        stringResource(R.string.browse_stale_message)
    }
    Panel(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_section_gap))
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = palette.danger
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.browse_stale_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.ink
                )
                Hint(text = message)
            }
        }
        Action(
            title = stringResource(R.string.browse_action_refresh),
            onClick = onRefresh,
            enabled = !isRefreshing,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
internal fun CatalogRefreshErrorBanner(errorKind: CatalogBrowseErrorKind, onRetry: () -> Unit) {
    val messageRes = if (errorKind == CatalogBrowseErrorKind.NETWORK) {
        R.string.browse_error_network_message
    } else {
        R.string.browse_error_generic_message
    }
    Panel(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.browse_refresh_error_title),
            style = MaterialTheme.typography.titleSmall,
            color = palette.danger
        )
        Hint(text = stringResource(messageRes))
        Action(
            title = stringResource(R.string.browse_action_retry),
            onClick = onRetry,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
internal fun CatalogInitialErrorPanel(errorKind: CatalogBrowseErrorKind, onRetry: () -> Unit) {
    val messageRes = if (errorKind == CatalogBrowseErrorKind.NETWORK) {
        R.string.browse_error_network_message
    } else {
        R.string.browse_error_generic_message
    }
    CatalogStateCard(
        icon = Icons.Outlined.WifiOff,
        title = stringResource(R.string.browse_error_network_title),
        message = stringResource(messageRes),
        actionLabel = stringResource(R.string.browse_action_retry),
        onAction = onRetry,
        isError = true
    )
}

@Composable
internal fun CatalogEmptyPanel(hasActiveFilters: Boolean, onResetFilters: () -> Unit, onRefresh: () -> Unit) {
    if (hasActiveFilters) {
        CatalogStateCard(
            icon = Icons.Outlined.SearchOff,
            title = stringResource(R.string.browse_empty_search_title),
            message = stringResource(R.string.browse_empty_search_message),
            actionLabel = stringResource(R.string.browse_action_reset_filters),
            onAction = onResetFilters,
            isError = false
        )
    } else {
        CatalogStateCard(
            icon = Icons.Outlined.Storefront,
            title = stringResource(R.string.browse_empty_catalog_title),
            message = stringResource(R.string.browse_empty_catalog_message),
            actionLabel = stringResource(R.string.browse_action_refresh),
            onAction = onRefresh,
            isError = false
        )
    }
}

@Composable
private fun CatalogStateCard(
    icon: ImageVector,
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    isError: Boolean
) {
    val iconBox = dimensionResource(R.dimen.browse_state_icon_box)
    val iconSize = dimensionResource(R.dimen.browse_state_icon_size)
    // Panel уже задаёт единый внутренний отступ 12 dp и шаг 8 dp, поэтому дополнительный padding не накладываем.
    Panel(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_section_gap))
        ) {
            Box(
                modifier = Modifier
                    .size(iconBox)
                    .background(
                        color = if (isError) palette.dangerBg else palette.surfaceSoft,
                        shape = MaterialTheme.shapes.medium
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(iconSize),
                    tint = if (isError) palette.danger else palette.muted
                )
            }
            GroupTitle(text = title)
            Hint(text = message)
            Action(
                title = actionLabel,
                onClick = onAction,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun CatalogSkeletonTile(aspectRatio: Float) {
    val loadingCd = stringResource(R.string.browse_loading_cd)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val cardPadding = dimensionResource(R.dimen.browse_card_padding)
    val bodyGap = dimensionResource(DsR.dimen.ds_compact_gap)
    val pillShape = RoundedCornerShape(dimensionResource(DsR.dimen.ds_control_corner))

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = loadingCd },
        shape = MaterialTheme.shapes.medium,
        color = palette.surface,
        border = BorderStroke(lineWidth, palette.line)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspectRatio)
                    .background(palette.surfaceSoft)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(cardPadding),
                verticalArrangement = Arrangement.spacedBy(bodyGap)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(SKELETON_PRICE_WIDTH)
                        .height(dimensionResource(R.dimen.browse_skeleton_price_height))
                        .background(palette.surfaceSoft, pillShape)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(SKELETON_TITLE_WIDTH)
                        .height(dimensionResource(R.dimen.browse_skeleton_title_height))
                        .background(palette.surfaceSoft, pillShape)
                )
                Spacer(modifier = Modifier.height(dimensionResource(DsR.dimen.ds_xs)))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(dimensionResource(R.dimen.browse_skeleton_action_height))
                        .background(palette.surfaceSoft, pillShape)
                )
            }
        }
    }
}

@Composable
internal fun CatalogNextPageLoading() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = dimensionResource(DsR.dimen.ds_section_gap)),
        horizontalArrangement = Arrangement.spacedBy(
            dimensionResource(DsR.dimen.ds_section_gap),
            Alignment.CenterHorizontally
        ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(dimensionResource(R.dimen.browse_footer_spinner_size)),
            color = palette.primary,
            strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke)
        )
        Hint(text = stringResource(R.string.browse_loading_next_page))
    }
}

@Composable
internal fun CatalogNextPageErrorFooter(onRetry: () -> Unit) {
    Panel(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.browse_error_next_page_title),
            style = MaterialTheme.typography.titleSmall,
            color = palette.danger
        )
        Hint(text = stringResource(R.string.browse_error_next_page_message))
        Action(
            title = stringResource(R.string.browse_action_retry_next_page),
            onClick = onRetry,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
