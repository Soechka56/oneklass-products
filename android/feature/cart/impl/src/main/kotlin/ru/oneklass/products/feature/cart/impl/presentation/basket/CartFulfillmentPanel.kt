package ru.oneklass.products.feature.cart.impl.presentation.basket

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.feature.cart.impl.R

@Composable
internal fun CartFulfillmentPanel(
    fulfillment: CartFulfillmentUiState,
    capabilities: CartCapabilities,
    isClearingCart: Boolean,
    onIntent: (CartIntent) -> Unit
) {
    val allowSwitch = capabilities.canSelectFulfillment && !isClearingCart
    val allowChangeStore = capabilities.canChangeStore && !isClearingCart
    Panel {
        Text(
            text = stringResource(R.string.basket_fulfillment_title),
            style = MaterialTheme.typography.titleSmall,
            color = palette.ink
        )
        FulfillmentSegmentedControl(
            selected = fulfillment.selected,
            enabled = allowSwitch,
            onSelect = { type -> onIntent(CartIntent.SelectFulfillment(type)) }
        )
        when (fulfillment.selected) {
            FulfillmentType.PICKUP -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_item_gap)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_thin))
                    ) {
                        Hint(text = stringResource(R.string.basket_fulfillment_store_label))
                        Text(
                            text = fulfillment.storeName?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.basket_fulfillment_store_missing),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (fulfillment.storeName.isNullOrBlank()) palette.danger else palette.ink
                        )
                        val storeAddress = fulfillment.storeAddress?.takeIf { it.isNotBlank() }
                        if (storeAddress != null) {
                            Hint(text = storeAddress)
                        }
                    }
                    if (capabilities.canChangeStore) {
                        TextButton(
                            onClick = {
                                if (allowChangeStore) {
                                    onIntent(CartIntent.ChangeStore)
                                }
                            },
                            enabled = allowChangeStore,
                            modifier = Modifier.heightIn(min = dimensionResource(DesignR.dimen.ds_touch))
                        ) {
                            Text(
                                text = stringResource(R.string.basket_fulfillment_change_store),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
            FulfillmentType.DELIVERY -> {
                Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_xs))) {
                    Hint(text = stringResource(R.string.basket_fulfillment_address_label))
                    Text(
                        text = fulfillment.deliveryAddress?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.basket_fulfillment_address_missing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (fulfillment.deliveryAddress.isNullOrBlank()) palette.muted else palette.ink
                    )
                    val note = fulfillment.storeName?.takeIf { it.isNotBlank() }?.let { store ->
                        stringResource(R.string.basket_fulfillment_delivery_note, store)
                    } ?: stringResource(R.string.basket_fulfillment_delivery_note_no_store)
                    Hint(text = note)
                }
            }
        }
    }
}

@Composable
private fun FulfillmentSegmentedControl(
    selected: FulfillmentType,
    enabled: Boolean,
    onSelect: (FulfillmentType) -> Unit
) {
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val trackPadding = dimensionResource(R.dimen.basket_segment_padding)
    val trackShape = RoundedCornerShape(dimensionResource(DesignR.dimen.ds_small_radius))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surfaceSoft, trackShape)
            .border(lineWidth, palette.line, trackShape)
            .padding(trackPadding)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(trackPadding)
    ) {
        FulfillmentSegmentItem(
            label = stringResource(R.string.basket_fulfillment_pickup),
            isSelected = selected == FulfillmentType.PICKUP,
            enabled = enabled,
            onClick = { onSelect(FulfillmentType.PICKUP) },
            modifier = Modifier.weight(1f)
        )
        FulfillmentSegmentItem(
            label = stringResource(R.string.basket_fulfillment_delivery),
            isSelected = selected == FulfillmentType.DELIVERY,
            enabled = enabled,
            onClick = { onSelect(FulfillmentType.DELIVERY) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun FulfillmentSegmentItem(
    label: String,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(dimensionResource(DesignR.dimen.ds_control_corner))
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val baseModifier = modifier
        .heightIn(min = dimensionResource(DesignR.dimen.ds_touch))
        .clip(shape)
        .background(if (isSelected) palette.surface else palette.surfaceSoft, shape)
        .then(
            if (isSelected) {
                Modifier.border(lineWidth, palette.lineStrong, shape)
            } else {
                Modifier
            }
        )
    val interactiveModifier = if (enabled) {
        baseModifier.selectable(
            selected = isSelected,
            role = Role.Tab,
            onClick = onClick
        )
    } else {
        baseModifier.semantics(mergeDescendants = true) {
            selected = isSelected
            disabled()
        }
    }

    Box(
        modifier = interactiveModifier,
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled && isSelected) palette.ink else palette.muted,
            textAlign = TextAlign.Center
        )
    }
}
