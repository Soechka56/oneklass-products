package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import ru.oneklass.products.core.designsystem.theme.palette

@Immutable
internal data class CustomerOrderToneColors(val container: Color, val content: Color, val border: Color)

@Composable
internal fun toneColorsFor(tone: CustomerOrderTone): CustomerOrderToneColors = when (tone) {
    // Для нейтрального статуса берём surface, чтобы контраст muted-текста держался выше 4.5:1.
    CustomerOrderTone.NEUTRAL -> CustomerOrderToneColors(
        container = palette.surface,
        content = palette.muted,
        border = palette.lineStrong
    )
    CustomerOrderTone.INFO -> CustomerOrderToneColors(
        container = palette.surfaceTint,
        content = palette.ink,
        border = palette.lineStrong
    )
    CustomerOrderTone.WARNING -> CustomerOrderToneColors(
        container = palette.addBg,
        content = palette.addInk,
        border = palette.addBorder
    )
    CustomerOrderTone.SUCCESS -> CustomerOrderToneColors(
        container = palette.surfaceSoft,
        content = palette.ink,
        border = palette.lineStrong
    )
    CustomerOrderTone.DANGER -> CustomerOrderToneColors(
        container = palette.dangerBg,
        content = palette.danger,
        border = palette.danger
    )
}
