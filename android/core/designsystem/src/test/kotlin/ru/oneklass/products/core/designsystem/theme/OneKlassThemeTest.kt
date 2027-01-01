package ru.oneklass.products.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class OneKlassThemeTest {
    private val expectedDimens = mapOf(
        "ds_line" to "1dp",
        "ds_thin" to "2dp",
        "ds_xs" to "4dp",
        "ds_badge_padding_v" to "2dp",
        "ds_badge_radius" to "5dp",
        "ds_badge" to "6dp",
        "ds_compact_gap" to "6dp",
        "ds_badge_padding_h" to "7dp",
        "ds_tag_inset" to "7dp",
        "ds_section_gap" to "8dp",
        "ds_item_gap" to "8dp",
        "ds_control_corner" to "9dp",
        "ds_small_radius" to "10dp",
        "ds_screen_padding" to "12dp",
        "ds_panel_padding" to "12dp",
        "ds_radius" to "14dp",
        "ds_step_icon" to "16dp",
        "ds_progress_small" to "16dp",
        "ds_progress_stroke" to "2dp",
        "ds_nav_icon" to "20dp",
        "ds_step_height" to "26dp",
        "ds_step_width" to "28dp",
        "ds_card_action" to "32dp",
        "ds_touch" to "48dp",
        "ds_nav_bar" to "56dp",
        "ds_breakpoint" to "600dp",
        "ds_caption" to "12sp",
        "ds_label" to "14sp",
        "ds_body" to "16sp",
        "ds_title" to "18sp",
        "ds_heading" to "24sp",
        "ds_code" to "32sp",
        "ds_catalog_name" to "12.5sp",
        "ds_catalog_unit" to "11sp",
        "ds_catalog_cents" to "10sp",
        "ds_catalog_tag" to "9.5sp",
        "ds_catalog_action" to "12sp",
        "ds_catalog_subtitle" to "11.5sp",
        "ds_catalog_control" to "13sp",
        "ds_catalog_search" to "13.5sp",
        "ds_nav_label" to "10.5sp"
    )

    @Test
    fun lightAndDarkPalettesDifferAndPreserveSharedTokens() {
        assertEquals(LightStoreColors, storeColorsFor(dark = false))
        assertEquals(DarkStoreColors, storeColorsFor(dark = true))
        assertEquals(Color(0xFFF5EFE4), LightStoreColors.bg)
        assertEquals(Color(0xFF161310), DarkStoreColors.bg)
        assertEquals(LightStoreColors.scrim, DarkStoreColors.scrim)
        assertEquals(LightStoreColors.primaryInk, DarkStoreColors.primaryInk)

        assertNotEquals(LightStoreColors.bg, DarkStoreColors.bg)
        assertNotEquals(LightStoreColors.surface, DarkStoreColors.surface)
        assertNotEquals(LightStoreColors.ink, DarkStoreColors.ink)
        assertNotEquals(LightStoreColors.primary, DarkStoreColors.primary)
        assertNotEquals(LightStoreColors.brand, DarkStoreColors.brand)
        assertNotEquals(LightStoreColors.danger, DarkStoreColors.danger)
    }

    @Test
    fun colorSchemeMapsLightAndDarkStoreColors() {
        val lightScheme = colorSchemeFor(dark = false)
        val darkScheme = colorSchemeFor(dark = true)

        assertEquals(LightStoreColors.bg, lightScheme.background)
        assertEquals(LightStoreColors.surface, lightScheme.surface)
        assertEquals(LightStoreColors.ink, lightScheme.onBackground)
        assertEquals(LightStoreColors.primary, lightScheme.primary)
        assertEquals(LightStoreColors.brand, lightScheme.secondary)
        assertEquals(LightStoreColors.danger, lightScheme.error)
        assertEquals(LightStoreColors.dangerBg, lightScheme.errorContainer)

        assertEquals(DarkStoreColors.bg, darkScheme.background)
        assertEquals(DarkStoreColors.surface, darkScheme.surface)
        assertEquals(DarkStoreColors.ink, darkScheme.onBackground)
        assertEquals(DarkStoreColors.primary, darkScheme.primary)
        assertEquals(DarkStoreColors.brand, darkScheme.secondary)
        assertEquals(DarkStoreColors.danger, darkScheme.error)
        assertEquals(DarkStoreColors.dangerBg, darkScheme.errorContainer)

        assertNotEquals(lightScheme.background, darkScheme.background)
        assertNotEquals(lightScheme.surface, darkScheme.surface)
        assertNotEquals(lightScheme.primary, darkScheme.primary)
        assertNotEquals(lightScheme.onSurface, darkScheme.onSurface)
    }

    @Test
    fun typographyAndShapeDimensionsMatchExpectedResources() {
        val dimens = readResources("src/main/res/values/dimens.xml", "dimen")
        assertEquals(expectedDimens, dimens)
        assertTrue(File("src/main/res/font/pt_sans.ttc").isFile)
        assertTrue(File("src/main/res/font/pt_sans_regular.xml").isFile)
        assertTrue(File("src/main/res/font/pt_sans_bold.xml").isFile)
        assertTrue(File("src/main/assets/PTSans.txt").isFile)
    }

    private fun readResources(path: String, tag: String): Map<String, String> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path))
        val nodes = document.getElementsByTagName(tag)
        return buildMap {
            for (index in 0 until nodes.length) {
                val element = nodes.item(index) as Element
                put(element.getAttribute("name"), element.textContent.trim())
            }
        }
    }
}
