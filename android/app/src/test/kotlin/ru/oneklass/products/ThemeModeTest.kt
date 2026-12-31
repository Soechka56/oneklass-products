package ru.oneklass.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModeTest {
    @Test
    fun firstLaunchAndUnknownKeysFollowSystem() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey("old"))
        assertTrue(ThemeMode.SYSTEM.isDark(systemDark = true))
        assertFalse(ThemeMode.SYSTEM.isDark(systemDark = false))
    }

    @Test
    fun explicitChoiceOverridesSystemInBothDirections() {
        assertTrue(ThemeMode.fromKey("dark").isDark(systemDark = false))
        assertFalse(ThemeMode.fromKey("light").isDark(systemDark = true))
    }

    @Test
    fun everySavedModeCanBeRestored() {
        for (mode in ThemeMode.entries) {
            assertEquals(mode, ThemeMode.fromKey(mode.key))
        }
    }
}
