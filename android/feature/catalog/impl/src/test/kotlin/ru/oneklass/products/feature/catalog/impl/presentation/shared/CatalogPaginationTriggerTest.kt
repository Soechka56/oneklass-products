package ru.oneklass.products.feature.catalog.impl.presentation.shared

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogPaginationTriggerTest {
    private val tenProducts = (0 until 10).map { "prod-$it" }
    private val fourHeaders = listOf("browse_header_context", "browse_header_categories", "browse_banner_stale", "err")

    @Test
    fun `when visible keys are empty or only headers then pagination never triggers even for 1 to 3 items`() {
        for (count in 1..4) {
            val ids = (0 until count).map { "prod-$it" }
            assertFalse(
                shouldRequestNextCatalogPage(
                    baseSignal(productIds = ids, visibleKeys = emptyList())
                )
            )
            assertFalse(
                shouldRequestNextCatalogPage(
                    baseSignal(productIds = ids, visibleKeys = fourHeaders)
                )
            )
        }
    }

    @Test
    fun `when headers precede 10 products then trigger fires strictly on 7th product regardless of header count`() {
        val visibleUpTo6th = fourHeaders + tenProducts.take(6)
        assertFalse(
            shouldRequestNextCatalogPage(
                baseSignal(productIds = tenProducts, visibleKeys = visibleUpTo6th)
            )
        )

        val visibleUpTo7th = fourHeaders + tenProducts.take(7)
        assertTrue(
            shouldRequestNextCatalogPage(
                baseSignal(productIds = tenProducts, visibleKeys = visibleUpTo7th)
            )
        )
    }

    @Test
    fun `when refreshing or stale or footer visible without products then pagination is blocked`() {
        val nearEnd = tenProducts.takeLast(4)
        assertFalse(
            shouldRequestNextCatalogPage(
                baseSignal(productIds = tenProducts, visibleKeys = nearEnd, isRefreshing = true)
            )
        )
        assertFalse(
            shouldRequestNextCatalogPage(
                baseSignal(productIds = tenProducts, visibleKeys = nearEnd, isStale = true)
            )
        )
        assertFalse(
            shouldRequestNextCatalogPage(
                baseSignal(productIds = tenProducts, visibleKeys = listOf("browse_footer_more"))
            )
        )
    }

    private fun baseSignal(
        productIds: List<String>,
        visibleKeys: Collection<Any>,
        isRefreshing: Boolean = false,
        isStale: Boolean = false
    ) = CatalogPaginationSignal(
        hasNextPage = true,
        isLoadingInitial = false,
        isRefreshing = isRefreshing,
        isLoadingNextPage = false,
        isStale = isStale,
        hasNextPageError = false,
        productIds = productIds,
        visibleKeys = visibleKeys
    )
}
