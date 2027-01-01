package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.PairRow
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.feature.picking.impl.R

@Composable
internal fun HandoverPanel(
    state: PickingTaskUiState,
    onSubmitPickupCode: (String) -> Unit,
    onRequestPartnerHandover: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (state.fulfillmentType) {
        FulfillmentType.PICKUP -> PickupHandoverContent(
            state = state,
            onSubmitPickupCode = onSubmitPickupCode,
            modifier = modifier
        )
        FulfillmentType.DELIVERY -> DeliveryHandoverContent(
            state = state,
            onRequestPartnerHandover = onRequestPartnerHandover,
            modifier = modifier
        )
    }
}

@Composable
private fun PickupHandoverContent(
    state: PickingTaskUiState,
    onSubmitPickupCode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val spaceSm = dimensionResource(DsR.dimen.ds_item_gap)
    val iconSize = dimensionResource(DsR.dimen.ds_nav_icon)
    val touchMin = dimensionResource(DsR.dimen.ds_touch)
    val canVerify = state.status.allowsPickupIssue &&
        state.claimState == PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE &&
        state.handover.canVerifyPickupCode
    // Код хранится только в эфемерной памяти поля без rememberSaveable и сбрасывается при смене задания или доступа.
    var codeInput by remember(state.taskId, state.fulfillmentType, canVerify) { mutableStateOf("") }
    var codeVisible by remember(state.taskId, canVerify) { mutableStateOf(false) }

    Panel(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spaceSm)
        ) {
            Icon(
                imageVector = Icons.Outlined.Storefront,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = palette.primary
            )
            Text(
                text = stringResource(R.string.assembly_handover_pickup_title),
                style = MaterialTheme.typography.titleMedium
            )
        }
        StatusBadge(style = orderStatusStyle(state.status, state.fulfillmentType))
        when {
            state.status == OrderStatus.Issued -> NoticeBanner(
                title = stringResource(R.string.assembly_status_issued),
                body = stringResource(R.string.assembly_handover_pickup_issued),
                containerColor = palette.surfaceSoft,
                contentColor = palette.ink,
                borderColor = palette.lineStrong,
                icon = Icons.Outlined.CheckCircle
            )
            !canVerify -> NoticeBanner(
                title = stringResource(R.string.assembly_handover_pickup_blocked),
                body = state.handover.pickupBlockedReason
                    ?: stringResource(R.string.assembly_task_claim_unavailable_body),
                containerColor = palette.surfaceSoft,
                contentColor = palette.ink,
                borderColor = palette.lineStrong,
                icon = Icons.Outlined.Lock
            )
            else -> {
                val canSubmit = canSubmitPickupCode(code = codeInput, state = state)
                val verificationError = state.handover.verificationError
                Text(
                    text = stringResource(R.string.assembly_handover_pickup_prompt, state.orderNumber),
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { raw -> codeInput = sanitizePickupCodeInput(raw) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.isSubmitting,
                    isError = !verificationError.isNullOrBlank(),
                    label = { Text(stringResource(R.string.assembly_handover_pickup_code_label)) },
                    placeholder = { Text(stringResource(R.string.assembly_handover_pickup_code_placeholder)) },
                    singleLine = true,
                    visualTransformation = if (codeVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = { codeVisible = !codeVisible },
                            enabled = !state.isSubmitting,
                            modifier = Modifier.sizeIn(minWidth = touchMin, minHeight = touchMin)
                        ) {
                            Icon(
                                imageVector = if (codeVisible) {
                                    Icons.Outlined.VisibilityOff
                                } else {
                                    Icons.Outlined.Visibility
                                },
                                contentDescription = stringResource(
                                    if (codeVisible) {
                                        R.string.assembly_handover_pickup_hide_code
                                    } else {
                                        R.string.assembly_handover_pickup_show_code
                                    }
                                )
                            )
                        }
                    },
                    supportingText = if (!verificationError.isNullOrBlank()) {
                        {
                            Row(
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(
                                    dimensionResource(DsR.dimen.ds_xs)
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ErrorOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(dimensionResource(DsR.dimen.ds_step_icon)),
                                    tint = palette.danger
                                )
                                Text(
                                    text = verificationError,
                                    color = palette.danger,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { if (canSubmit) onSubmitPickupCode(codeInput) }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.primary,
                        unfocusedBorderColor = palette.lineStrong,
                        errorBorderColor = palette.danger,
                        focusedTextColor = palette.ink,
                        unfocusedTextColor = palette.ink,
                        errorTextColor = palette.ink,
                        focusedLabelColor = palette.primary,
                        unfocusedLabelColor = palette.muted,
                        errorLabelColor = palette.danger,
                        cursorColor = palette.primary
                    )
                )
                Action(
                    title = stringResource(R.string.assembly_handover_pickup_submit),
                    onClick = { onSubmitPickupCode(codeInput) },
                    enabled = canSubmit,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun DeliveryHandoverContent(
    state: PickingTaskUiState,
    onRequestPartnerHandover: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spaceSm = dimensionResource(DsR.dimen.ds_item_gap)
    val iconSize = dimensionResource(DsR.dimen.ds_nav_icon)
    val canHandover = canRequestPartnerHandover(state)
    Panel(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spaceSm)
        ) {
            Icon(
                imageVector = Icons.Outlined.LocalShipping,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = palette.primary
            )
            Text(
                text = stringResource(R.string.assembly_handover_delivery_title),
                style = MaterialTheme.typography.titleMedium
            )
        }
        StatusBadge(style = orderStatusStyle(state.status, state.fulfillmentType))
        // Для доставки код самовывоза и имитация статусов курьера намеренно отсутствуют.
        Hint(text = stringResource(R.string.assembly_handover_delivery_note))
        state.handover.partnerClaimId?.takeIf { it.isNotBlank() }?.let { claimId ->
            PairRow(
                label = stringResource(R.string.assembly_handover_delivery_claim_label),
                value = claimId
            )
        }
        PairRow(
            label = stringResource(R.string.assembly_handover_delivery_status_label),
            value = state.handover.partnerStatusLabel?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.assembly_handover_delivery_status_pending)
        )
        if (canHandover) {
            Action(
                title = stringResource(R.string.assembly_handover_delivery_action),
                onClick = onRequestPartnerHandover,
                modifier = Modifier.fillMaxWidth()
            )
        } else if (state.status == OrderStatus.Ready) {
            Hint(
                text = state.handover.partnerBlockedReason
                    ?: stringResource(R.string.assembly_handover_delivery_blocked)
            )
        }
    }
}
