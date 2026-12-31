package ru.oneklass.products

import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import java.util.Collections
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeSettingsTest {
    @Test
    fun firstLaunchDefaultsToSystemTheme() = runTest {
        val settings = ThemeSettings(inMemoryPreferences())

        assertEquals(ThemeMode.SYSTEM, settings.load())
    }

    @Test
    fun unknownStoredValueFallsBackToSystemTheme() = runTest {
        val storage = synchronizedStorage(mapOf("theme_mode" to "legacy_theme"))
        val settings = ThemeSettings(inMemoryPreferences(storage))

        assertEquals(ThemeMode.SYSTEM, settings.load())
    }

    @Test
    fun savedModePersistsAcrossRecreationAndRestart() = runTest {
        val storage = synchronizedStorage()
        val modesToVerify = listOf(ThemeMode.DARK, ThemeMode.LIGHT, ThemeMode.SYSTEM)

        for (mode in modesToVerify) {
            val writer = ThemeSettings(inMemoryPreferences(storage))
            writer.save(mode)

            val restored = ThemeSettings(inMemoryPreferences(storage))
            assertEquals(mode, restored.load())
        }
    }

    @Test
    fun latestSavedModeOverwritesPreviousSelection() = runTest {
        val storage = synchronizedStorage()
        val settings = ThemeSettings(inMemoryPreferences(storage))

        settings.save(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, settings.load())

        settings.save(ThemeMode.LIGHT)
        val afterRestart = ThemeSettings(inMemoryPreferences(storage))
        assertEquals(ThemeMode.LIGHT, afterRestart.load())
    }

    private fun synchronizedStorage(initial: Map<String, String?> = emptyMap()): MutableMap<String, String?> =
        Collections.synchronizedMap(LinkedHashMap(initial))

    private fun inMemoryPreferences(storage: MutableMap<String, String?> = synchronizedStorage()): SharedPreferences =
        mockk {
            every { getString(any(), any()) } answers {
                storage[firstArg()] ?: secondArg<String?>()
            }
            every { edit() } answers {
                val staged = LinkedHashMap<String, String?>()
                mockk<SharedPreferences.Editor>(relaxed = true).also { editor ->
                    every { editor.putString(any(), any()) } answers {
                        staged[firstArg()] = secondArg()
                        editor
                    }
                    every { editor.apply() } answers {
                        storage.putAll(staged)
                    }
                    every { editor.commit() } answers {
                        storage.putAll(staged)
                        true
                    }
                }
            }
        }
}
