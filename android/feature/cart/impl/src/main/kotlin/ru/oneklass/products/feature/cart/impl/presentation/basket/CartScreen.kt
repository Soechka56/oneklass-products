package ru.oneklass.products.feature.cart.impl.presentation.basket

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.layout.WindowLayout
import ru.oneklass.products.core.designsystem.layout.windowLayoutFor
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.cart.impl.R

private const val WIDE_LEFT_WEIGHT = 1.08f
private const val WIDE_RIGHT_WEIGHT = 0.92f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CartScreen(state: CartUiState, onIntent: (CartIntent) -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        if (state.lines.isEmpty()) {
            CartEmptyContent(
                screenErrorMessage = state.screenErrorMessage,
                onIntent = onIntent
            )
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    val layout = windowLayoutFor(maxWidth)
                    if (layout == WindowLayout.Wide) {
                        CartWideContent(state = state, onIntent = onIntent)
                    } else {
                        CartCompactContent(state = state, onIntent = onIntent)
                    }
                }

                CartStickyDock(
                    state = state,
                    onIntent = onIntent
                )
            }
        }
    }

    if (state.isClearConfirmationVisible && state.lines.isNotEmpty()) {
        ClearCartConfirmationDialog(
            onConfirm = { onIntent(CartIntent.ConfirmClearCart) },
            onDismiss = { onIntent(CartIntent.DismissClearCart) }
        )
    }

    val changes = state.changesSheet
    if (changes != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                if (!changes.isSubmitting) {
                    onIntent(CartIntent.DismissChanges)
                }
            },
            sheetState = sheetState,
            dragHandle = null,
            containerColor = palette.surface
        ) {
            CartChangesSheet(
                state = changes,
                onIntent = onIntent
            )
        }
    }
}

@Composable
private fun CartEmptyContent(screenErrorMessage: String?, onIntent: (CartIntent) -> Unit) {
    val padding = dimensionResource(DesignR.dimen.ds_screen_padding)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(padding)
    ) {
        CartHeading(itemCount = null)
        if (!screenErrorMessage.isNullOrBlank()) {
            CartScreenErrorBanner(message = screenErrorMessage)
        }
        Panel {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = dimensionResource(R.dimen.basket_empty_padding_v)),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_item_gap))
            ) {
                Image(
                    painter = painterResource(R.drawable.basket_empty_cart),
                    contentDescription = stringResource(R.string.basket_empty_image_cd),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.height(dimensionResource(R.dimen.basket_empty_art_height))
                )
                Text(
                    text = stringResource(R.string.basket_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.ink,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(R.string.basket_empty_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = dimensionResource(R.dimen.basket_empty_subtitle_max))
                )
                Spacer(modifier = Modifier.height(dimensionResource(DesignR.dimen.ds_xs)))
                Action(
                    title = stringResource(R.string.basket_empty_cta),
                    onClick = { onIntent(CartIntent.NavigateToCatalog) }
                )
            }
        }
    }
}

@Composable
private fun CartCompactContent(state: CartUiState, onIntent: (CartIntent) -> Unit) {
    val padding = dimensionResource(DesignR.dimen.ds_screen_padding)
    val gap = dimensionResource(DesignR.dimen.ds_section_gap)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(padding),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        item(key = "header", contentType = "header") {
            CartHeading(itemCount = state.summary.itemCount)
        }
        val screenError = state.screenErrorMessage?.takeIf { it.isNotBlank() }
        if (screenError != null) {
            item(key = "screen_error", contentType = "error") {
                CartScreenErrorBanner(message = screenError)
            }
        }
        item(key = "fulfillment", contentType = "fulfillment") {
            CartFulfillmentPanel(
                fulfillment = state.fulfillment,
                capabilities = state.capabilities,
                isClearingCart = state.isClearingCart,
                onIntent = onIntent
            )
        }
        cartLinesSectionItems(state = state, onIntent = onIntent)
        if (!state.summary.promoLabel.isNullOrBlank() || !state.summary.promoNotice.isNullOrBlank()) {
            item(key = "promo_info", contentType = "promo") {
                CartPromoInfoPanel(summary = state.summary)
            }
        }
        item(key = "summary", contentType = "summary") {
            CartSummaryPanel(
                summary = state.summary,
                fulfillmentType = state.fulfillment.selected
            )
        }
    }
}

@Composable
private fun CartWideContent(state: CartUiState, onIntent: (CartIntent) -> Unit) {
    val padding = dimensionResource(DesignR.dimen.ds_screen_padding)
    val sectionGap = dimensionResource(DesignR.dimen.ds_section_gap)
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = padding),
        horizontalArrangement = Arrangement.spacedBy(padding)
    ) {
        LazyColumn(
            modifier = Modifier
                .weight(WIDE_LEFT_WEIGHT)
                .fillMaxHeight(),
            contentPadding = PaddingValues(vertical = padding),
            verticalArrangement = Arrangement.spacedBy(sectionGap)
        ) {
            item(key = "header", contentType = "header") {
                CartHeading(itemCount = state.summary.itemCount)
            }
            val screenError = state.screenErrorMessage?.takeIf { it.isNotBlank() }
            if (screenError != null) {
                item(key = "screen_error", contentType = "error") {
                    CartScreenErrorBanner(message = screenError)
                }
            }
            item(key = "fulfillment", contentType = "fulfillment") {
                CartFulfillmentPanel(
                    fulfillment = state.fulfillment,
                    capabilities = state.capabilities,
                    isClearingCart = state.isClearingCart,
                    onIntent = onIntent
                )
            }
            cartLinesSectionItems(state = state, onIntent = onIntent)
        }

        Column(
            modifier = Modifier
                .weight(WIDE_RIGHT_WEIGHT)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(vertical = padding),
            verticalArrangement = Arrangement.spacedBy(sectionGap)
        ) {
            if (!state.summary.promoLabel.isNullOrBlank() || !state.summary.promoNotice.isNullOrBlank()) {
                CartPromoInfoPanel(summary = state.summary)
            }
            CartSummaryPanel(
                summary = state.summary,
                fulfillmentType = state.fulfillment.selected
            )
        }
    }
}

private fun LazyListScope.cartLinesSectionItems(state: CartUiState, onIntent: (CartIntent) -> Unit) {
    item(key = "lines_header", contentType = "lines_header") {
        val clearVisible = state.capabilities.canClearCart
        val clearEnabled = canClearCart(state)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = dimensionResource(DesignR.dimen.ds_xs)),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.basket_order_section_title),
                style = MaterialTheme.typography.titleMedium,
                color = palette.ink,
                modifier = Modifier.semantics { heading() }
            )
            if (clearVisible) {
                TextButton(
                    onClick = {
                        if (clearEnabled) {
                            onIntent(CartIntent.RequestClearCart)
                        }
                    },
                    enabled = clearEnabled,
                    modifier = Modifier.heightIn(min = dimensionResource(DesignR.dimen.ds_touch))
                ) {
                    Text(
                        text = stringResource(R.string.basket_clear_action),
                        style = MaterialTheme.typography.labelMedium.copy(
                            textDecoration = TextDecoration.Underline
                        ),
                        color = if (clearEnabled) palette.muted else palette.lineStrong
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(dimensionResource(DesignR.dimen.ds_touch)))
            }
        }
    }
    // Ключ строго по lineId, чтобы строки одного товара с разными вариантами не смешивались.
    items(
        items = state.lines,
        key = { line -> line.lineId },
        contentType = { _ -> "cart_line" }
    ) { line ->
        Panel {
            CartLineRow(
                line = line,
                onIntent = onIntent,
                canEditLines = state.capabilities.canEditLines,
                isClearingCart = state.isClearingCart
            )
        }
    }
}

@Composable
private fun CartHeading(itemCount: Int?) {
    Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_thin))) {
        Text(
            text = stringResource(R.string.basket_title),
            style = MaterialTheme.typography.headlineSmall,
            color = palette.ink,
            modifier = Modifier.semantics { heading() }
        )
        if (itemCount != null) {
            Text(
                text = pluralStringResource(R.plurals.basket_items_count, itemCount, itemCount),
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted
            )
        }
    }
}

@Composable
private fun CartScreenErrorBanner(message: String) {
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val shape = RoundedCornerShape(dimensionResource(DesignR.dimen.ds_small_radius))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.dangerBg, shape)
            .border(lineWidth, palette.danger, shape)
            .padding(dimensionResource(R.dimen.basket_error_banner_padding)),
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_item_gap)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = palette.danger,
            modifier = Modifier.size(dimensionResource(R.dimen.basket_inline_icon))
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = palette.danger
        )
    }
}

@Composable
private fun ClearCartConfirmationDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        titleContentColor = palette.ink,
        textContentColor = palette.muted,
        title = {
            Text(
                text = stringResource(R.string.basket_clear_dialog_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Text(
                text = stringResource(R.string.basket_clear_dialog_message),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.heightIn(min = dimensionResource(DesignR.dimen.ds_touch))
            ) {
                Text(
                    text = stringResource(R.string.basket_clear_dialog_confirm),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.danger
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = dimensionResource(DesignR.dimen.ds_touch))
            ) {
                Text(
                    text = stringResource(R.string.basket_clear_dialog_cancel),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.ink
                )
            }
        }
    )
}
