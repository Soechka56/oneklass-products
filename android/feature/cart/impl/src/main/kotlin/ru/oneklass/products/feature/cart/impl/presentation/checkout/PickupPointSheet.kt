package ru.oneklass.products.feature.cart.impl.presentation.checkout

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.LocationOff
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.cart.impl.R

private const val SHEET_LIST_MAX_WEIGHT = 1f

@Composable
fun PickupPointSheet(state: PickupPointSheetState, onIntent: (CheckoutIntent) -> Unit, modifier: Modifier = Modifier) {
    val sheetPadding = dimensionResource(R.dimen.checkout_sheet_padding)
    val gap = dimensionResource(DsR.dimen.ds_item_gap)
    val smallGap = dimensionResource(DsR.dimen.ds_compact_gap)
    val touchTarget = dimensionResource(DsR.dimen.ds_touch)
    val canConfirm = canConfirmPickupSelection(state)
    val confirmedId = state.pendingPointId

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = palette.surface,
        contentColor = palette.ink
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(sheetPadding),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(dimensionResource(R.dimen.checkout_sheet_handle_w))
                    .height(dimensionResource(R.dimen.checkout_sheet_handle_h))
                    .background(palette.lineStrong, CircleShape)
            )
            Column(verticalArrangement = Arrangement.spacedBy(smallGap)) {
                GroupTitle(text = stringResource(R.string.checkout_pickup_sheet_title))
                Hint(text = stringResource(R.string.checkout_pickup_sheet_subtitle))
            }
            when {
                state.isLoading -> PickupSheetLoading()
                !state.errorMessage.isNullOrBlank() -> CheckoutStatusBanner(
                    title = stringResource(R.string.checkout_pickup_empty_title),
                    body = state.errorMessage,
                    tone = CheckoutBannerTone.ERROR,
                    actionLabel = if (state.isEditable) stringResource(R.string.checkout_pickup_retry) else null,
                    actionEnabled = state.isEditable,
                    onAction = { onIntent(CheckoutIntent.RetryPickupPoints) }
                )
                state.points.isEmpty() -> PickupSheetEmpty()
                else -> LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(SHEET_LIST_MAX_WEIGHT, fill = false)
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(gap)
                ) {
                    items(
                        items = state.points,
                        key = { it.id },
                        contentType = { "pickup_point" }
                    ) { point ->
                        PickupPointOptionRow(
                            point = point,
                            selected = point.id == state.pendingPointId,
                            enabled = state.isEditable,
                            onSelect = {
                                if (state.isEditable) {
                                    onIntent(CheckoutIntent.SelectPendingPickupPoint(point.id))
                                }
                            }
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                OutlinedButton(
                    onClick = { onIntent(CheckoutIntent.DismissPickupSheet) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = touchTarget),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.lineStrong)
                ) {
                    Text(
                        text = stringResource(
                            if (state.points.isEmpty()) {
                                R.string.checkout_pickup_sheet_close
                            } else {
                                R.string.checkout_pickup_sheet_cancel
                            }
                        ),
                        textAlign = TextAlign.Center,
                        color = palette.ink
                    )
                }
                if (state.points.isNotEmpty() && !state.isLoading && state.errorMessage.isNullOrBlank()) {
                    Action(
                        title = stringResource(R.string.checkout_pickup_sheet_confirm),
                        onClick = {
                            if (canConfirm && confirmedId != null) {
                                onIntent(CheckoutIntent.ConfirmPickupPoint(confirmedId))
                            }
                        },
                        modifier = Modifier.weight(1f),
                        enabled = canConfirm
                    )
                }
            }
        }
    }
}

@Composable
private fun PickupSheetLoading() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = dimensionResource(DsR.dimen.ds_item_gap)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(dimensionResource(DsR.dimen.ds_progress_small)),
            strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke),
            color = palette.primary
        )
        Hint(text = stringResource(R.string.checkout_pickup_loading))
    }
}

@Composable
private fun PickupSheetEmpty() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = palette.surfaceTint,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.line)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(dimensionResource(DsR.dimen.ds_panel_padding)),
            verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_compact_gap)),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Outlined.LocationOff,
                contentDescription = null,
                tint = palette.muted,
                modifier = Modifier.size(dimensionResource(DsR.dimen.ds_nav_icon))
            )
            Text(
                text = stringResource(R.string.checkout_pickup_empty_title),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Hint(
                text = stringResource(R.string.checkout_pickup_empty_hint),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun PickupPointOptionRow(
    point: CheckoutPickupPoint,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit
) {
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val padding = dimensionResource(R.dimen.checkout_list_item_padding)
    val bg = if (selected) palette.primarySoft else palette.bg
    val border = if (selected) palette.primary else palette.line
    val selectedCd = if (selected) {
        stringResource(R.string.checkout_pickup_selected_cd, point.name)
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
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_thin))
            ) {
                Text(
                    text = point.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) palette.ink else palette.muted
                )
                if (!point.address.isNullOrBlank()) {
                    Text(
                        text = point.address,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.muted
                    )
                }
                if (!point.workingHours.isNullOrBlank()) {
                    Hint(text = point.workingHours)
                }
                if (!point.availabilityNote.isNullOrBlank()) {
                    Hint(text = point.availabilityNote)
                }
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = palette.primary,
                    modifier = Modifier.size(dimensionResource(DsR.dimen.ds_nav_icon))
                )
            }
        }
    }
}

private val previewPickupPoints = listOf(
    CheckoutPickupPoint(
        id = "store-1",
        name = "Точка на Большой Красной",
        address = "ул. Большая Красная, д. 12",
        workingHours = "Ежедневно 08:00–22:00"
    ),
    CheckoutPickupPoint(
        id = "store-2",
        name = "Точка на Чистопольской",
        address = "ул. Чистопольская, д. 48, вход со двора",
        availabilityNote = "Только позиции в наличии на точке"
    )
)

private val previewLongPickupPoints = listOf(
    CheckoutPickupPoint(
        id = "store-long-1",
        name = "Супермаркет самовывоза с очень длинным названием для проверки переноса строк",
        address = "Республика Татарстан, г. Казань, проспект Ибрагимова, д. 102, корпус 3, помещение 15",
        workingHours = "Понедельник – воскресенье, с 08:00 до 23:00 без перерыва",
        availabilityNote = "Сборка выполняется из локального остатка выбранного склада"
    ),
    CheckoutPickupPoint(
        id = "store-long-2",
        name = "Второй пункт выдачи",
        address = "ул. Декабристов, д. 85"
    )
)

@Preview(name = "PickupPointSheet Light")
@Composable
private fun PickupPointSheetLightPreview() {
    OneKlassTheme(dark = false) {
        PickupPointSheet(
            state = PickupPointSheetState(
                isVisible = true,
                points = previewPickupPoints,
                selectedPointId = "store-1",
                pendingPointId = "store-2"
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "PickupPointSheet Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PickupPointSheetDarkPreview() {
    OneKlassTheme(dark = true) {
        PickupPointSheet(
            state = PickupPointSheetState(
                isVisible = true,
                points = previewPickupPoints,
                selectedPointId = "store-1",
                pendingPointId = "store-1"
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "PickupPointSheet Long Text", widthDp = 320, fontScale = 1.5f)
@Composable
private fun PickupPointSheetLongTextPreview() {
    OneKlassTheme(dark = false) {
        PickupPointSheet(
            state = PickupPointSheetState(
                isVisible = true,
                points = previewLongPickupPoints,
                selectedPointId = "store-long-1",
                pendingPointId = "store-long-1"
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "PickupPointSheet Empty")
@Composable
private fun PickupPointSheetEmptyPreview() {
    OneKlassTheme(dark = false) {
        PickupPointSheet(
            state = PickupPointSheetState(
                isVisible = true,
                points = emptyList()
            ),
            onIntent = {}
        )
    }
}
