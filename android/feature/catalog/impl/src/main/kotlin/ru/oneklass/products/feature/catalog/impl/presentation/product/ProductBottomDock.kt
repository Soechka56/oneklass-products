package ru.oneklass.products.feature.catalog.impl.presentation.product

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.Quantity
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.designsystem.format.formatAnnotatedMoney
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.catalog.impl.R
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogDisplayPrice

private const val STACKED_DOCK_FONT_SCALE = 1.25f

@Composable
internal fun ProductBottomDock(
    snapshot: ProductDetailsSnapshot,
    quantityError: String?,
    onQuantityChange: (variantId: String, quantity: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val outerPadH = dimensionResource(DsR.dimen.ds_screen_padding)
    val outerPadV = dimensionResource(R.dimen.product_dock_outer_vertical)
    val innerPadH = dimensionResource(R.dimen.product_dock_padding_h)
    val innerPadV = dimensionResource(R.dimen.product_dock_padding_v)
    val dockGap = dimensionResource(R.dimen.product_dock_gap)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val actionWidth = dimensionResource(R.dimen.product_dock_action_width)
    val stackedBreakpoint = dimensionResource(R.dimen.product_dock_stacked_breakpoint)
    val touchTarget = dimensionResource(DsR.dimen.ds_touch)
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
                verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_compact_gap))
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
                            verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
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
        verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_thin))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_compact_gap))
        ) {
            if (isLocked) {
                CircularProgressIndicator(
                    modifier = Modifier.size(dimensionResource(DsR.dimen.ds_progress_small)),
                    strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke),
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
            is CatalogDisplayPrice.Exact -> Text(
                text = formatAnnotatedMoney(price.money, priceStyle),
                style = priceStyle,
                color = if (price.isFresh) palette.ink else palette.muted,
                maxLines = 2
            )
            is CatalogDisplayPrice.Range -> Text(
                text = MoneyFormatter.formatRange(price.min, price.max),
                style = MaterialTheme.typography.titleMedium,
                color = if (price.isFresh) palette.ink else palette.muted,
                maxLines = 2
            )
            CatalogDisplayPrice.Unconfirmed -> Text(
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
        snapshot.priceDisplay is CatalogDisplayPrice.Range -> stringResource(R.string.product_dock_range_label)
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
            stringResource(R.string.catalog_status_limit_reached)
        quantityControl.confirmedQuantity > 0 && !quantityControl.canIncrease && quantityControl.canDecrease ->
            stringResource(R.string.product_dock_decrease_only_hint)
        else -> null
    }
}

@Composable
private fun ProductDockControlSlot(control: ProductDockControl, onQuantityChange: (String, Int) -> Unit) {
    when (control) {
        is ProductDockControl.DisabledAction -> Action(
            title = stringResource(disabledDockTitleRes(control.reason)),
            onClick = {},
            modifier = Modifier.fillMaxWidth(),
            enabled = false
        )
        is ProductDockControl.QuantityControl -> DockQuantitySlot(
            control = control,
            onQuantityChange = onQuantityChange
        )
    }
}

@Composable
private fun DockQuantitySlot(control: ProductDockControl.QuantityControl, onQuantityChange: (String, Int) -> Unit) {
    val pendingDescription = if (control.confirmedQuantity == 0) {
        stringResource(R.string.product_dock_updating)
    } else {
        stringResource(R.string.product_dock_pending_description, control.confirmedQuantity)
    }
    Quantity(
        count = control.confirmedQuantity,
        onChange = { nextCount ->
            if (isDockQuantityTransitionAllowed(control, nextCount)) {
                onQuantityChange(control.variantId, nextCount)
            }
        },
        modifier = Modifier.fillMaxWidth(),
        available = control.canIncrease,
        enabled = !control.isLocked,
        pending = control.isLocked,
        pendingDescription = pendingDescription
    )
}

private fun isDockQuantityTransitionAllowed(control: ProductDockControl.QuantityControl, nextCount: Int): Boolean {
    if (control.isLocked || nextCount < 0 || nextCount == control.confirmedQuantity) return false
    return if (nextCount > control.confirmedQuantity) control.canIncrease else control.canDecrease
}

private fun disabledDockTitleRes(reason: DockDisabledReason): Int = when (reason) {
    DockDisabledReason.SELECT_VARIANT -> R.string.product_dock_select_variant
    DockDisabledReason.PRICE_PENDING -> R.string.product_dock_price_pending
    DockDisabledReason.ORDERING_DISABLED -> R.string.product_dock_ordering_disabled
    DockDisabledReason.UNAVAILABLE -> R.string.product_dock_unavailable
    DockDisabledReason.AVAILABILITY_UNKNOWN -> R.string.product_dock_availability_unknown
}
