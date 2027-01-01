package ru.oneklass.products.core.designsystem.layout

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class WindowLayoutTest {
    @Test
    fun widthsBelowBreakpointReturnCompact() {
        assertEquals(WindowLayout.Compact, windowLayoutFor(320.dp))
        assertEquals(WindowLayout.Compact, windowLayoutFor(599.dp))
        assertEquals(WindowLayout.Compact, windowLayoutFor(599.9.dp))
    }

    @Test
    fun widthsAtOrAboveBreakpointReturnWide() {
        assertEquals(WindowLayout.Wide, windowLayoutFor(600.dp))
        assertEquals(WindowLayout.Wide, windowLayoutFor(840.dp))
        assertEquals(WindowLayout.Wide, windowLayoutFor(1200.dp))
    }

    @Test
    fun unspecifiedWidthReturnsCompact() {
        assertEquals(WindowLayout.Compact, windowLayoutFor(Dp.Unspecified))
    }
}
