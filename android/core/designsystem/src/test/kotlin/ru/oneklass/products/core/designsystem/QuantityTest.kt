package ru.oneklass.products.core.designsystem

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
    fun quantityResourcesKeepMinimumTouchTargetAndLabels() {
        val dimens = readResources("src/main/res/values/dimens.xml", "dimen")
        assertEquals("48dp", dimens["ds_touch"])

        val strings = readResources("src/main/res/values/strings.xml", "string")
        assertEquals("В корзину", strings["ds_quantity_add"])
        assertEquals("Нет в наличии", strings["ds_quantity_unavailable"])
        assertEquals("Уменьшить", strings["ds_quantity_less"])
        assertEquals("%1\$d шт", strings["ds_quantity_units"])
        assertEquals("Увеличить", strings["ds_quantity_more"])
    }

    @Test
    fun quantityHasNoNetworkOrCartImports() {
        val source = File(
            "src/main/kotlin/ru/oneklass/products/core/designsystem/Quantity.kt"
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
