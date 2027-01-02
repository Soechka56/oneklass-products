package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.orders.impl.R

private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f

@Composable
internal fun OrderCoverPanel(content: OrderDetailsDisplayContent, onOpenStatusHistory: () -> Unit) {
    val colors = toneColorsFor(content.tone)
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val touchTarget = dimensionResource(DsR.dimen.ds_touch)

    Panel {
        content.createdAtLabel?.let { created ->
            Hint(text = created)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            Surface(
                modifier = Modifier.size(dimensionResource(R.dimen.customerorders_symbol_box)),
                shape = MaterialTheme.shapes.small,
                color = colors.container,
                contentColor = colors.content,
                border = BorderStroke(dimensionResource(DsR.dimen.ds_line), colors.border)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = statusIcon(content.statusKey),
                        contentDescription = null,
                        modifier = Modifier.size(dimensionResource(DsR.dimen.ds_nav_icon))
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_thin))
            ) {
                Text(
                    text = statusLabel(content.statusKey),
                    style = MaterialTheme.typography.headlineSmall,
                    color = palette.ink
                )
                Text(
                    text = fulfillmentLabel(content.fulfillment),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted
                )
            }
        }
        if (content.isUnknownStatus) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = palette.surfaceTint,
                border = BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.lineStrong)
            ) {
                Text(
                    text = stringResource(R.string.customerorders_status_unknown_hint),
                    modifier = Modifier.padding(itemGap),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.ink
                )
            }
        }
        if (content.stages.isNotEmpty()) {
            OrderStagesIndicator(stages = content.stages)
        }
        if (content.canOpenStatusHistory) {
            OutlinedButton(
                onClick = onOpenStatusHistory,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = touchTarget),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.lineStrong)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.customerorders_status_history_open),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.ink
                    )
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = palette.muted
                    )
                }
            }
        }
    }
}

@Composable
private fun OrderStagesIndicator(stages: List<OrderStageItem>) {
    val currentIndex = stages.indexOfFirst { it.current }.takeIf { it >= 0 } ?: 0
    val currentLabel = stageLabel(stages[currentIndex].key)
    val accessibilityText = stringResource(
        R.string.customerorders_stages_accessibility,
        currentIndex + 1,
        stages.size,
        currentLabel
    )
    val thresholdWidth = dimensionResource(R.dimen.customerorders_wide_font_threshold_width)
    val fontScale = LocalDensity.current.fontScale

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = accessibilityText
            }
    ) {
        // На узких экранах и крупном шрифте переходим к списку этапов, чтобы подписи не обрезались.
        if (maxWidth < thresholdWidth || fontScale >= LARGE_FONT_SCALE_THRESHOLD) {
            Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_xs))) {
                stages.forEach { stage ->
                    OrderStageChip(
                        stage = stage,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_xs))
            ) {
                stages.forEach { stage ->
                    OrderStageChip(
                        stage = stage,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun OrderStageChip(stage: OrderStageItem, modifier: Modifier = Modifier) {
    val container = when {
        stage.current -> palette.brand
        stage.passed -> palette.surfaceSoft
        else -> palette.surface
    }
    val content = when {
        stage.current -> palette.brandInk
        stage.passed -> palette.ink
        else -> palette.muted
    }
    val border = if (stage.current) palette.brand else palette.line
    Surface(
        modifier = modifier.heightIn(min = dimensionResource(R.dimen.customerorders_stage_min_height)),
        shape = MaterialTheme.shapes.extraSmall,
        color = container,
        contentColor = content,
        border = BorderStroke(dimensionResource(DsR.dimen.ds_line), border)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = dimensionResource(DsR.dimen.ds_xs),
                vertical = dimensionResource(DsR.dimen.ds_xs)
            ),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (stage.passed) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(end = dimensionResource(DsR.dimen.ds_thin))
                        .size(dimensionResource(R.dimen.customerorders_skeleton_meta))
                )
            }
            Text(
                text = stageLabel(stage.key),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun PickupHandoffPanel(handoff: PickupHandoffDisplay, actionInProgress: Boolean, onRequestCode: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = palette.surfaceTint,
        border = BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.lineStrong)
    ) {
        Column(
            modifier = Modifier.padding(dimensionResource(DsR.dimen.ds_panel_padding)),
            verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
            ) {
                Icon(
                    imageVector = Icons.Outlined.QrCode2,
                    contentDescription = null,
                    tint = palette.ink,
                    modifier = Modifier.size(dimensionResource(DsR.dimen.ds_nav_icon))
                )
                Text(
                    text = stringResource(R.string.customerorders_pickup_handoff_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.ink
                )
            }
            if (handoff.serverIssuedCode != null) {
                Text(
                    text = stringResource(R.string.customerorders_pickup_handoff_body_code),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = palette.surface,
                    border = BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.lineStrong)
                ) {
                    Text(
                        text = handoff.serverIssuedCode,
                        modifier = Modifier.padding(
                            horizontal = dimensionResource(DsR.dimen.ds_panel_padding),
                            vertical = dimensionResource(DsR.dimen.ds_compact_gap)
                        ),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            letterSpacing = with(LocalDensity.current) {
                                dimensionResource(R.dimen.customerorders_pickup_code_tracking).toSp()
                            }
                        ),
                        color = palette.ink
                    )
                }
            } else if (handoff.showUnsupportedNotice) {
                Text(
                    text = stringResource(R.string.customerorders_pickup_handoff_body_unsupported),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted
                )
            } else {
                Text(
                    text = stringResource(R.string.customerorders_pickup_handoff_body_action),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted
                )
                if (handoff.showRequestAction) {
                    Action(
                        title = stringResource(R.string.customerorders_pickup_handoff_request),
                        onClick = onRequestCode,
                        enabled = !actionInProgress,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
