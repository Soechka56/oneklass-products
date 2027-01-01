package ru.oneklass.products.feature.stock.impl.presentation.inventory

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class InventoryResourcesTest {
    @Test
    fun `all inventory resources use inventory prefix and non-empty values`() {
        val strings = readResources("src/main/res/values/inventory_strings.xml", "string")
        val dimens = readResources("src/main/res/values/inventory_dimens.xml", "dimen")

        assertTrue(strings.isNotEmpty())
        assertTrue(dimens.isNotEmpty())
        strings.forEach { (name, value) ->
            assertTrue("String resource must start with inventory_: $name", name.startsWith("inventory_"))
            assertTrue("String resource must not be blank: $name", value.isNotBlank())
        }
        dimens.forEach { (name, value) ->
            assertTrue("Dimen resource must start with inventory_: $name", name.startsWith("inventory_"))
            assertTrue("Dimen resource must not be blank: $name", value.isNotBlank())
        }
    }

    @Test
    fun `distinct labels exist for zero unknown stale unavailable and expiry states`() {
        val strings = readResources("src/main/res/values/inventory_strings.xml", "string")
        val zero = strings.getValue("inventory_quantity_zero_label")
        val unknown = strings.getValue("inventory_quantity_unknown")
        val stale = strings.getValue("inventory_details_stale_value")
        val unavailable = strings.getValue("inventory_position_unavailable_badge")

        assertEquals(4, setOf(zero, unknown, stale, unavailable).size)

        val valid = strings.getValue("inventory_batch_status_valid")
        val today = strings.getValue("inventory_batch_status_expires_today")
        val expired = strings.getValue("inventory_batch_status_expired")
        val expiryUnknown = strings.getValue("inventory_batch_status_unknown")

        assertEquals(4, setOf(valid, today, expired, expiryUnknown).size)
        assertNotEquals(
            strings.getValue("inventory_batches_unsupported_title"),
            strings.getValue("inventory_batches_empty_title")
        )
    }

    private fun readResources(path: String, tag: String): Map<String, String> {
        val file = File(path)
        assertTrue("Missing resource file: ${file.path}", file.isFile)
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = document.getElementsByTagName(tag)
        return buildMap {
            for (index in 0 until nodes.length) {
                val element = nodes.item(index) as Element
                val name = element.getAttribute("name")
                assertTrue("Duplicate resource name: $name", !containsKey(name))
                put(name, element.textContent.trim())
            }
        }
    }
}
