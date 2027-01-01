package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.feature.picking.impl.R

@Composable
internal fun StatusBadge(style: StatusBadgeStyle, modifier: Modifier = Modifier) {
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val padH = dimensionResource(DsR.dimen.ds_badge_padding_h)
    val padV = dimensionResource(DsR.dimen.ds_badge_padding_v)
    val iconSize = dimensionResource(DsR.dimen.ds_step_icon)
    val spaceXs = dimensionResource(DsR.dimen.ds_xs)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(dimensionResource(DsR.dimen.ds_badge_radius)),
        color = style.containerColor,
        contentColor = style.contentColor,
        border = BorderStroke(lineWidth, style.borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = padH, vertical = padV),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spaceXs)
        ) {
            Icon(
                imageVector = style.icon,
                contentDescription = null,
                modifier = Modifier.size(iconSize)
            )
            Text(
                text = style.label,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
internal fun FulfillmentTag(type: FulfillmentType, modifier: Modifier = Modifier) {
    val iconSize = dimensionResource(DsR.dimen.ds_step_icon)
    val spaceXs = dimensionResource(DsR.dimen.ds_xs)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spaceXs)
    ) {
        Icon(
            imageVector = fulfillmentIcon(type),
            contentDescription = null,
            modifier = Modifier.size(iconSize),
            tint = palette.muted
        )
        Text(
            text = fulfillmentLabel(type),
            style = MaterialTheme.typography.bodySmall,
            color = palette.muted
        )
    }
}

@Composable
internal fun NoticeBanner(
    title: String,
    body: String,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    showProgress: Boolean = false,
    action: (@Composable () -> Unit)? = null
) {
    val borderWidth = dimensionResource(R.dimen.assembly_border_emphasis)
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val panelPadding = dimensionResource(DsR.dimen.ds_panel_padding)
    val iconSize = dimensionResource(DsR.dimen.ds_nav_icon)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(borderWidth, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(panelPadding),
            verticalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(itemGap)
            ) {
                if (showProgress) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(dimensionResource(DsR.dimen.ds_progress_small)),
                        color = contentColor,
                        strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke)
                    )
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(iconSize),
                        tint = contentColor
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium
            )
            action?.invoke()
        }
    }
}

@Composable
internal fun StateMessageCard(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    iconTint: Color = palette.muted,
    iconBackground: Color = palette.surfaceSoft,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val panelPadding = dimensionResource(DsR.dimen.ds_panel_padding)
    val iconBox = dimensionResource(R.dimen.assembly_status_box)
    val iconSize = dimensionResource(R.dimen.assembly_icon_lg)
    Panel(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = panelPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            Box(
                modifier = Modifier
                    .size(iconBox)
                    .background(iconBackground, MaterialTheme.shapes.small),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(iconSize),
                    tint = iconTint
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onAction != null) {
                Action(
                    title = actionLabel,
                    onClick = onAction,
                    modifier = Modifier.padding(top = itemGap)
                )
            }
        }
    }
}

@Composable
internal fun TaskProgressCard(progress: PickingProgressUi, modifier: Modifier = Modifier) {
    val progressHeight = dimensionResource(R.dimen.assembly_progress_height)
    val description = stringResource(R.string.assembly_task_progress_description)
    val fraction = progressFraction(progress)
    Panel(modifier = modifier) {
        Text(
            text = stringResource(
                R.string.assembly_task_progress_title,
                progress.pickedUnits,
                progress.requiredUnits
            ),
            style = MaterialTheme.typography.titleMedium
        )
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(progressHeight)
                .clip(RoundedCornerShape(progressHeight))
                .semantics { contentDescription = description },
            color = palette.primary,
            trackColor = palette.surfaceSoft
        )
        Hint(
            text = stringResource(
                R.string.assembly_task_progress_lines,
                progress.resolvedLines,
                progress.totalLines
            )
        )
        if (progress.uncheckedLines > 0) {
            StatusBadge(
                style = StatusBadgeStyle(
                    label = stringResource(
                        R.string.assembly_task_unchecked_count,
                        progress.uncheckedLines
                    ),
                    containerColor = palette.addBg,
                    contentColor = palette.addInk,
                    borderColor = palette.addBorder,
                    icon = Icons.Outlined.WarningAmber
                )
            )
        }
    }
}
