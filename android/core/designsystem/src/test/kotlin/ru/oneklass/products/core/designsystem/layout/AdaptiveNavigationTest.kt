package ru.oneklass.products.core.designsystem.layout

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveNavigationTest {
    @Test
    fun `when width is below breakpoint or unspecified then navigation uses bottom bar`() {
        val compactWidths = listOf(320.dp, 599.dp, 599.9.dp, Dp.Unspecified)

        val chromes = compactWidths.map(::navigationChromeFor)

        chromes.forEach { chrome ->
            assertEquals(AdaptiveNavigationChrome.BottomBar, chrome)
        }
    }

    @Test
    fun `when width is at or above breakpoint then navigation uses side rail`() {
        val wideWidths = listOf(600.dp, 600.1.dp, 840.dp, 1200.dp)

        val chromes = wideWidths.map(::navigationChromeFor)

        chromes.forEach { chrome ->
            assertEquals(AdaptiveNavigationChrome.SideRail, chrome)
        }
    }

    @Test
    fun `when width crosses breakpoint repeatedly then chrome matches window layout deterministically`() {
        val widths = listOf(360.dp, 599.dp, 600.dp, 840.dp, 599.dp, 600.dp)
        val expectedChromes = listOf(
            AdaptiveNavigationChrome.BottomBar,
            AdaptiveNavigationChrome.BottomBar,
            AdaptiveNavigationChrome.SideRail,
            AdaptiveNavigationChrome.SideRail,
            AdaptiveNavigationChrome.BottomBar,
            AdaptiveNavigationChrome.SideRail
        )

        val actualChromes = widths.map(::navigationChromeFor)

        assertEquals(expectedChromes, actualChromes)
        widths.forEach { width ->
            val expectedFromLayout = when (windowLayoutFor(width)) {
                WindowLayout.Compact -> AdaptiveNavigationChrome.BottomBar
                WindowLayout.Wide -> AdaptiveNavigationChrome.SideRail
            }
            assertEquals(expectedFromLayout, navigationChromeFor(width))
            assertEquals(expectedFromLayout, resolvedNavigationChrome(width, itemCount = 3))
        }
    }

    @Test
    fun `when navigation items are empty then chrome is hidden for all widths`() {
        val widths = listOf(320.dp, 599.dp, 600.dp, 840.dp, Dp.Unspecified)

        widths.forEach { width ->
            assertNull(resolvedNavigationChrome(width, itemCount = 0))
        }
    }

    @Test
    fun `when caller supplies arbitrary destination sets then items preserve metadata`() {
        val customerDestinations = listOf(
            AdaptiveNavigationItem(
                id = "catalog",
                label = "Каталог",
                icon = Icons.Outlined.Storefront
            ),
            AdaptiveNavigationItem(
                id = "cart",
                label = "Корзина",
                icon = Icons.Outlined.ShoppingCart,
                badgeCount = 3
            ),
            AdaptiveNavigationItem(
                id = "orders",
                label = "Заказы",
                icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                badgeDot = true
            )
        )
        val employeeDestinations = listOf(
            AdaptiveNavigationItem(
                id = 1,
                label = "Очередь",
                icon = Icons.AutoMirrored.Outlined.ListAlt,
                badgeCount = 7
            ),
            AdaptiveNavigationItem(
                id = 2,
                label = "Остатки",
                icon = Icons.Outlined.Inventory2
            )
        )

        assertEquals(3, customerDestinations.size)
        assertEquals(0, customerDestinations[0].badgeCount)
        assertFalse(customerDestinations[0].badgeDot)
        assertEquals(3, customerDestinations[1].badgeCount)
        assertTrue(customerDestinations[2].badgeDot)

        assertEquals(2, employeeDestinations.size)
        assertEquals(1, employeeDestinations[0].id)
        assertEquals(7, employeeDestinations[0].badgeCount)
        assertEquals(2, employeeDestinations[1].id)
        assertEquals(0, employeeDestinations[1].badgeCount)
    }

    @Test
    fun `when item label is blank or badge count is negative then creation throws IllegalArgumentException`() {
        val blankLabels = listOf("", "   ", "\t\n")
        val negativeCounts = listOf(-1, Int.MIN_VALUE)

        blankLabels.forEach { blankLabel ->
            assertThrows(IllegalArgumentException::class.java) {
                AdaptiveNavigationItem(
                    id = "invalid",
                    label = blankLabel,
                    icon = Icons.Outlined.Storefront
                )
            }
        }
        negativeCounts.forEach { negativeCount ->
            assertThrows(IllegalArgumentException::class.java) {
                AdaptiveNavigationItem(
                    id = "invalid",
                    label = "Корзина",
                    icon = Icons.Outlined.ShoppingCart,
                    badgeCount = negativeCount
                )
            }
        }
    }

    @Test
    fun `when badge count and dot vary then badge formatting caps at 99 plus and prioritizes count`() {
        assertEquals(NavigationBadge.None, formatNavigationBadge(badgeCount = 0, badgeDot = false))
        assertEquals(NavigationBadge.Dot, formatNavigationBadge(badgeCount = 0, badgeDot = true))

        for (count in 1..99) {
            assertEquals(
                NavigationBadge.Count(count.toString()),
                formatNavigationBadge(badgeCount = count, badgeDot = false)
            )
        }

        assertEquals(NavigationBadge.Count("99+"), formatNavigationBadge(badgeCount = 100, badgeDot = false))
        assertEquals(NavigationBadge.Count("99+"), formatNavigationBadge(badgeCount = 250, badgeDot = false))
        assertEquals(NavigationBadge.Count("1"), formatNavigationBadge(badgeCount = 1, badgeDot = true))
        assertEquals(NavigationBadge.Count("42"), formatNavigationBadge(badgeCount = 42, badgeDot = true))
        assertEquals(NavigationBadge.Count("99+"), formatNavigationBadge(badgeCount = 100, badgeDot = true))
    }

    @Test
    fun `when inspecting source then adaptive navigation enforces single slot and clean boundaries`() {
        val source = File(
            "src/main/kotlin/ru/oneklass/products/core/designsystem/layout/AdaptiveNavigation.kt"
        ).readText()

        assertTrue(source.contains("windowLayoutFor("))
        assertFalse(source.contains("600.dp"))
        assertFalse(source.contains("WIDE_LAYOUT_MIN_WIDTH_DP"))

        val contentInvocations = Regex("""\bcontent\(\)""").findAll(source).count()
        assertEquals(1, contentInvocations)

        assertFalse(source.contains("Color(0x"))
        assertFalse(source.contains("DemoSession"))
        assertFalse(source.contains("UserRole"))
        assertFalse(source.contains("NavDisplay"))
        assertFalse(source.contains("ViewModel"))
        assertFalse(source.contains("Repository"))
        assertFalse(source.contains("mutableStateOf"))
    }
}
