package ru.oneklass.products.core.model

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderStatusTest {
    @Test
    fun knownStatusesContainsAllEightCanonicalStates() {
        val expected = listOf(
            OrderStatus.Placed,
            OrderStatus.Picking,
            OrderStatus.NeedsReview,
            OrderStatus.Ready,
            OrderStatus.Issued,
            OrderStatus.InDelivery,
            OrderStatus.Delivered,
            OrderStatus.Cancelled
        )

        assertEquals(expected, OrderStatus.knownStatuses)
        assertEquals(8, OrderStatus.knownStatuses.distinct().size)
        assertTrue(OrderStatus.knownStatuses.all { it.isKnown })
    }

    @Test
    fun fromCanonicalCodeParsesAllKnownStatusesIgnoringCaseAndWhitespace() {
        val cases = listOf(
            "PLACED" to OrderStatus.Placed,
            "PICKING" to OrderStatus.Picking,
            "NEEDS_REVIEW" to OrderStatus.NeedsReview,
            "READY" to OrderStatus.Ready,
            "ISSUED" to OrderStatus.Issued,
            "IN_DELIVERY" to OrderStatus.InDelivery,
            "DELIVERED" to OrderStatus.Delivered,
            "CANCELLED" to OrderStatus.Cancelled
        )

        for ((code, expected) in cases) {
            val variants = listOf(
                code,
                code.lowercase(Locale.ROOT),
                "  $code  ",
                "\t ${code.lowercase(Locale.ROOT)} \n"
            )
            for (input in variants) {
                val parsed = OrderStatus.fromCanonicalCode(input)
                assertEquals("Failed for input '$input'", expected, parsed)
                assertTrue("Expected isKnown == true for '$input'", parsed.isKnown)
            }
        }
    }

    @Test
    fun fromCanonicalCodeIsIndependentOfDefaultLocale() {
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals(OrderStatus.Picking, OrderStatus.fromCanonicalCode("picking"))
            assertEquals(OrderStatus.Issued, OrderStatus.fromCanonicalCode("issued"))
            assertEquals(OrderStatus.InDelivery, OrderStatus.fromCanonicalCode("in_delivery"))
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

    @Test
    fun fromCanonicalCodeReturnsUnknownWithTrimmedRawValueWithoutThrowing() {
        val cases = listOf(
            "PARTIALLY_FULFILLED" to "PARTIALLY_FULFILLED",
            "  PARTIALLY_FULFILLED  " to "PARTIALLY_FULFILLED",
            "FUTURE_STATE" to "FUTURE_STATE",
            "  Future_State\t" to "Future_State",
            "" to "",
            "   " to "",
            null to ""
        )

        for ((raw, expectedRawValue) in cases) {
            val parsed = OrderStatus.fromCanonicalCode(raw)
            assertEquals(OrderStatus.Unknown(expectedRawValue), parsed)
            assertFalse(parsed.isKnown)
        }
    }

    @Test
    fun unknownStatusDisablesAllSafeActionFlags() {
        val unknownCases = listOf(
            OrderStatus.fromCanonicalCode("PARTIALLY_FULFILLED"),
            OrderStatus.fromCanonicalCode("FUTURE_STATE"),
            OrderStatus.fromCanonicalCode(""),
            OrderStatus.fromCanonicalCode("   "),
            OrderStatus.fromCanonicalCode(null),
            OrderStatus.Unknown("READY")
        )

        for (status in unknownCases) {
            assertFalse("isKnown must be false for $status", status.isKnown)
            assertFalse("allowsPickupIssue must be false for $status", status.allowsPickupIssue)
            assertFalse("allowsPickupCodeDisplay must be false for $status", status.allowsPickupCodeDisplay)
            assertFalse("requiresCustomerReview must be false for $status", status.requiresCustomerReview)
            assertFalse("isTerminal must be false for $status", status.isTerminal)
            assertFalse("acceptsDeliveryStatusUpdate must be false for $status", status.acceptsDeliveryStatusUpdate)
        }
    }

    @Test
    fun pickupIssueAndCodeDisplayAllowedOnlyInReady() {
        val expectedTrue = setOf<OrderStatus>(OrderStatus.Ready)

        assertEquals(expectedTrue, OrderStatus.knownStatuses.filter { it.allowsPickupIssue }.toSet())
        assertEquals(expectedTrue, OrderStatus.knownStatuses.filter { it.allowsPickupCodeDisplay }.toSet())

        for (status in OrderStatus.knownStatuses) {
            val expected = status == OrderStatus.Ready
            assertEquals("allowsPickupIssue mismatch for $status", expected, status.allowsPickupIssue)
            assertEquals("allowsPickupCodeDisplay mismatch for $status", expected, status.allowsPickupCodeDisplay)
        }
    }

    @Test
    fun customerReviewRequiredOnlyInNeedsReview() {
        val expectedTrue = setOf<OrderStatus>(OrderStatus.NeedsReview)

        assertEquals(expectedTrue, OrderStatus.knownStatuses.filter { it.requiresCustomerReview }.toSet())

        for (status in OrderStatus.knownStatuses) {
            val expected = status == OrderStatus.NeedsReview
            assertEquals("requiresCustomerReview mismatch for $status", expected, status.requiresCustomerReview)
        }
    }

    @Test
    fun terminalFlagTrueOnlyForIssuedDeliveredAndCancelled() {
        val expectedTerminal = setOf<OrderStatus>(
            OrderStatus.Issued,
            OrderStatus.Delivered,
            OrderStatus.Cancelled
        )

        assertEquals(expectedTerminal, OrderStatus.knownStatuses.filter { it.isTerminal }.toSet())

        for (status in OrderStatus.knownStatuses) {
            val expected = status in expectedTerminal
            assertEquals("isTerminal mismatch for $status", expected, status.isTerminal)
        }
    }

    @Test
    fun deliveryStatusUpdateAcceptedOnlyInReadyAndInDelivery() {
        val expectedAccepting = setOf<OrderStatus>(
            OrderStatus.Ready,
            OrderStatus.InDelivery
        )

        assertEquals(expectedAccepting, OrderStatus.knownStatuses.filter { it.acceptsDeliveryStatusUpdate }.toSet())

        for (status in OrderStatus.knownStatuses) {
            val expected = status in expectedAccepting
            assertEquals(
                "acceptsDeliveryStatusUpdate mismatch for $status",
                expected,
                status.acceptsDeliveryStatusUpdate
            )
        }

        assertFalse(OrderStatus.Delivered.acceptsDeliveryStatusUpdate)
        assertFalse(OrderStatus.Issued.acceptsDeliveryStatusUpdate)
        assertFalse(OrderStatus.Cancelled.acceptsDeliveryStatusUpdate)
        assertFalse(OrderStatus.Placed.acceptsDeliveryStatusUpdate)
        assertFalse(OrderStatus.Picking.acceptsDeliveryStatusUpdate)
        assertFalse(OrderStatus.NeedsReview.acceptsDeliveryStatusUpdate)
        assertFalse(OrderStatus.Unknown("IN_DELIVERY").acceptsDeliveryStatusUpdate)
    }
}
