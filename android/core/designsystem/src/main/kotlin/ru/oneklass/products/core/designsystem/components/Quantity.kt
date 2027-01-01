package ru.oneklass.products.core.designsystem.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import ru.oneklass.products.core.designsystem.R
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette

private const val PENDING_ALPHA = 0.55f

internal fun nextQuantity(current: Int, delta: Int, available: Boolean = true, enabled: Boolean = true): Int {
    val count = current.coerceAtLeast(0)
    return if (!enabled || (!available && delta > 0)) {
        count
    } else {
        (count.toLong() + delta).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }
}

/**
 * Stateless кнопка «В корзину» и счётчик «− N +» с зоной нажатия не ниже 48 dp.
 * Параметр [available] ограничивает только увеличение, а [enabled] и [pending] блокируют оба направления.
 */
@Composable
fun Quantity(
    count: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    available: Boolean = true,
    enabled: Boolean = true,
    pending: Boolean = false,
    pendingDescription: String? = null
) {
    val safeCount = count.coerceAtLeast(0)
    val interactive = enabled && !pending
    val increasedCount = nextQuantity(safeCount, 1, available = available, enabled = interactive)
    val decreasedCount = nextQuantity(safeCount, -1, available = available, enabled = interactive)
    val touch = dimensionResource(R.dimen.ds_touch)
    val resolvedPendingCd = pendingDescription ?: if (safeCount == 0) {
        stringResource(R.string.ds_quantity_updating)
    } else {
        stringResource(R.string.ds_quantity_pending_cd, safeCount)
    }
    val container = modifier
        .heightIn(min = touch)
        .let { base ->
            if (pending) {
                base.clearAndSetSemantics {
                    contentDescription = resolvedPendingCd
                    disabled()
                }
            } else {
                base
            }
        }

    if (safeCount == 0) {
        QuantityAddButton(
            modifier = container,
            available = available,
            canIncrease = interactive && increasedCount > safeCount,
            pending = pending,
            onAdd = { onChange(increasedCount) }
        )
    } else {
        QuantityStepper(
            modifier = container,
            count = safeCount,
            interactive = interactive,
            canIncrease = interactive && increasedCount > safeCount,
            canDecrease = interactive && decreasedCount < safeCount,
            pending = pending,
            onDecrease = { onChange(decreasedCount) },
            onIncrease = { onChange(increasedCount) }
        )
    }
}

@Composable
private fun QuantityAddButton(
    modifier: Modifier,
    available: Boolean,
    canIncrease: Boolean,
    pending: Boolean,
    onAdd: () -> Unit
) {
    val shape = RoundedCornerShape(dimensionResource(R.dimen.ds_control_corner))
    val cardAction = dimensionResource(R.dimen.ds_card_action)
    // При активной записи первого добавления сохраняем вид «В корзину», не подменяя на «Нет в наличии».
    val showAddVisual = available || pending
    val clickModifier = if (pending) {
        modifier.clip(shape)
    } else {
        modifier.clip(shape).clickable(enabled = canIncrease, role = Role.Button, onClick = onAdd)
    }
    Box(clickModifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = cardAction)
                .alpha(if (pending) PENDING_ALPHA else 1f)
                .background(if (showAddVisual) palette.addBg else palette.surfaceSoft, shape)
                .border(
                    dimensionResource(R.dimen.ds_line),
                    if (showAddVisual) palette.addBorder else palette.line,
                    shape
                )
                .padding(dimensionResource(R.dimen.ds_xs)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                stringResource(if (showAddVisual) R.string.ds_quantity_add else R.string.ds_quantity_unavailable),
                color = if (showAddVisual) palette.addInk else palette.muted,
                style = StoreType.action,
                textAlign = TextAlign.Center
            )
        }
        if (pending) {
            PendingIndicator(color = palette.addInk)
        }
    }
}

@Composable
private fun QuantityStepper(
    modifier: Modifier,
    count: Int,
    interactive: Boolean,
    canIncrease: Boolean,
    canDecrease: Boolean,
    pending: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    val touch = dimensionResource(R.dimen.ds_touch)
    val corner = dimensionResource(R.dimen.ds_control_corner)
    val cardAction = dimensionResource(R.dimen.ds_card_action)
    val shape = RoundedCornerShape(corner)
    Box(modifier, contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = cardAction)
                .alpha(if (pending) PENDING_ALPHA else 1f)
                .background(palette.primary, shape)
                .padding(dimensionResource(R.dimen.ds_thin)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StepSymbol(Icons.Outlined.Remove, enabled = canDecrease)
            Text(
                stringResource(R.string.ds_quantity_units, count),
                Modifier.weight(1f),
                color = palette.primaryInk,
                style = StoreType.action,
                textAlign = TextAlign.Center
            )
            StepSymbol(Icons.Outlined.Add, enabled = canIncrease)
        }
        if (interactive) {
            Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.SpaceBetween) {
                StepTarget(
                    description = stringResource(R.string.ds_quantity_less),
                    touch = touch,
                    corner = corner,
                    enabled = canDecrease,
                    onClick = onDecrease
                )
                StepTarget(
                    description = stringResource(R.string.ds_quantity_more),
                    touch = touch,
                    corner = corner,
                    enabled = canIncrease,
                    onClick = onIncrease
                )
            }
        } else if (pending) {
            PendingIndicator(color = palette.primaryInk)
        }
    }
}

@Composable
private fun PendingIndicator(color: Color) {
    CircularProgressIndicator(
        modifier = Modifier.size(dimensionResource(R.dimen.ds_progress_small)),
        color = color,
        strokeWidth = dimensionResource(R.dimen.ds_progress_stroke)
    )
}

@Composable
private fun StepSymbol(icon: ImageVector, enabled: Boolean = true) {
    val width = dimensionResource(R.dimen.ds_step_width)
    val height = dimensionResource(R.dimen.ds_step_height)
    val radius = dimensionResource(R.dimen.ds_tag_inset)
    val iconSize = dimensionResource(R.dimen.ds_step_icon)
    Box(
        Modifier.size(width, height).background(palette.stepBg, RoundedCornerShape(radius)),
        contentAlignment = Alignment.Center
    ) {
        val tint = if (enabled) palette.primaryInk else palette.muted
        Icon(icon, null, Modifier.size(iconSize), tint = tint)
    }
}

@Composable
private fun StepTarget(description: String, touch: Dp, corner: Dp, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.width(touch).fillMaxHeight().clip(RoundedCornerShape(corner))
            .semantics { contentDescription = description }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    )
}

@Composable
private fun QuantityPreviewContent() {
    val gap = dimensionResource(R.dimen.ds_radius)
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.width(dimensionResource(R.dimen.ds_touch) * 4).padding(gap),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            Quantity(count = 0, onChange = {})
            Quantity(count = 2, onChange = {})
            Quantity(count = 0, onChange = {}, available = false)
            Quantity(count = 2, onChange = {}, available = false)
            Quantity(count = 0, onChange = {}, available = false, pending = true)
            Quantity(count = 2, onChange = {}, available = false, pending = true)
        }
    }
}

@Preview(name = "Quantity Light")
@Composable
private fun QuantityLightPreview() {
    OneKlassTheme(dark = false) {
        QuantityPreviewContent()
    }
}

@Preview(name = "Quantity Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun QuantityDarkPreview() {
    OneKlassTheme(dark = true) {
        QuantityPreviewContent()
    }
}
