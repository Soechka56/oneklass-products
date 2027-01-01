package ru.oneklass.products.feature.catalog.impl.presentation.product

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import ru.oneklass.products.core.designsystem.Action
import ru.oneklass.products.core.designsystem.Quantity
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.impl.R

private const val SUPERSCRIPT_FONT_RATIO = 0.65f
private const val PENDING_ALPHA = 0.55f
private const val STACKED_DOCK_FONT_SCALE = 1.25f

@Composable
internal fun ProductBottomDock(
    snapshot: ProductDetailsSnapshot,
    quantityError: String?,
    onQuantityChange: (variantId: String, quantity: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val outerPadH = dimensionResource(R.dimen.product_screen_padding)
    val outerPadV = dimensionResource(R.dimen.product_dock_outer_vertical)
    val innerPadH = dimensionResource(R.dimen.product_dock_padding_h)
    val innerPadV = dimensionResource(R.dimen.product_dock_padding_v)
    val dockGap = dimensionResource(R.dimen.product_dock_gap)
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val actionWidth = dimensionResource(R.dimen.product_dock_action_width)
    val stackedBreakpoint = dimensionResource(R.dimen.product_dock_stacked_breakpoint)
    val touchTarget = dimensionResource(DesignR.dimen.ds_touch)
    val insets = WindowInsets.navigationBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
    val fontScale = LocalDensity.current.fontScale

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(insets)
            .padding(horizontal = outerPadH, vertical = outerPadV)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = palette.surface,
            border = BorderStroke(lineWidth, palette.lineStrong),
            shadowElevation = dimensionResource(R.dimen.product_dock_elevation)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = innerPadH, vertical = innerPadV),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.product_compact_gap))
            ) {
                if (!quantityError.isNullOrBlank()) {
                    Text(
                        text = quantityError,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.danger
                    )
                }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val stackVertically = fontScale > STACKED_DOCK_FONT_SCALE || maxWidth < stackedBreakpoint
                    if (stackVertically) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.product_item_gap))
                        ) {
                            ProductDockSummary(snapshot = snapshot, modifier = Modifier.fillMaxWidth())
                            Box(
                                modifier = Modifier.fillMaxWidth().heightIn(min = touchTarget),
                                contentAlignment = Alignment.Center
                            ) {
                                ProductDockControlSlot(
                                    control = snapshot.dockControl,
                                    onQuantityChange = onQuantityChange
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(dockGap)
                        ) {
                            ProductDockSummary(snapshot = snapshot, modifier = Modifier.weight(1f))
                            Box(
                                modifier = Modifier.width(actionWidth).heightIn(min = touchTarget),
                                contentAlignment = Alignment.Center
                            ) {
                                ProductDockControlSlot(
                                    control = snapshot.dockControl,
                                    onQuantityChange = onQuantityChange
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductDockSummary(snapshot: ProductDetailsSnapshot, modifier: Modifier = Modifier) {
    val control = snapshot.dockControl
    val isLocked = (control as? ProductDockControl.QuantityControl)?.isLocked == true
    val subtitle = dockSubtitleText(snapshot, isLocked)
    val priceStyle = MaterialTheme.typography.titleLarge

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_thin))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.product_compact_gap))
        ) {
            if (isLocked) {
                CircularProgressIndicator(
                    modifier = Modifier.size(dimensionResource(R.dimen.product_progress_small)),
                    strokeWidth = dimensionResource(R.dimen.product_progress_stroke),
                    color = palette.primary
                )
            }
            Text(
                text = subtitle,
                style = StoreType.subtitle,
                color = palette.muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        when (val price = snapshot.priceDisplay) {
            is ProductPriceDisplay.Exact -> Text(
                text = formatAnnotatedMoney(price.money, priceStyle),
                style = priceStyle,
                color = if (price.isFresh) palette.ink else palette.muted,
                maxLines = 2
            )
            is ProductPriceDisplay.Range -> Text(
                text = stringResource(
                    R.string.product_price_range,
                    ProductMoneyFormatter.formatPlain(price.min),
                    ProductMoneyFormatter.formatPlain(price.max)
                ),
                style = MaterialTheme.typography.titleMedium,
                color = palette.ink,
                maxLines = 2
            )
            ProductPriceDisplay.Unconfirmed -> Text(
                text = stringResource(R.string.product_price_unconfirmed),
                style = MaterialTheme.typography.titleMedium,
                color = palette.muted,
                maxLines = 2
            )
        }
        val extraHint = dockHelperHint(control)
        if (extraHint != null) {
            Text(
                text = extraHint,
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted,
                maxLines = 2
            )
        }
    }
}

@Composable
private fun dockSubtitleText(snapshot: ProductDetailsSnapshot, isLocked: Boolean): String {
    if (isLocked) return stringResource(R.string.product_dock_updating)
    val unitLabel = snapshot.normalizedInfo.unitLabel
    val variantName = snapshot.effectiveVariant?.name?.trim()?.takeIf { it.isNotEmpty() }
    return when {
        snapshot.priceDisplay is ProductPriceDisplay.Range -> stringResource(R.string.product_dock_range_label)
        variantName != null && unitLabel != null ->
            stringResource(R.string.product_dock_summary_variant_and_unit, variantName, unitLabel)
        variantName != null -> variantName
        unitLabel != null -> stringResource(R.string.product_price_per_unit, unitLabel)
        snapshot.effectiveVariant != null -> stringResource(R.string.product_dock_selected_price)
        else -> stringResource(R.string.product_dock_summary_price)
    }
}

@Composable
private fun dockHelperHint(control: ProductDockControl): String? {
    val quantityControl = control as? ProductDockControl.QuantityControl ?: return null
    return when {
        quantityControl.isLocked -> null
        quantityControl.isLimitReached && quantityControl.confirmedQuantity > 0 ->
            stringResource(R.string.product_stock_limit_reached)
        quantityControl.confirmedQuantity > 0 && !quantityControl.canIncrease && quantityControl.canDecrease ->
            stringResource(R.string.product_dock_decrease_only_hint)
        else -> null
    }
}

@Composable
private fun ProductDockControlSlot(control: ProductDockControl, onQuantityChange: (String, Int) -> Unit) {
    when (control) {
        is ProductDockControl.DisabledAction -> {
            val titleRes = when (control.reason) {
                DockDisabledReason.SELECT_VARIANT -> R.string.product_dock_select_variant
                DockDisabledReason.PRICE_PENDING -> R.string.product_dock_price_pending
                DockDisabledReason.UNAVAILABLE -> R.string.product_dock_unavailable
                DockDisabledReason.AVAILABILITY_UNKNOWN -> R.string.product_dock_availability_unknown
            }
            Action(
                title = stringResource(titleRes),
                onClick = {},
                modifier = Modifier.fillMaxWidth(),
                enabled = false
            )
        }
        is ProductDockControl.QuantityControl -> if (control.isLocked) {
            LockedQuantityControl(control = control)
        } else {
            InteractiveQuantityControl(control = control, onQuantityChange = onQuantityChange)
        }
    }
}

@Composable
private fun LockedQuantityControl(control: ProductDockControl.QuantityControl) {
    val pendingDescription = if (control.confirmedQuantity == 0) {
        stringResource(R.string.product_dock_updating)
    } else {
        stringResource(R.string.product_dock_pending_description, control.confirmedQuantity)
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = pendingDescription
                disabled()
            }
            .alpha(PENDING_ALPHA)
    ) {
        // Блокируем оба направления во время записи без копирования компонента Quantity.
        Quantity(
            count = control.confirmedQuantity,
            onChange = {},
            modifier = Modifier.fillMaxWidth(),
            available = control.canIncrease
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.forEach { it.consume() }
                            if (event.changes.none { it.pressed }) break
                        }
                    }
                }
        )
    }
}

@Composable
private fun InteractiveQuantityControl(
    control: ProductDockControl.QuantityControl,
    onQuantityChange: (String, Int) -> Unit
) {
    Quantity(
        count = control.confirmedQuantity,
        onChange = { nextCount ->
            val isIncrease = nextCount > control.confirmedQuantity
            val isDecrease = nextCount < control.confirmedQuantity
            val allowed = (isIncrease && control.canIncrease) || (isDecrease && control.canDecrease)
            if (allowed && nextCount >= 0) {
                onQuantityChange(control.variantId, nextCount)
            }
        },
        modifier = Modifier.fillMaxWidth(),
        available = control.canIncrease
    )
}

internal fun formatAnnotatedMoney(money: Money, baseStyle: TextStyle): AnnotatedString {
    val parts = ProductMoneyFormatter.formatParts(money)
    if (!parts.supportsSuperscript) {
        return AnnotatedString(parts.toPlainString())
    }
    return buildAnnotatedString {
        append(parts.sign)
        append(parts.integerPart)
        withStyle(
            SpanStyle(
                fontSize = baseStyle.fontSize * SUPERSCRIPT_FONT_RATIO,
                baselineShift = BaselineShift.Superscript
            )
        ) {
            append(',')
            append(parts.fractionPart)
        }
        append('\u00A0')
        append(parts.currencyLabel)
    }
}
