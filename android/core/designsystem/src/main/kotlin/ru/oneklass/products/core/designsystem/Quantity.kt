package ru.oneklass.products.core.designsystem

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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette

internal fun nextQuantity(current: Int, delta: Int, available: Boolean = true): Int {
    val count = current.coerceAtLeast(0)
    if (!available && delta > 0) return count
    return (count.toLong() + delta).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
}

/** Stateless кнопка «В корзину» и счётчик «− N +» с зоной нажатия не ниже 48 dp. */
@Composable
fun Quantity(count: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier, available: Boolean = true) {
    val safeCount = count.coerceAtLeast(0)
    val increasedCount = nextQuantity(safeCount, 1, available)
    val canIncrease = increasedCount > safeCount
    val touch = dimensionResource(R.dimen.ds_touch)
    val corner = dimensionResource(R.dimen.ds_control_corner)
    val cardAction = dimensionResource(R.dimen.ds_card_action)
    val shape = RoundedCornerShape(corner)
    val container = modifier.heightIn(min = touch)
    if (safeCount == 0) {
        Box(
            container.clip(shape).clickable(enabled = canIncrease, role = Role.Button) {
                onChange(increasedCount)
            },
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.fillMaxWidth().heightIn(min = cardAction)
                    .background(if (available) palette.addBg else palette.surfaceSoft, shape)
                    .border(
                        dimensionResource(R.dimen.ds_line),
                        if (available) palette.addBorder else palette.line,
                        shape
                    )
                    .padding(dimensionResource(R.dimen.ds_xs)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(if (available) R.string.ds_quantity_add else R.string.ds_quantity_unavailable),
                    color = if (available) palette.addInk else palette.muted,
                    style = StoreType.action,
                    textAlign = TextAlign.Center
                )
            }
        }
    } else {
        Box(container, contentAlignment = Alignment.Center) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = cardAction)
                    .background(palette.primary, shape)
                    .padding(dimensionResource(R.dimen.ds_thin)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StepSymbol(Icons.Outlined.Remove)
                Text(
                    stringResource(R.string.ds_quantity_units, safeCount),
                    Modifier.weight(1f),
                    color = palette.primaryInk,
                    style = StoreType.action,
                    textAlign = TextAlign.Center
                )
                StepSymbol(Icons.Outlined.Add, enabled = canIncrease)
            }
            Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.SpaceBetween) {
                StepTarget(stringResource(R.string.ds_quantity_less), touch, corner) {
                    onChange(nextQuantity(safeCount, -1))
                }
                StepTarget(stringResource(R.string.ds_quantity_more), touch, corner, enabled = canIncrease) {
                    onChange(increasedCount)
                }
            }
        }
    }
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
