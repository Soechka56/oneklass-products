package ru.oneklass.products.feature.stock.impl.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.stock.api.domain.model.StockAccessDeniedException
import ru.oneklass.products.feature.stock.api.domain.model.StockInventoryPage
import ru.oneklass.products.feature.stock.api.domain.model.StockPosition
import ru.oneklass.products.feature.stock.api.domain.repository.StockRepository

class GetStoreStockUseCaseTest {
    private val storeA = StoreId("default-channel")
    private val storeB = StoreId("other-channel")
    private val employee = AccessScope(
        userId = UserId("picker-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = storeA,
        allowedStoreIds = setOf(storeA),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when employee queries allowed store then returns inventory page`() = runTest {
        val page = StockInventoryPage(
            storeId = storeA,
            items = listOf(StockPosition("s1", "v1", "p1", "Молоко")),
            nextCursor = null,
            hasNextPage = false,
            isServerWarehouseIsolationEnforced = false
        )
        val useCase = GetStoreStockUseCaseImpl(
            session = reader(MutableStateFlow(employee)),
            repository = stubRepo(onLoadInventory = { _, _, _ -> Result.success(page) })
        )

        val result = useCase(origin = employee, storeId = storeA, query = "Молоко")

        assertTrue(result.isSuccess)
        assertEquals(page, result.getOrThrow())
    }

    @Test
    fun `when customer or foreign store calls use case then denied before repository`() = runTest {
        var calls = 0
        val customer = AccessScope(
            userId = UserId("buyer-1"),
            role = UserRole.CUSTOMER,
            activeStoreId = storeA,
            allowedStoreIds = setOf(storeA),
            generation = SessionGeneration.INITIAL
        )
        val repo = stubRepo(
            onLoadInventory = { _, _, _ ->
                calls++
                error("Repository must not be called")
            }
        )

        val customerResult = GetStoreStockUseCaseImpl(reader(MutableStateFlow(customer)), repo)(customer, storeA)
        val foreignResult = GetStoreStockUseCaseImpl(reader(MutableStateFlow(employee)), repo)(employee, storeB)
        assertTrue(customerResult.exceptionOrNull() is StockAccessDeniedException)
        assertTrue(foreignResult.exceptionOrNull() is StockAccessDeniedException)
        assertEquals(0, calls)
    }

    @Test
    fun `when repository mismatches store or claims warehouse isolation then fails closed`() = runTest {
        val badPage = StockInventoryPage(
            storeId = storeA,
            items = emptyList(),
            nextCursor = null,
            hasNextPage = false,
            isServerWarehouseIsolationEnforced = true
        )
        val useCase = GetStoreStockUseCaseImpl(
            session = reader(MutableStateFlow(employee)),
            repository = stubRepo(onLoadInventory = { _, _, _ -> Result.success(badPage) })
        )

        assertTrue(useCase(origin = employee, storeId = storeA).exceptionOrNull() is StockAccessDeniedException)
    }

    @Test
    fun `when session invalidates during load then throws cancellation`() = runTest {
        val session = MutableStateFlow<AccessScope?>(employee)
        val useCase = GetStoreStockUseCaseImpl(
            session = reader(session),
            repository = stubRepo(
                onLoadInventory = { _, _, _ ->
                    session.value = null
                    Result.success(StockInventoryPage(storeA, emptyList(), nextCursor = null, hasNextPage = false))
                }
            )
        )

        try {
            useCase(origin = employee, storeId = storeA)
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // Expected cancellation.
        }
    }

    private fun reader(flow: MutableStateFlow<AccessScope?>): SessionReader = object : SessionReader {
        override val access = flow
    }

    private fun stubRepo(
        onLoadInventory: suspend (StoreId, String?, String?) -> Result<StockInventoryPage>
    ): StockRepository = object : StockRepository {
        override suspend fun loadInventory(
            storeId: StoreId,
            query: String?,
            afterCursor: String?
        ): Result<StockInventoryPage> = onLoadInventory(storeId, query, afterCursor)

        override suspend fun loadPosition(storeId: StoreId, variantId: String): Result<StockPosition> =
            error("Unexpected loadPosition")

        override suspend fun clearLocalSession() = Unit
    }
}
