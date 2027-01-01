package ru.oneklass.products.feature.stock.impl.presentation.inventory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.StoreId

class InventoryBatchRulesTest {
    private val storeA = StoreId("store-a")
    private val storeB = StoreId("store-b")

    @Test
    fun `projectStockDetails hides previous position and batch across store switch`() {
        val details = StockDetailsUiState(
            storeId = storeB,
            contentStoreId = storeA,
            storeStatus = StockStoreStatus.Available,
            loadState = StockLoadState.Ready,
            position = samplePosition("v-1"),
            batchTracking = BatchTrackingState.Supported(
                batches = listOf(sampleBatch("b-1", BatchExpiryStatus.VALID, isSelectable = true)),
                canSelectBatch = true
            ),
            selectedBatchId = "b-1"
        )

        val projection = projectStockDetails(details)

        assertNull(projection.position)
        assertTrue(projection.batches.isEmpty())
        assertNull(projection.selectedBatchId)
        assertTrue(projection.isScopeTransitioning)
        assertFalse(projection.batchSelectionAllowed)
    }

    @Test
    fun `projectStockDetails clears selected batch when batch disappears after refresh`() {
        val details = StockDetailsUiState(
            storeId = storeA,
            contentStoreId = storeA,
            storeStatus = StockStoreStatus.Available,
            loadState = StockLoadState.Ready,
            position = samplePosition("v-1"),
            batchTracking = BatchTrackingState.Supported(
                batches = listOf(sampleBatch("b-2", BatchExpiryStatus.VALID, isSelectable = true)),
                canSelectBatch = true
            ),
            selectedBatchId = "b-1"
        )

        val projection = projectStockDetails(details)

        assertNull(projection.selectedBatchId)
        assertEquals(listOf("b-2"), projection.batches.map { it.batchId })
    }

    @Test
    fun `projectStockDetails handles unsupported unknown and empty batch states honestly`() {
        val base = StockDetailsUiState(
            storeId = storeA,
            contentStoreId = storeA,
            storeStatus = StockStoreStatus.Available,
            loadState = StockLoadState.Ready,
            position = samplePosition("v-1"),
            selectedBatchId = "stale-batch"
        )
        val cases = listOf(
            BatchTrackingState.Unsupported(),
            BatchTrackingState.Unknown,
            BatchTrackingState.Supported(batches = emptyList(), canSelectBatch = true)
        )
        cases.forEach { tracking ->
            val projection = projectStockDetails(base.copy(batchTracking = tracking))
            assertTrue(projection.batches.isEmpty())
            assertNull(projection.selectedBatchId)
        }
    }

    @Test
    fun `projectStockDetails keeps twenty batches when supported`() {
        val batches = List(20) { index ->
            sampleBatch(
                batchId = "b-$index",
                expiryStatus = BatchExpiryStatus.VALID,
                isSelectable = true
            )
        }
        val projection = projectStockDetails(
            StockDetailsUiState(
                storeId = storeA,
                contentStoreId = storeA,
                storeStatus = StockStoreStatus.Available,
                loadState = StockLoadState.Ready,
                position = samplePosition("v-1"),
                batchTracking = BatchTrackingState.Supported(batches = batches, canSelectBatch = true),
                selectedBatchId = "b-19"
            )
        )

        assertEquals(20, projection.batches.size)
        assertEquals("b-19", projection.selectedBatchId)
        assertTrue(projection.batchSelectionAllowed)
    }

    @Test
    fun `projectStockDetails hides batches when position store is unavailable`() {
        val projection = projectStockDetails(
            StockDetailsUiState(
                storeId = storeA,
                contentStoreId = storeA,
                storeStatus = StockStoreStatus.Available,
                loadState = StockLoadState.Ready,
                position = samplePosition("v-1", isStoreUnavailable = true),
                batchTracking = BatchTrackingState.Supported(
                    batches = listOf(sampleBatch("b-1", BatchExpiryStatus.VALID, isSelectable = true)),
                    canSelectBatch = true
                ),
                selectedBatchId = "b-1"
            )
        )

        assertTrue(projection.isStoreUnavailable)
        assertTrue(projection.batches.isEmpty())
        assertNull(projection.selectedBatchId)
        assertFalse(projection.batchSelectionAllowed)
    }

    @Test
    fun `isBatchSelectable obeys precomputed status and permission flags`() {
        data class Case(
            val status: BatchExpiryStatus,
            val batchSelectable: Boolean,
            val selectionAllowed: Boolean,
            val expected: Boolean
        )

        val cases = listOf(
            Case(BatchExpiryStatus.VALID, batchSelectable = true, selectionAllowed = true, expected = true),
            Case(BatchExpiryStatus.EXPIRES_TODAY, batchSelectable = true, selectionAllowed = true, expected = true),
            Case(BatchExpiryStatus.EXPIRES_TODAY, batchSelectable = false, selectionAllowed = true, expected = false),
            Case(BatchExpiryStatus.UNKNOWN, batchSelectable = true, selectionAllowed = true, expected = true),
            Case(BatchExpiryStatus.UNKNOWN, batchSelectable = false, selectionAllowed = true, expected = false),
            Case(BatchExpiryStatus.EXPIRED, batchSelectable = true, selectionAllowed = true, expected = false),
            Case(BatchExpiryStatus.EXPIRED, batchSelectable = false, selectionAllowed = true, expected = false),
            Case(BatchExpiryStatus.VALID, batchSelectable = true, selectionAllowed = false, expected = false)
        )
        cases.forEach { case ->
            val actual = isBatchSelectable(
                batch = sampleBatch("b-case", case.status, case.batchSelectable),
                selectionAllowed = case.selectionAllowed
            )
            assertEquals("case=$case", case.expected, actual)
        }
    }

    private fun samplePosition(variantId: String, isStoreUnavailable: Boolean = false): StockPositionItem =
        StockPositionItem(
            variantId = variantId,
            productName = "Молоко пастеризованное 3,2%",
            sku = "MLK-001",
            unit = "шт.",
            isStoreUnavailable = isStoreUnavailable
        )

    private fun sampleBatch(batchId: String, expiryStatus: BatchExpiryStatus, isSelectable: Boolean): StockBatchItem =
        StockBatchItem(
            batchId = batchId,
            batchNumber = "MLK-001-$batchId",
            quantity = StockQuantity.Exact(5),
            unit = "шт.",
            expiryDateLabel = "15.01.2027",
            expiryStatus = expiryStatus,
            isSelectable = isSelectable
        )
}
