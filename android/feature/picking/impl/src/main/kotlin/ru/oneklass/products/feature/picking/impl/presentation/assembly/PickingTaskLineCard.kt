package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.picking.impl.R

@Composable
internal fun PickingLineCard(line: PickingLineUi, editingEnabled: Boolean, onEditClick: () -> Unit) {
    val spaceXs = dimensionResource(DsR.dimen.ds_xs)
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val touchMin = dimensionResource(DsR.dimen.ds_touch)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val required = line.requiredQty.coerceAtLeast(0)
    val picked = line.pickedQty.coerceAtLeast(0)
    val remaining = (required - picked).coerceAtLeast(0)
    Panel {
        Text(
            text = line.productName,
            style = MaterialTheme.typography.titleMedium
        )
        LineMetaSection(line = line)
        LineBatchSection(line = line)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            Text(
                text = stringResource(R.string.assembly_line_needed, required),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResource(R.string.assembly_line_picked, picked),
                style = MaterialTheme.typography.titleSmall,
                color = if (picked < required) palette.primary else palette.ink,
                modifier = Modifier.weight(1f)
            )
        }
        StatusBadge(style = lineStateBadge(line = line, required = required, remaining = remaining))
        if (editingEnabled) {
            val actionLabel = stringResource(
                when {
                    picked >= required -> R.string.assembly_line_action_fix_qty
                    line.shortageReason != null -> R.string.assembly_line_action_edit_shortage
                    else -> R.string.assembly_line_action_report
                }
            )
            OutlinedButton(
                onClick = onEditClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = spaceXs)
                    .heightIn(min = touchMin),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(lineWidth, palette.lineStrong),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = palette.surfaceTint,
                    contentColor = palette.ink
                )
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun LineMetaSection(line: PickingLineUi) {
    val metaParts = buildList {
        line.sku?.takeIf { it.isNotBlank() }?.let { sku ->
            add(stringResource(R.string.assembly_line_sku, sku))
        }
        line.availableStockQty?.takeIf { it >= 0 }?.let { stock ->
            add(stringResource(R.string.assembly_line_stock, stock))
        }
    }
    if (metaParts.isNotEmpty()) {
        Hint(text = metaParts.joinToString(separator = " · "))
    }
}

@Composable
private fun LineBatchSection(line: PickingLineUi) {
    if (line.batchLabel.isNullOrBlank() && line.batchExpiryLabel.isNullOrBlank()) return
    val batchParts = buildList {
        line.batchLabel?.takeIf { it.isNotBlank() }?.let { label ->
            add(stringResource(R.string.assembly_line_batch, label))
        }
        line.batchExpiryLabel?.takeIf { it.isNotBlank() }?.let { date ->
            val dateRes = if (line.batchIsExpired) {
                R.string.assembly_line_batch_expired_date
            } else {
                R.string.assembly_line_batch_expiry
            }
            add(stringResource(dateRes, date))
        }
    }
    if (line.batchIsExpired) {
        val expiredPrefix = stringResource(R.string.assembly_line_batch_expired)
        StatusBadge(
            style = StatusBadgeStyle(
                label = "$expiredPrefix · ${batchParts.joinToString(" · ")}",
                containerColor = palette.dangerBg,
                contentColor = palette.danger,
                borderColor = palette.danger,
                icon = Icons.Outlined.Block
            )
        )
    } else {
        Hint(text = batchParts.joinToString(separator = " · "))
    }
}

@Composable
private fun lineStateBadge(line: PickingLineUi, required: Int, remaining: Int): StatusBadgeStyle {
    val picked = line.pickedQty.coerceAtLeast(0)
    return when {
        picked >= required -> StatusBadgeStyle(
            label = stringResource(R.string.assembly_line_state_done),
            containerColor = palette.surfaceSoft,
            contentColor = palette.ink,
            borderColor = palette.lineStrong,
            icon = Icons.Outlined.CheckCircle
        )
        line.shortageReason != null -> StatusBadgeStyle(
            label = stringResource(
                R.string.assembly_line_state_shortage,
                shortageReasonLabel(line.shortageReason)
            ),
            containerColor = palette.primarySoft,
            contentColor = palette.ink,
            borderColor = palette.primary,
            icon = Icons.Outlined.WarningAmber
        )
        else -> StatusBadgeStyle(
            label = stringResource(R.string.assembly_line_state_unchecked, remaining),
            containerColor = palette.addBg,
            contentColor = palette.addInk,
            borderColor = palette.addBorder,
            icon = Icons.Outlined.Schedule
        )
    }
}

@Composable
internal fun TaskBottomDock(state: PickingTaskUiState, progress: PickingProgressUi, onFinish: () -> Unit) {
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val spaceXs = dimensionResource(DsR.dimen.ds_xs)
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val screenPadding = dimensionResource(DsR.dimen.ds_screen_padding)
    val finishEnabled = canFinishTask(state)
    val disabledReason = state.finishAction.disabledReason
    val summaryText = when {
        progress.uncheckedLines > 0 -> stringResource(R.string.assembly_task_dock_remaining, progress.uncheckedLines)
        progress.hasShortage -> stringResource(R.string.assembly_task_dock_all_checked_shortage)
        else -> stringResource(R.string.assembly_task_dock_all_checked)
    }
    val actionTitle = stringResource(
        when {
            !finishEnabled && disabledReason != null -> R.string.assembly_task_finish_unavailable
            state.finishAction.kind == FinishActionKind.SEND_FOR_REVIEW -> R.string.assembly_task_finish_review
            else -> R.string.assembly_task_finish_complete
        }
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = palette.surfaceTint,
        contentColor = palette.ink,
        border = BorderStroke(lineWidth, palette.lineStrong)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = screenPadding, vertical = itemGap),
            verticalArrangement = Arrangement.spacedBy(spaceXs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(itemGap)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Hint(text = stringResource(R.string.assembly_task_dock_order, state.orderNumber))
                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
            if (!finishEnabled && !disabledReason.isNullOrBlank()) {
                Hint(text = disabledReason)
            }
            Action(
                title = actionTitle,
                onClick = onFinish,
                enabled = finishEnabled,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
