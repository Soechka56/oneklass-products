package ru.oneklass.products.core.designsystem.layout

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified

// Локальная константа, так как ds_breakpoint отсутствует в dimens.xml ветки main.
private const val WIDE_LAYOUT_MIN_WIDTH_DP = 600

/** Класс ширины окна: [Compact] для ширины < 600 dp и [Wide] для ширины >= 600 dp. */
enum class WindowLayout {
    Compact,
    Wide
}

/** Возвращает класс ширины окна для значения [width] в dp; для [Dp.Unspecified] возвращает [WindowLayout.Compact]. */
fun windowLayoutFor(width: Dp): WindowLayout =
    // Проверяем isSpecified: Dp.Unspecified.compareTo(...) возвращает 0 или 1, из-за чего >= дал бы Wide.
    if (width.isSpecified && width >= WIDE_LAYOUT_MIN_WIDTH_DP.dp) {
        WindowLayout.Wide
    } else {
        WindowLayout.Compact
    }
