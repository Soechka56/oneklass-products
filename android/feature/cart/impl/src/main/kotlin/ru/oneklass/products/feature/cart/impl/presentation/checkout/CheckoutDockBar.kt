package ru.oneklass.products.feature.cart.impl.presentation.checkout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.cart.impl.R

private const val LIGHT_LUMINANCE_THRESHOLD = 0.5f
private const val NARROW_DOCK_WIDTH_DP = 360
private const val LARGE_FONT_SCALE = 1.3f

@Composable
internal fun CheckoutDockBar(
    dockState: CheckoutDockState,
    onIntent: (CheckoutIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val isLight = palette.bg.luminance() >= LIGHT_LUMINANCE_THRESHOLD
    // Токенов dock* нет в StoreColors: подбираем контрастную эспрессо-поверхность из текущей палитры.
    val dockBg = if (isLight) palette.ink else palette.surfaceSoft
    val dockInk = if (isLight) palette.surface else palette.ink
    val dockBorder = if (isLight) {
        null
    } else {
        BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.lineStrong)
    }
    val summaryLabel = stringResource(dockSummaryLabelRes(dockState.action))
    val buttonLabel = stringResource(dockButtonLabelRes(dockState.action))
    val totalValue = dockState.totalText ?: stringResource(R.string.checkout_summary_missing)
    // union(navigationBars, ime) не удваивает нижний отступ при открытой клавиатуре и учитывает consumed insets.
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(
                horizontal = dimensionResource(DsR.dimen.ds_screen_padding),
                vertical = dimensionResource(DsR.dimen.ds_item_gap)
            )
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(dimensionResource(DsR.dimen.ds_radius)),
            color = dockBg,
            contentColor = dockInk,
            border = dockBorder
        ) {
            CheckoutDockContent(
                summaryLabel = summaryLabel,
                totalValue = totalValue,
                buttonLabel = buttonLabel,
                dockInk = dockInk,
                isLightTheme = isLight,
                dockState = dockState,
                onIntent = onIntent
            )
        }
    }
}

@Composable
private fun CheckoutDockContent(
    summaryLabel: String,
    totalValue: String,
    buttonLabel: String,
    dockInk: Color,
    isLightTheme: Boolean,
    dockState: CheckoutDockState,
    onIntent: (CheckoutIntent) -> Unit
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = dimensionResource(R.dimen.checkout_dock_padding_h),
                vertical = dimensionResource(R.dimen.checkout_dock_padding_v)
            )
    ) {
        val stackVertically = maxWidth < NARROW_DOCK_WIDTH_DP.dp || fontScale >= LARGE_FONT_SCALE
        val gap = dimensionResource(DsR.dimen.ds_item_gap)
        if (stackVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                DockSummaryText(label = summaryLabel, total = totalValue, color = dockInk)
                DockActionButton(
                    label = buttonLabel,
                    enabled = dockState.enabled,
                    showProgress = dockState.showProgress,
                    isLightTheme = isLightTheme,
                    onClick = { dispatchDockAction(dockState, onIntent) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                DockSummaryText(
                    label = summaryLabel,
                    total = totalValue,
                    color = dockInk,
                    modifier = Modifier.weight(1f)
                )
                DockActionButton(
                    label = buttonLabel,
                    enabled = dockState.enabled,
                    showProgress = dockState.showProgress,
                    isLightTheme = isLightTheme,
                    onClick = { dispatchDockAction(dockState, onIntent) }
                )
            }
        }
    }
}

private fun dockSummaryLabelRes(action: CheckoutDockAction): Int = when (action) {
    CheckoutDockAction.RETURN_TO_CART -> R.string.checkout_dock_review_label
    CheckoutDockAction.VERIFY_RESULT -> R.string.checkout_dock_verifying_label
    CheckoutDockAction.OPEN_ORDER -> R.string.checkout_dock_confirmed_label
    CheckoutDockAction.SUBMIT,
    CheckoutDockAction.SUBMITTING
    -> R.string.checkout_dock_total_label
}

private fun dockButtonLabelRes(action: CheckoutDockAction): Int = when (action) {
    CheckoutDockAction.SUBMIT -> R.string.checkout_dock_submit
    CheckoutDockAction.SUBMITTING -> R.string.checkout_dock_submitting
    CheckoutDockAction.VERIFY_RESULT -> R.string.checkout_dock_verify_result
    CheckoutDockAction.RETURN_TO_CART -> R.string.checkout_dock_return_cart
    CheckoutDockAction.OPEN_ORDER -> R.string.checkout_dock_open_order
}

private fun dispatchDockAction(dockState: CheckoutDockState, onIntent: (CheckoutIntent) -> Unit) {
    if (!dockState.enabled) return
    when (dockState.action) {
        CheckoutDockAction.SUBMIT -> onIntent(CheckoutIntent.SubmitOrder)
        CheckoutDockAction.VERIFY_RESULT -> onIntent(CheckoutIntent.VerifyOrderResult)
        CheckoutDockAction.RETURN_TO_CART -> onIntent(CheckoutIntent.ReturnToCart)
        CheckoutDockAction.OPEN_ORDER -> onIntent(CheckoutIntent.OpenConfirmedOrder)
        CheckoutDockAction.SUBMITTING -> Unit
    }
}

@Composable
private fun DockSummaryText(label: String, total: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = StoreType.unit,
            color = color
        )
        Text(
            text = total,
            style = MaterialTheme.typography.titleMedium,
            color = color
        )
    }
}

@Composable
private fun DockActionButton(
    label: String,
    enabled: Boolean,
    showProgress: Boolean,
    isLightTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val corner = dimensionResource(DsR.dimen.ds_control_corner)
    val shape = RoundedCornerShape(corner)
    val bg = when {
        enabled -> palette.brand
        isLightTheme -> palette.surfaceTint
        else -> palette.bg
    }
    val ink = if (enabled) palette.brandInk else palette.muted
    val border = if (!enabled && !isLightTheme) {
        BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.lineStrong)
    } else {
        null
    }
    Surface(
        modifier = modifier
            .heightIn(min = dimensionResource(DsR.dimen.ds_touch))
            .clip(shape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    if (enabled) onClick()
                }
            ),
        shape = shape,
        color = bg,
        contentColor = ink,
        border = border
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = dimensionResource(R.dimen.checkout_dock_button_padding_h),
                vertical = dimensionResource(DsR.dimen.ds_item_gap)
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (showProgress) {
                CircularProgressIndicator(
                    modifier = Modifier.size(dimensionResource(DsR.dimen.ds_progress_small)),
                    strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke),
                    color = ink
                )
                Spacer(modifier = Modifier.width(dimensionResource(DsR.dimen.ds_item_gap)))
            }
            Text(
                text = label,
                style = StoreType.control,
                color = ink,
                textAlign = TextAlign.Center
            )
        }
    }
}
