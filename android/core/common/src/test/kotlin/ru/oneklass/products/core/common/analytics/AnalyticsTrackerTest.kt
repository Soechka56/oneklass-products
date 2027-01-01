package ru.oneklass.products.core.common.analytics

import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsTrackerTest {
    @Test
    fun `when screen name is valid static snake case then AnalyticsScreen is created`() {
        val maxLengthSnakeCase = "order_details_screen_for_customer_pickup"
        assertEquals(AnalyticsScreen.MAX_LENGTH, maxLengthSnakeCase.length)
        val validNames = listOf(
            "catalog",
            "order_details",
            "picking_sheet",
            "a",
            "a_b_c",
            "a".repeat(AnalyticsScreen.MAX_LENGTH),
            maxLengthSnakeCase
        )

        validNames.forEach { raw ->
            val screen = AnalyticsScreen(raw)

            assertEquals(raw, screen.value)
            assertEquals(AnalyticsScreen(raw), screen)
        }
    }

    @Test
    fun `when screen name is empty blank or has whitespace then AnalyticsScreen rejects it`() {
        val invalidNames = listOf(
            "",
            " ",
            "   ",
            "\t\n",
            " catalog",
            "catalog ",
            "catalog\n",
            "\ncatalog",
            "catalog\r\n",
            "order details",
            "order\tdetails"
        )

        invalidNames.forEach { raw ->
            assertThrows(IllegalArgumentException::class.java) {
                AnalyticsScreen(raw)
            }
        }
    }

    @Test
    fun `when screen name has uppercase digits or non ascii then AnalyticsScreen rejects it`() {
        val invalidNames = listOf(
            "Catalog",
            "CATALOG",
            "order_Details",
            "order_1042",
            "store1",
            "123",
            "v2_catalog",
            "каталог",
            "café"
        )

        invalidNames.forEach { raw ->
            assertThrows(IllegalArgumentException::class.java) {
                AnalyticsScreen(raw)
            }
        }
    }

    @Test
    fun `when screen name has routes queries tokens or punctuation then AnalyticsScreen rejects it`() {
        val invalidNames = listOf(
            "/orders/42",
            "orders/detail",
            "/catalog",
            "orders?id=1",
            "catalog?store=a&tab=b",
            "Bearer secret",
            "eyJ.abc.def",
            "eyJhbGciOiJIUzI1NiJ9.payload.sig",
            "order-details",
            "order.details",
            "order:details"
        )

        invalidNames.forEach { raw ->
            val exception = assertThrows(IllegalArgumentException::class.java) {
                AnalyticsScreen(raw)
            }

            assertFalse(
                "Exception message must not leak rejected input",
                exception.message.orEmpty().contains(raw)
            )
        }
    }

    @Test
    fun `when screen name has invalid underscores or exceeds max length then AnalyticsScreen rejects it`() {
        val overMaxSnakeCase = "order_details_screen_for_customer_pickups"
        assertEquals(AnalyticsScreen.MAX_LENGTH + 1, overMaxSnakeCase.length)
        val invalidNames = listOf(
            "_catalog",
            "catalog_",
            "order__details",
            "_",
            "__",
            "a".repeat(AnalyticsScreen.MAX_LENGTH + 1),
            overMaxSnakeCase
        )

        invalidNames.forEach { raw ->
            assertThrows(IllegalArgumentException::class.java) {
                AnalyticsScreen(raw)
            }
        }
    }

    @Test
    fun `when screen owner initializes then analytics tracker records screen open once`() {
        val recorded = mutableListOf<AnalyticsScreen>()
        val tracker = AnalyticsTracker { recorded += it }
        val expectedScreen = AnalyticsScreen("order_details")

        val owner = FakeScreenOwner(screen = expectedScreen, analyticsTracker = tracker)
        owner.onInteraction()

        assertEquals(1, recorded.size)
        assertEquals(listOf(expectedScreen), recorded)
        assertEquals("order_details", recorded.single().value)
    }

    @Test
    fun `when inspecting AnalyticsTracker contract then no platform or network dependencies exist`() {
        val sourceFile = File(
            "src/main/kotlin/ru/oneklass/products/core/common/analytics/AnalyticsTracker.kt"
        )
        assertTrue("Expected AnalyticsTracker.kt at ${sourceFile.path}", sourceFile.isFile)

        val source = sourceFile.readText().lowercase(Locale.ROOT)

        val forbiddenTokens = listOf(
            "firebase",
            "android",
            "ktor",
            "retrofit",
            "demosession"
        )
        forbiddenTokens.forEach { token ->
            assertFalse("AnalyticsTracker.kt must not reference '$token'", source.contains(token))
        }
    }

    private class FakeScreenOwner(screen: AnalyticsScreen, analyticsTracker: AnalyticsTracker) {
        var interactionCount: Int = 0
            private set

        init {
            analyticsTracker.opened(screen)
        }

        fun onInteraction() {
            interactionCount += 1
        }
    }
}
