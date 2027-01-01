package ru.oneklass.products.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import ru.oneklass.products.R
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.components.StoreBadge
import ru.oneklass.products.core.designsystem.components.StoreBadgeTone
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.StoreId

private const val STORE_OPTION_CONTENT_TYPE = "store_option"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoreChoiceSheet(
    state: StoreChoiceUiState,
    onIntent: (StoreChoiceIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { onIntent(StoreChoiceIntent.Dismiss) },
        modifier = modifier,
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = palette.ink,
        scrimColor = palette.scrim
    ) {
        StoreChoiceSheetContent(
            state = state,
            onIntent = onIntent,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
internal fun StoreChoiceSheetContent(
    state: StoreChoiceUiState,
    onIntent: (StoreChoiceIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    var pendingStoreId by remember(state.selectedStoreId) { mutableStateOf(state.selectedStoreId) }
    val bodyState = resolveStoreSheetBodyState(state)
    val confirmIntent = resolveStoreConfirmIntent(state, pendingStoreId)
    val padding = dimensionResource(DesignR.dimen.ds_screen_padding)
    val gap = dimensionResource(DesignR.dimen.ds_section_gap)

    Column(
        modifier = modifier
            .widthIn(max = dimensionResource(R.dimen.account_form_max_width))
            .fillMaxWidth()
            .padding(horizontal = padding)
            .padding(bottom = padding),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_xs))) {
            GroupTitle(text = stringResource(R.string.account_store_sheet_title))
            Hint(text = stringResource(R.string.account_store_sheet_subtitle))
        }
        when (bodyState) {
            StoreSheetBodyState.Loading -> StoreChoiceLoadingState()
            StoreSheetBodyState.Error -> AccountErrorBanner(message = nonBlankOrNull(state.errorMessage).orEmpty())
            StoreSheetBodyState.Empty -> StoreChoiceEmptyState()
            StoreSheetBodyState.List -> StoreChoiceList(
                stores = state.stores,
                currentStoreId = state.selectedStoreId,
                pendingStoreId = pendingStoreId,
                onSelectPending = { pendingStoreId = it }
            )
        }
        StoreChoiceFooter(
            bodyState = bodyState,
            confirmEnabled = confirmIntent != null,
            onDismiss = { onIntent(StoreChoiceIntent.Dismiss) },
            onRetry = { onIntent(StoreChoiceIntent.Retry) },
            onConfirm = { confirmIntent?.let(onIntent) }
        )
    }
}

@Composable
private fun StoreChoiceLoadingState() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = dimensionResource(DesignR.dimen.ds_screen_padding)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(
            dimensionResource(DesignR.dimen.ds_item_gap),
            Alignment.CenterHorizontally
        )
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(dimensionResource(DesignR.dimen.ds_progress_small)),
            strokeWidth = dimensionResource(DesignR.dimen.ds_progress_stroke),
            color = palette.primary
        )
        Text(
            text = stringResource(R.string.account_store_sheet_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = palette.muted
        )
    }
}

@Composable
private fun StoreChoiceEmptyState() {
    Panel {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_panel_padding))
        ) {
            Icon(
                imageVector = Icons.Outlined.Storefront,
                contentDescription = null,
                modifier = Modifier.size(dimensionResource(R.dimen.account_icon_lg)),
                tint = palette.muted
            )
            Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_xs))) {
                Text(
                    text = stringResource(R.string.account_store_sheet_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.ink
                )
                Hint(text = stringResource(R.string.account_store_sheet_empty_hint))
            }
        }
    }
}

@Composable
private fun StoreChoiceList(
    stores: List<StoreOption>,
    currentStoreId: StoreId?,
    pendingStoreId: StoreId?,
    onSelectPending: (StoreId) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = dimensionResource(R.dimen.account_sheet_max_height))
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_item_gap))
    ) {
        itemsIndexed(
            items = stores,
            key = { _, store -> store.id.value },
            contentType = { _, _ -> STORE_OPTION_CONTENT_TYPE }
        ) { index, store ->
            StoreOptionRow(
                index = index + 1,
                store = store,
                isCurrent = store.id == currentStoreId,
                isPending = store.id == pendingStoreId,
                onClick = { onSelectPending(store.id) }
            )
        }
    }
}

@Composable
private fun StoreOptionRow(
    index: Int,
    store: StoreOption,
    isCurrent: Boolean,
    isPending: Boolean,
    onClick: () -> Unit
) {
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val address = nonBlankOrNull(store.address)
    val hours = nonBlankOrNull(store.hours)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = dimensionResource(DesignR.dimen.ds_touch))
            .selectable(
                selected = isPending,
                role = Role.RadioButton,
                onClick = onClick
            ),
        shape = MaterialTheme.shapes.small,
        color = if (isPending) palette.primarySoft else palette.bg,
        border = BorderStroke(
            width = lineWidth,
            color = if (isPending) palette.primary else palette.line
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(dimensionResource(DesignR.dimen.ds_panel_padding)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_item_gap))
        ) {
            Box(
                modifier = Modifier
                    .size(dimensionResource(R.dimen.account_store_index_size))
                    .background(color = palette.brand, shape = CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = index.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.brandInk
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_xs))
            ) {
                Text(
                    text = store.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.ink
                )
                if (address != null) {
                    Text(
                        text = address,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                }
                if (hours != null) {
                    Text(
                        text = hours,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                }
                if (isCurrent) {
                    StoreBadge(
                        text = stringResource(R.string.account_store_sheet_current_badge),
                        tone = StoreBadgeTone.Accent
                    )
                }
            }
            if (isPending) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = stringResource(R.string.account_store_sheet_selected_cd),
                    modifier = Modifier.size(dimensionResource(R.dimen.account_icon_sm)),
                    tint = palette.primary
                )
            }
        }
    }
}

@Composable
private fun StoreChoiceFooter(
    bodyState: StoreSheetBodyState,
    confirmEnabled: Boolean,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onConfirm: () -> Unit
) {
    val gap = dimensionResource(DesignR.dimen.ds_item_gap)
    val dismissLabel = stringResource(
        if (bodyState == StoreSheetBodyState.Empty) {
            R.string.account_store_sheet_close
        } else {
            R.string.account_store_sheet_cancel
        }
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        OutlinedButton(
            onClick = onDismiss,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = dimensionResource(DesignR.dimen.ds_touch)),
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(dimensionResource(DesignR.dimen.ds_line), palette.lineStrong),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.ink)
        ) {
            Text(text = dismissLabel, textAlign = TextAlign.Center)
        }
        when (bodyState) {
            StoreSheetBodyState.Error -> Action(
                title = stringResource(R.string.account_store_sheet_retry),
                onClick = onRetry,
                modifier = Modifier.weight(1f)
            )
            StoreSheetBodyState.List, StoreSheetBodyState.Loading -> Action(
                title = stringResource(R.string.account_store_sheet_confirm),
                onClick = onConfirm,
                modifier = Modifier.weight(1f),
                enabled = confirmEnabled
            )
            StoreSheetBodyState.Empty -> Unit
        }
    }
}
