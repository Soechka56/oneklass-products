package ru.oneklass.products.feature.stock.impl.presentation.inventory

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.stock.api.domain.model.StockAmount
import ru.oneklass.products.feature.stock.api.domain.model.StockInventoryPage
import ru.oneklass.products.feature.stock.api.domain.model.StockNetworkException
import ru.oneklass.products.feature.stock.api.domain.model.StockPosition
import ru.oneklass.products.feature.stock.api.domain.repository.StockRepository
import ru.oneklass.products.feature.stock.api.domain.usecase.GetStockPositionUseCase
import ru.oneklass.products.feature.stock.api.domain.usecase.GetStoreStockUseCase

@OptIn(ExperimentalCoroutinesApi::class)
class StockInventoryViewModelTest {
    private val storeA = StoreId("store-a")
    private val storeB = StoreId("store-b")
    private val employee = AccessScope(
        userId = UserId("picker-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA, storeB),
        generation = SessionGeneration.INITIAL
    )
    private val posInStock = StockPosition(
        stockId = "s1",
        variantId = "v-in",
        productId = "p1",
        productName = "Молоко",
        onHand = StockAmount.Exact(10),
        totalReserved = StockAmount.Exact(2),
        available = StockAmount.Exact(8),
        channelQuantityAvailable = StockAmount.Exact(50),
        isChannelQuantityCapped = true
    )
    private val posZero = StockPosition(
        stockId = "s2",
        variantId = "v-zero",
        productId = "p2",
        productName = "Хлеб",
        onHand = StockAmount.Exact(0),
        totalReserved = StockAmount.Exact(0),
        available = StockAmount.Exact(0)
    )
    private val posUnknown = StockPosition(
        stockId = "s3",
        variantId = "v-unknown",
        productId = "p3",
        productName = "Сыр",
        onHand = StockAmount.Unknown,
        totalReserved = StockAmount.Unknown,
        available = StockAmount.Unknown
    )

    @Test
    fun `when loading filtering and opening details then batch tracking stays unsupported`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val tracked = mutableListOf<AnalyticsScreen>()
        val vm = createViewModel(MutableStateFlow(employee), failRefresh = { false }, onClear = {}, tracked = tracked)
        try {
            runCurrent()
            assertEquals(listOf(AnalyticsScreen("stock_inventory")), tracked)
            assertFalse(vm.isServerWarehouseIsolationEnforced)
            assertEquals(listOf("v-in", "v-zero", "v-unknown"), vm.state.value.items.map { it.variantId })

            vm.onIntent(StockIntent.ToggleFilter(StockUiMapper.FILTER_OUT_OF_STOCK))
            assertEquals(listOf("v-zero"), vm.state.value.items.map { it.variantId })
            vm.onIntent(StockIntent.ResetFilters)
            assertEquals(3, vm.state.value.items.size)

            vm.effects.test {
                vm.onIntent(StockIntent.OpenPosition("v-in"))
                runCurrent()
                assertEquals(StockEffect.OpenPosition(storeA, "v-in"), awaitItem())
            }
            val details = vm.state.value.selectedDetails!!
            assertEquals(StockLoadState.Ready, details.loadState)
            assertTrue(details.batchTracking is BatchTrackingState.Unsupported)
            assertNull(details.selectedBatchId)

            vm.onIntent(StockIntent.SelectBatch("v-in", "fake-batch"))
            assertNull(vm.state.value.selectedDetails?.selectedBatchId)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when network fails on refresh and user logs out then stale preserves and logout clears`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val session = MutableStateFlow<AccessScope?>(employee)
        var clearedCount = 0
        var failRefresh = false
        val vm = createViewModel(
            session = session,
            failRefresh = { failRefresh },
            onClear = { clearedCount++ },
            tracked = mutableListOf()
        )
        try {
            runCurrent()
            assertEquals(3, vm.state.value.items.size)

            failRefresh = true
            vm.onIntent(StockIntent.Refresh)
            runCurrent()
            assertTrue(vm.state.value.freshness is StockFreshness.Stale)
            assertEquals(3, vm.state.value.items.size)

            session.value = null
            runCurrent()
            assertTrue(vm.state.value.items.isEmpty())
            assertNull(vm.state.value.selectedDetails)
            assertTrue(vm.state.value.storeStatus is StockStoreStatus.Unavailable)
            assertTrue(clearedCount > 0)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when switching employee session or store then caches clear and store scopes stay strictly isolated`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val session = MutableStateFlow<AccessScope?>(employee)
            var clearedCount = 0
            val vm = createViewModel(
                session = session,
                failRefresh = { false },
                onClear = { clearedCount++ },
                tracked = mutableListOf()
            )
            try {
                runCurrent()
                assertEquals(storeA, vm.state.value.activeStoreId)
                assertEquals(storeA, vm.state.value.contentStoreId)
                val scopeA = vm.state.value.scopeId

                // Select store B -> items re-scoped strictly to store B.
                vm.onIntent(StockIntent.SelectStore(storeB))
                runCurrent()
                assertEquals(storeB, vm.state.value.activeStoreId)
                assertEquals(storeB, vm.state.value.contentStoreId)
                assertTrue(vm.state.value.scopeId != scopeA)

                // Switch to another employee who only has access to storeA -> cache clears and storeB is revoked.
                session.value = employee.switchAccount(
                    userId = UserId("picker-2"),
                    role = UserRole.EMPLOYEE,
                    activeStoreId = storeA,
                    allowedStoreIds = setOf(storeA)
                )
                runCurrent()
                assertTrue(clearedCount > 0)
                assertTrue(vm.state.value.items.isEmpty())
                assertTrue(vm.state.value.storeStatus is StockStoreStatus.Unavailable)
            } finally {
                vm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `when inspecting zero stock vs unsupported batches and refreshing details then states stay exact`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        var positionReads = 0
        val vm = createViewModel(
            session = MutableStateFlow(employee),
            failRefresh = { false },
            onClear = {},
            tracked = mutableListOf(),
            initialVariantId = "v-zero",
            positionOverride = {
                positionReads++
                if (positionReads == 1) {
                    posZero
                } else {
                    posZero.copy(available = StockAmount.Exact(4), onHand = StockAmount.Exact(4))
                }
            }
        )
        try {
            runCurrent()
            val details = vm.state.value.selectedDetails!!
            assertEquals(StockQuantity.Exact(0), details.position?.warehouseAvailable)
            assertTrue(details.batchTracking is BatchTrackingState.Unsupported)
            assertNull(details.selectedBatchId)

            // Refresh in details mode reloads the position cleanly from server.
            vm.onIntent(StockIntent.Refresh)
            runCurrent()
            assertEquals(2, positionReads)
            assertEquals(StockQuantity.Exact(4), vm.state.value.selectedDetails?.position?.warehouseAvailable)
            assertTrue(vm.state.value.selectedDetails?.batchTracking is BatchTrackingState.Unsupported)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private fun createViewModel(
        session: MutableStateFlow<AccessScope?>,
        failRefresh: () -> Boolean,
        onClear: () -> Unit,
        tracked: MutableList<AnalyticsScreen>,
        initialVariantId: String? = null,
        positionOverride: (() -> StockPosition)? = null
    ): StockInventoryViewModel {
        val repository = object : StockRepository {
            override suspend fun loadInventory(
                storeId: StoreId,
                query: String?,
                afterCursor: String?
            ): Result<StockInventoryPage> = error("Stubbed")

            override suspend fun loadPosition(storeId: StoreId, variantId: String): Result<StockPosition> =
                error("Stubbed")

            override suspend fun clearLocalSession() = onClear()
        }
        val stockUseCase = object : GetStoreStockUseCase {
            override suspend fun invoke(
                origin: AccessScope,
                storeId: StoreId,
                query: String?,
                afterCursor: String?
            ): Result<StockInventoryPage> = if (failRefresh()) {
                Result.failure(StockNetworkException("offline"))
            } else {
                Result.success(
                    StockInventoryPage(
                        storeId = storeId,
                        items = listOf(posInStock, posZero, posUnknown),
                        nextCursor = null,
                        hasNextPage = false
                    )
                )
            }
        }
        val positionUseCase = object : GetStockPositionUseCase {
            override suspend fun invoke(
                origin: AccessScope,
                storeId: StoreId,
                variantId: String
            ): Result<StockPosition> = Result.success(positionOverride?.invoke() ?: posInStock)
        }
        return StockInventoryViewModel(
            requestedStoreId = storeA,
            initialVariantId = initialVariantId,
            session = object : SessionReader {
                override val access = session
            },
            getStoreStock = stockUseCase,
            getStockPosition = positionUseCase,
            repository = repository,
            analytics = AnalyticsTracker { tracked += it }
        )
    }
}
