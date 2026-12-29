package ru.oneklass.products.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Семантические цвета витрины для текущего светлого или тёмного режима. */
@ConsistentCopyVisibility
@Immutable
data class StoreColors internal constructor(
    val bg: Color,
    val surface: Color,
    val surfaceSoft: Color,
    val surfaceTint: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val lineStrong: Color,
    val brand: Color,
    val brandInk: Color,
    val primary: Color,
    val primaryInk: Color,
    val primarySoft: Color,
    val addBg: Color,
    val addBorder: Color,
    val addInk: Color,
    val stepBg: Color,
    val danger: Color,
    val dangerBg: Color,
    val scrim: Color
)

val LightStoreColors = StoreColors(
    bg = Color(0xFFF5EFE4),
    surface = Color(0xFFFFFDF8),
    surfaceSoft = Color(0xFFEAE2D2),
    surfaceTint = Color(0xFFF2EADB),
    ink = Color(0xFF221A12),
    muted = Color(0xFF766A5B),
    line = Color(0xFFE4DAC8),
    lineStrong = Color(0xFFCFC2AB),
    brand = Color(0xFFFFDA29),
    brandInk = Color(0xFF221904),
    primary = Color(0xFFD6151C),
    primaryInk = Color(0xFFFFFFFF),
    primarySoft = Color(0xFFFDEAEA),
    addBg = Color(0xFFFFF4C4),
    addBorder = Color(0xFFE7C858),
    addInk = Color(0xFF241A03),
    stepBg = Color(0x33FFFFFF),
    danger = Color(0xFFC4141B),
    dangerBg = Color(0xFFFDE7E8),
    scrim = Color(0x66241B13)
)

val DarkStoreColors = StoreColors(
    bg = Color(0xFF161310),
    surface = Color(0xFF211D18),
    surfaceSoft = Color(0xFF2C261F),
    surfaceTint = Color(0xFF28221B),
    ink = Color(0xFFF5EFE3),
    muted = Color(0xFFADA191),
    line = Color(0xFF342D24),
    lineStrong = Color(0xFF494034),
    brand = Color(0xFFF0C932),
    brandInk = Color(0xFF1F1704),
    primary = Color(0xFFE84C42),
    primaryInk = Color(0xFFFFFFFF),
    primarySoft = Color(0xFF3A1D1C),
    addBg = Color(0xFF332915),
    addBorder = Color(0xFF6B5622),
    addInk = Color(0xFFF5D358),
    stepBg = Color(0x33FFFFFF),
    danger = Color(0xFFFF8E88),
    dangerBg = Color(0xFF3B191B),
    scrim = Color(0x66241B13)
)

internal fun storeColorsFor(dark: Boolean): StoreColors = if (dark) DarkStoreColors else LightStoreColors
