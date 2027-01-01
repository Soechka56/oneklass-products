package ru.oneklass.products.feature.cart.impl.presentation.checkout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.launch
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.cart.impl.R

private const val MAX_COMMENT_LINES = 3

@Composable
fun DeliveryAddressForm(
    state: DeliveryAddressFormState,
    onIntent: (CheckoutIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    Panel(modifier = modifier) {
        GroupTitle(text = stringResource(R.string.checkout_delivery_title))
        Hint(text = deliveryStoreHintText(state.assemblyStoreName))
        DeliveryAddressField(
            address = state.address,
            addressError = state.addressError,
            isEditable = state.isEditable,
            onAddressChange = { onIntent(CheckoutIntent.UpdateDeliveryAddress(it)) }
        )
        LeaveAtDoorRow(
            checked = state.leaveAtDoor,
            isEditable = state.isEditable,
            onToggle = { onIntent(CheckoutIntent.ToggleLeaveAtDoor(it)) }
        )
        DeliveryCommentField(
            comment = state.comment,
            isEditable = state.isEditable,
            onCommentChange = { onIntent(CheckoutIntent.UpdateComment(it)) }
        )
        DeliveryRatesSection(
            ratesState = state.ratesState,
            selectedRateId = state.selectedRateId,
            isEditable = state.isEditable,
            onIntent = onIntent
        )
        if (!state.localError.isNullOrBlank()) {
            CheckoutStatusBanner(
                title = state.localError,
                tone = CheckoutBannerTone.ERROR
            )
        }
    }
}

@Composable
private fun deliveryStoreHintText(storeName: String?): String = if (!storeName.isNullOrBlank()) {
    stringResource(R.string.checkout_delivery_store_hint, storeName)
} else {
    stringResource(R.string.checkout_delivery_partner_hint)
}

@Composable
private fun DeliveryAddressField(
    address: String,
    addressError: DeliveryFieldError?,
    isEditable: Boolean,
    onAddressChange: (String) -> Unit
) {
    val addressErrorText = when (addressError) {
        DeliveryFieldError.ADDRESS_REQUIRED -> stringResource(R.string.checkout_delivery_address_required)
        null -> null
    }
    val addressFocusRequester = remember { FocusRequester() }
    val addressBringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    var previousAddressError by remember { mutableStateOf(addressError) }

    LaunchedEffect(addressError, isEditable) {
        val appeared = previousAddressError == null && addressError != null
        previousAddressError = addressError
        if (appeared && isEditable) {
            runCatching { addressFocusRequester.requestFocus() }
            addressBringIntoView.bringIntoView()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(addressBringIntoView)
    ) {
        OutlinedTextField(
            value = address,
            onValueChange = {
                if (isEditable) onAddressChange(it)
            },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(addressFocusRequester)
                .onFocusChanged { focusState ->
                    if (focusState.isFocused) {
                        scope.launch { addressBringIntoView.bringIntoView() }
                    }
                },
            enabled = isEditable,
            label = { Text(stringResource(R.string.checkout_delivery_address_label)) },
            placeholder = { Text(stringResource(R.string.checkout_delivery_address_placeholder)) },
            isError = addressErrorText != null,
            supportingText = addressErrorText?.let { errorText ->
                {
                    Text(
                        text = errorText,
                        color = palette.danger,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
        )
    }
}

@Composable
private fun LeaveAtDoorRow(checked: Boolean, isEditable: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = dimensionResource(DsR.dimen.ds_touch))
            .toggleable(
                value = checked,
                enabled = isEditable,
                role = Role.Checkbox,
                onValueChange = {
                    if (isEditable) onToggle(it)
                }
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            enabled = isEditable
        )
        Text(
            text = stringResource(R.string.checkout_delivery_leave_door),
            style = MaterialTheme.typography.bodyMedium,
            color = if (isEditable) palette.ink else palette.muted
        )
    }
}

@Composable
private fun DeliveryCommentField(comment: String, isEditable: Boolean, onCommentChange: (String) -> Unit) {
    val commentBringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    OutlinedTextField(
        value = comment,
        onValueChange = {
            if (isEditable) onCommentChange(it)
        },
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(commentBringIntoView)
            .onFocusChanged { focusState ->
                if (focusState.isFocused) {
                    scope.launch { commentBringIntoView.bringIntoView() }
                }
            },
        enabled = isEditable,
        label = { Text(stringResource(R.string.checkout_delivery_comment_label)) },
        placeholder = { Text(stringResource(R.string.checkout_delivery_comment_placeholder)) },
        minLines = 1,
        maxLines = MAX_COMMENT_LINES,
        shape = MaterialTheme.shapes.small,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
    )
}

@Composable
private fun DeliveryRatesSection(
    ratesState: CheckoutDeliveryRatesState,
    selectedRateId: String?,
    isEditable: Boolean,
    onIntent: (CheckoutIntent) -> Unit
) {
    val gap = dimensionResource(DsR.dimen.ds_item_gap)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        Text(
            text = stringResource(R.string.checkout_delivery_rates_title),
            style = MaterialTheme.typography.titleMedium
        )
        when (ratesState) {
            CheckoutDeliveryRatesState.AwaitingAddress -> {
                Hint(text = stringResource(R.string.checkout_delivery_rates_awaiting_address))
            }
            CheckoutDeliveryRatesState.Checking -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(gap)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(dimensionResource(DsR.dimen.ds_progress_small)),
                        strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke),
                        color = palette.primary
                    )
                    Hint(text = stringResource(R.string.checkout_delivery_rates_checking))
                }
            }
            CheckoutDeliveryRatesState.Empty -> {
                CheckoutStatusBanner(
                    title = stringResource(R.string.checkout_delivery_rates_empty),
                    tone = CheckoutBannerTone.WARNING
                )
            }
            is CheckoutDeliveryRatesState.Error -> {
                CheckoutStatusBanner(
                    title = ratesState.message ?: stringResource(R.string.checkout_delivery_rates_error_fallback),
                    tone = CheckoutBannerTone.ERROR,
                    actionLabel = stringResource(R.string.checkout_delivery_rates_retry),
                    actionEnabled = isEditable,
                    onAction = { onIntent(CheckoutIntent.RetryDeliveryRates) }
                )
            }
            is CheckoutDeliveryRatesState.Loaded -> {
                if (ratesState.rates.isEmpty()) {
                    CheckoutStatusBanner(
                        title = stringResource(R.string.checkout_delivery_rates_empty),
                        tone = CheckoutBannerTone.WARNING
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        ratesState.rates.forEach { rate ->
                            DeliveryRateOptionRow(
                                rate = rate,
                                selected = rate.id == selectedRateId,
                                enabled = isEditable,
                                onSelect = {
                                    if (isEditable) onIntent(CheckoutIntent.SelectDeliveryRate(rate.id))
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeliveryRateOptionRow(
    rate: CheckoutDeliveryRate,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit
) {
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val padding = dimensionResource(R.dimen.checkout_list_item_padding)
    val bg = if (selected) palette.primarySoft else palette.bg
    val border = if (selected) palette.primary else palette.line
    val selectedCd = if (selected) {
        stringResource(R.string.checkout_delivery_rate_selected_cd, rate.name)
    } else {
        null
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = dimensionResource(DsR.dimen.ds_touch))
            .then(
                if (selectedCd != null) {
                    Modifier.semantics { contentDescription = selectedCd }
                } else {
                    Modifier
                }
            )
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onSelect
            ),
        color = bg,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(lineWidth, border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(padding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
        ) {
            RadioButton(
                selected = selected,
                onClick = null,
                enabled = enabled
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = rate.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (enabled) palette.ink else palette.muted
                )
                if (!rate.description.isNullOrBlank()) {
                    Hint(text = rate.description)
                }
            }
            Text(
                text = MoneyFormatter.formatPlain(rate.price),
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) palette.ink else palette.muted,
                textAlign = TextAlign.End
            )
        }
    }
}
