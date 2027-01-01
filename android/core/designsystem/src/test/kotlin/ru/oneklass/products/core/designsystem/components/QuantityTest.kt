package ru.oneklass.products.core.designsystem.components

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class QuantityTest {
    @Test
    fun nextQuantityIncrementsAndClampsAtZero() {
        assertEquals(1, nextQuantity(current = 0, delta = 1))
        assertEquals(3, nextQuantity(current = 2, delta = 1))
        assertEquals(1, nextQuantity(current = 2, delta = -1))
        assertEquals(0, nextQuantity(current = 1, delta = -1))
        assertEquals(0, nextQuantity(current = 0, delta = -1))
        assertEquals(0, nextQuantity(current = -3, delta = -1))
        assertEquals(1, nextQuantity(current = -3, delta = 1))
    }

    @Test
    fun unavailableItemsCanOnlyBeRemoved() {
        assertEquals(0, nextQuantity(current = 0, delta = 1, available = false))
        assertEquals(0, nextQuantity(current = 0, delta = -1, available = false))
        assertEquals(0, nextQuantity(current = -3, delta = 1, available = false))
        assertEquals(0, nextQuantity(current = -3, delta = -1, available = false))
        assertEquals(2, nextQuantity(current = 2, delta = 1, available = false))
        assertEquals(1, nextQuantity(current = 2, delta = -1, available = false))
        assertEquals(0, nextQuantity(current = 1, delta = -1, available = false))
        assertEquals(3, nextQuantity(current = 2, delta = 1, available = true))
    }

    @Test
    fun incrementAtLimitDoesNotResetCart() {
        assertEquals(Int.MAX_VALUE, nextQuantity(current = Int.MAX_VALUE, delta = 1))
        assertEquals(Int.MAX_VALUE, nextQuantity(current = Int.MAX_VALUE, delta = 1, available = false))
        assertEquals(Int.MAX_VALUE - 1, nextQuantity(current = Int.MAX_VALUE, delta = -1))
        assertEquals(Int.MAX_VALUE - 1, nextQuantity(current = Int.MAX_VALUE, delta = -1, available = false))
    }

    @Test
    fun extremeDeltasAndMinimumInputClampWithoutOverflow() {
        assertEquals(Int.MAX_VALUE, nextQuantity(current = 2, delta = Int.MAX_VALUE))
        assertEquals(0, nextQuantity(current = 0, delta = Int.MIN_VALUE))
        assertEquals(0, nextQuantity(current = 2, delta = Int.MIN_VALUE))
        assertEquals(0, nextQuantity(current = Int.MAX_VALUE, delta = Int.MIN_VALUE))
        assertEquals(0, nextQuantity(current = Int.MIN_VALUE, delta = -1))
        assertEquals(0, nextQuantity(current = Int.MIN_VALUE, delta = 1, available = false))
    }

    @Test
    fun disabledOrPendingBlocksBothDirections() {
        assertEquals(0, nextQuantity(current = 0, delta = 1, available = true, enabled = false))
        assertEquals(2, nextQuantity(current = 2, delta = 1, available = true, enabled = false))
        assertEquals(2, nextQuantity(current = 2, delta = -1, available = true, enabled = false))
        assertEquals(2, nextQuantity(current = 2, delta = -1, available = false, enabled = false))
    }

    @Test
    fun quantityResourcesKeepMinimumTouchTargetAndLabels() {
        val dimens = readResources("src/main/res/values/dimens.xml", "dimen")
        assertEquals("48dp", dimens["ds_touch"])

        val strings = readResources("src/main/res/values/strings.xml", "string")
        assertEquals("В корзину", strings["ds_quantity_add"])
        assertEquals("Нет в наличии", strings["ds_quantity_unavailable"])
        assertEquals("Уменьшить", strings["ds_quantity_less"])
        assertEquals("%1\$d шт", strings["ds_quantity_units"])
        assertEquals("Увеличить", strings["ds_quantity_more"])
        assertEquals("Обновляем…", strings["ds_quantity_updating"])
        assertEquals("Обновляется количество: %1\$d шт", strings["ds_quantity_pending_cd"])
    }

    @Test
    fun quantityHasNoNetworkOrCartImports() {
        val source = File(
            "src/main/kotlin/ru/oneklass/products/core/designsystem/components/Quantity.kt"
        ).readText()
        assertTrue(!source.contains("ktor"))
        assertTrue(!source.contains("retrofit"))
        assertTrue(!source.contains("Repository"))
        assertTrue(!source.contains("ViewModel"))
        assertTrue(!source.contains("DemoSession"))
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
