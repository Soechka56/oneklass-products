package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.PairRow
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.picking.api.domain.model.PickingServerCapabilities
import ru.oneklass.products.feature.picking.impl.R

@Composable
internal fun ServerFulfillmentPanel(
    state: PickingTaskUiState,
    onIntent: (PickingTaskIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val serverState = state.serverFulfillment
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val iconSize = dimensionResource(DsR.dimen.ds_nav_icon)
    val trackingTargetId = serverState.fulfillments.lastOrNull { it.canUpdateTracking }?.fulfillmentId

    Panel(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            Icon(
                imageVector = Icons.Outlined.CloudDone,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = palette.primary
            )
            Text(
                text = stringResource(R.string.assembly_server_ops_title),
                style = MaterialTheme.typography.titleMedium
            )
        }
        Hint(text = stringResource(R.string.assembly_server_ops_subtitle))

        serverState.actionErrorMessage?.takeIf { it.isNotBlank() }?.let { message ->
            NoticeBanner(
                title = stringResource(R.string.assembly_server_action_error_title),
                body = message,
                containerColor = palette.dangerBg,
                contentColor = palette.danger,
                borderColor = palette.danger,
                icon = Icons.Outlined.ErrorOutline
            )
        }
        serverState.actionSuccessMessage?.takeIf { it.isNotBlank() }?.let { message ->
            NoticeBanner(
                title = stringResource(R.string.assembly_server_action_success_title),
                body = message,
                containerColor = palette.addBg,
                contentColor = palette.addInk,
                borderColor = palette.addBorder,
                icon = Icons.Outlined.CheckCircle
            )
        }
        state.blockedActionMessage?.takeIf { it.isNotBlank() }?.let { message ->
            NoticeBanner(
                title = stringResource(R.string.assembly_server_action_blocked_title),
                body = message,
                containerColor = palette.surfaceSoft,
                contentColor = palette.ink,
                borderColor = palette.lineStrong,
                icon = Icons.Outlined.Lock
            )
        }

        Action(
            title = stringResource(
                if (state.isSubmitting) {
                    R.string.assembly_server_fulfill_submitting
                } else {
                    R.string.assembly_server_fulfill_action
                }
            ),
            onClick = { onIntent(PickingTaskIntent.FulfillOrder(state.taskId)) },
            enabled = serverState.canFulfillOrder && !state.isSubmitting,
            modifier = Modifier.fillMaxWidth()
        )
        if (!serverState.canFulfillOrder) {
            serverState.fulfillDisabledReason?.takeIf { it.isNotBlank() }?.let { reason ->
                Hint(text = reason)
            }
        }

        if (serverState.fulfillments.isEmpty()) {
            Hint(text = stringResource(R.string.assembly_server_fulfillments_empty))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(itemGap)) {
                serverState.fulfillments.forEach { record ->
                    FulfillmentRecordCard(
                        record = record,
                        isSubmitting = state.isSubmitting,
                        showTrackingEditor = record.fulfillmentId == trackingTargetId,
                        trackingDraft = serverState.trackingNumberDraft,
                        onIntent = onIntent
                    )
                }
            }
        }
    }
}

@Composable
private fun FulfillmentRecordCard(
    record: ServerFulfillmentItemUi,
    isSubmitting: Boolean,
    showTrackingEditor: Boolean,
    trackingDraft: String,
    onIntent: (PickingTaskIntent) -> Unit
) {
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val panelPadding = dimensionResource(DsR.dimen.ds_panel_padding)
    val touchMin = dimensionResource(DsR.dimen.ds_touch)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = palette.surfaceSoft,
        contentColor = palette.ink,
        border = BorderStroke(lineWidth, palette.line)
    ) {
        Column(
            modifier = Modifier.padding(panelPadding),
            verticalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            PairRow(
                label = stringResource(R.string.assembly_server_fulfillment_id_label),
                value = record.fulfillmentId
            )
            PairRow(
                label = stringResource(R.string.assembly_server_fulfillment_status_label),
                value = record.status
            )
            record.warehouseName?.takeIf { it.isNotBlank() }?.let { warehouse ->
                PairRow(
                    label = stringResource(R.string.assembly_server_fulfillment_warehouse_label),
                    value = warehouse
                )
            }
            record.trackingNumber?.takeIf { it.isNotBlank() }?.let { tracking ->
                PairRow(
                    label = stringResource(R.string.assembly_server_fulfillment_tracking_label),
                    value = tracking
                )
            }

            if (record.canApprove) {
                Action(
                    title = stringResource(R.string.assembly_server_approve_action),
                    onClick = { onIntent(PickingTaskIntent.ApproveFulfillment(record.fulfillmentId)) },
                    enabled = !isSubmitting,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (showTrackingEditor && record.canUpdateTracking) {
                val canSaveTracking = trackingDraft.isNotBlank() && !isSubmitting
                OutlinedTextField(
                    value = trackingDraft,
                    onValueChange = { value -> onIntent(PickingTaskIntent.TrackingNumberDraftChanged(value)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSubmitting,
                    label = { Text(stringResource(R.string.assembly_server_tracking_input_label)) },
                    placeholder = { Text(stringResource(R.string.assembly_server_tracking_input_placeholder)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (canSaveTracking) {
                                onIntent(PickingTaskIntent.SubmitTrackingNumber(record.fulfillmentId, trackingDraft))
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.primary,
                        unfocusedBorderColor = palette.lineStrong,
                        focusedTextColor = palette.ink,
                        unfocusedTextColor = palette.ink,
                        focusedLabelColor = palette.primary,
                        unfocusedLabelColor = palette.muted,
                        cursorColor = palette.primary
                    )
                )
                Action(
                    title = stringResource(R.string.assembly_server_tracking_save_action),
                    onClick = {
                        onIntent(PickingTaskIntent.SubmitTrackingNumber(record.fulfillmentId, trackingDraft))
                    },
                    enabled = canSaveTracking,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            val warehouseId = record.warehouseId
            if (record.canCancel && !warehouseId.isNullOrBlank()) {
                OutlinedButton(
                    onClick = { onIntent(PickingTaskIntent.CancelFulfillment(record.fulfillmentId, warehouseId)) },
                    enabled = !isSubmitting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = touchMin),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(lineWidth, palette.danger),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = palette.surface,
                        contentColor = palette.danger,
                        disabledContainerColor = palette.surfaceSoft,
                        disabledContentColor = palette.muted
                    )
                ) {
                    Text(stringResource(R.string.assembly_server_cancel_action))
                }
            }
        }
    }
}

@Composable
internal fun ServerCapabilitiesSummaryPanel(capabilities: PickingServerCapabilities, modifier: Modifier = Modifier) {
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val iconSize = dimensionResource(DsR.dimen.ds_nav_icon)

    Panel(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = palette.muted
            )
            Text(
                text = stringResource(R.string.assembly_capabilities_title),
                style = MaterialTheme.typography.titleMedium
            )
        }
        Text(
            text = stringResource(R.string.assembly_capabilities_supported_section),
            style = MaterialTheme.typography.titleSmall
        )
        CapabilityStatusRow(
            label = stringResource(R.string.assembly_capability_fulfill),
            supported = capabilities.canFulfillOrder
        )
        CapabilityStatusRow(
            label = stringResource(R.string.assembly_capability_approve),
            supported = capabilities.canApproveFulfillment
        )
        CapabilityStatusRow(
            label = stringResource(R.string.assembly_capability_cancel),
            supported = capabilities.canCancelFulfillment
        )
        CapabilityStatusRow(
            label = stringResource(R.string.assembly_capability_tracking),
            supported = capabilities.canUpdateTracking
        )
        HorizontalDivider(thickness = lineWidth, color = palette.line)
        Text(
            text = stringResource(R.string.assembly_capabilities_blocked_section),
            style = MaterialTheme.typography.titleSmall
        )
        CapabilityStatusRow(
            label = stringResource(R.string.assembly_capability_claim),
            supported = capabilities.canClaimTaskAtomically
        )
        CapabilityStatusRow(
            label = stringResource(R.string.assembly_capability_scan),
            supported = capabilities.canScanBarcodePerPack
        )
        CapabilityStatusRow(
            label = stringResource(R.string.assembly_capability_batches),
            supported = capabilities.canTrackBatchesAndExpiry
        )
        CapabilityStatusRow(
            label = stringResource(R.string.assembly_capability_shortage),
            supported = capabilities.canRecordShortageReview
        )
        CapabilityStatusRow(
            label = stringResource(R.string.assembly_capability_pickup_code),
            supported = capabilities.canVerifyPickupCode
        )
        CapabilityStatusRow(
            label = stringResource(R.string.assembly_capability_partner_dispatch),
            supported = capabilities.canDispatchPartnerCourier
        )
    }
}

@Composable
private fun CapabilityStatusRow(label: String, supported: Boolean) {
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(itemGap)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = palette.ink,
            modifier = Modifier.weight(1f)
        )
        StatusBadge(
            style = if (supported) {
                StatusBadgeStyle(
                    label = stringResource(R.string.assembly_capabilities_badge_supported),
                    containerColor = palette.addBg,
                    contentColor = palette.addInk,
                    borderColor = palette.addBorder,
                    icon = Icons.Outlined.CheckCircle
                )
            } else {
                StatusBadgeStyle(
                    label = stringResource(R.string.assembly_capabilities_badge_blocked),
                    containerColor = palette.surfaceSoft,
                    contentColor = palette.muted,
                    borderColor = palette.lineStrong,
                    icon = Icons.Outlined.Block
                )
            }
        )
    }
}
