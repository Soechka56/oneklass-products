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

class GetStockPositionUseCaseTest {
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
    fun `when employee loads valid variant position then returns position`() = runTest {
        val expected = StockPosition("stk-1", "var-1", "prod-1", "Молоко")
        val useCase = GetStockPositionUseCaseImpl(
            session = reader(MutableStateFlow(employee)),
            repository = stubRepo { _, _ -> Result.success(expected) }
        )

        val result = useCase(origin = employee, storeId = storeA, variantId = "var-1")

        assertTrue(result.isSuccess)
        assertEquals(expected, result.getOrThrow())
    }

    @Test
    fun `when variantId is blank or store not allowed then fails before repository`() = runTest {
        var calls = 0
        val repo = stubRepo { _, _ ->
            calls++
            error("Repository must not be called")
        }
        val useCase = GetStockPositionUseCaseImpl(reader(MutableStateFlow(employee)), repo)

        assertTrue(useCase(employee, storeA, " ").exceptionOrNull() is IllegalArgumentException)
        assertTrue(useCase(employee, storeB, "var-1").exceptionOrNull() is StockAccessDeniedException)
        assertEquals(0, calls)
    }

    @Test
    fun `when repository returns different variantId then fails closed`() = runTest {
        val useCase = GetStockPositionUseCaseImpl(
            session = reader(MutableStateFlow(employee)),
            repository = stubRepo { _, _ -> Result.success(StockPosition("stk-2", "var-other", "prod-2", "Сыр")) }
        )

        assertTrue(useCase(employee, storeA, "var-1").exceptionOrNull() is StockAccessDeniedException)
    }

    @Test
    fun `when session changes during load then throws cancellation`() = runTest {
        val session = MutableStateFlow<AccessScope?>(employee)
        val useCase = GetStockPositionUseCaseImpl(
            session = reader(session),
            repository = stubRepo { _, _ ->
                session.value = null
                Result.success(StockPosition("stk-1", "var-1", "prod-1", "Молоко"))
            }
        )

        try {
            useCase(employee, storeA, "var-1")
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // Expected cancellation.
        }
    }

    private fun reader(flow: MutableStateFlow<AccessScope?>): SessionReader = object : SessionReader {
        override val access = flow
    }

    private fun stubRepo(onLoadPosition: suspend (StoreId, String) -> Result<StockPosition>): StockRepository =
        object : StockRepository {
            override suspend fun loadInventory(
                storeId: StoreId,
                query: String?,
                afterCursor: String?
            ): Result<StockInventoryPage> = error("Unexpected loadInventory")

            override suspend fun loadPosition(storeId: StoreId, variantId: String): Result<StockPosition> =
                onLoadPosition(storeId, variantId)

            override suspend fun clearLocalSession() = Unit
        }
}
