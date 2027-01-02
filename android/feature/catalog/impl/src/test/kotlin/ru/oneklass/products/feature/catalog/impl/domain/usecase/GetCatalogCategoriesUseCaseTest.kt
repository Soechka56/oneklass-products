package ru.oneklass.products.feature.catalog.impl.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogCategoryInfo
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageResult
import ru.oneklass.products.feature.catalog.api.domain.repository.CatalogRepository

class GetCatalogCategoriesUseCaseTest {
    private val customer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = StoreId("default-channel"),
        allowedStoreIds = setOf(StoreId("default-channel")),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when guest or customer requests categories then deduplicated categories return in server order`() = runTest {
        val raw = listOf(
            CatalogCategoryInfo("cat-1", "Drinks"),
            CatalogCategoryInfo("cat-2", "Dairy"),
            CatalogCategoryInfo("cat-1", "Drinks Duplicate")
        )
        val guestUseCase = GetCatalogCategoriesUseCaseImpl(
            session = FakeSessionReader(null),
            repository = fakeRepository { Result.success(raw) }
        )
        val customerUseCase = GetCatalogCategoriesUseCaseImpl(
            session = FakeSessionReader(customer),
            repository = fakeRepository { Result.success(raw) }
        )

        val expected = listOf(
            CatalogCategoryInfo("cat-1", "Drinks"),
            CatalogCategoryInfo("cat-2", "Dairy")
        )
        assertEquals(expected, guestUseCase(origin = null, channelSlug = "default-channel").getOrThrow())
        assertEquals(expected, customerUseCase("default-channel").getOrThrow())
    }

    @Test
    fun `when employee requests categories then SecurityException returns without calling repository`() = runTest {
        val employee = customer.switchAccount(
            userId = UserId("staff-1"),
            role = UserRole.EMPLOYEE,
            activeStoreId = StoreId("default-channel"),
            allowedStoreIds = setOf(StoreId("default-channel"))
        )
        var called = false
        val useCase = GetCatalogCategoriesUseCaseImpl(
            session = FakeSessionReader(employee),
            repository = fakeRepository {
                called = true
                Result.success(emptyList())
            }
        )

        val result = useCase(employee, "default-channel")

        assertTrue(result.exceptionOrNull() is SecurityException)
        assertFalse(called)
    }

    @Test
    fun `when channelSlug is blank then IllegalArgumentException returns without calling repository`() = runTest {
        var called = false
        val useCase = GetCatalogCategoriesUseCaseImpl(
            session = FakeSessionReader(null),
            repository = fakeRepository {
                called = true
                Result.success(emptyList())
            }
        )

        val result = useCase(origin = null, channelSlug = "   ")

        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertFalse(called)
    }

    @Test
    fun `when session changes during or before category loading then result is discarded with CancellationException`() =
        runTest {
            val session = FakeSessionReader(customer)
            val useCaseDuring = GetCatalogCategoriesUseCaseImpl(
                session = session,
                repository = fakeRepository {
                    session.access.value = null
                    Result.success(listOf(CatalogCategoryInfo("cat-1", "Drinks")))
                }
            )
            assertTrue(runExpectingCancellation { useCaseDuring(customer, "default-channel") })

            var called = false
            val staleSession = FakeSessionReader(customer.copy(generation = customer.generation.next()))
            val useCaseBefore = GetCatalogCategoriesUseCaseImpl(
                session = staleSession,
                repository = fakeRepository {
                    called = true
                    Result.success(emptyList())
                }
            )
            assertTrue(runExpectingCancellation { useCaseBefore(customer, "default-channel") })
            assertFalse(called)
        }

    @Test
    fun `when repository fails then failure propagates without masking`() = runTest {
        val failure = IllegalStateException("network down")
        val useCase = GetCatalogCategoriesUseCaseImpl(
            session = FakeSessionReader(null),
            repository = fakeRepository { Result.failure(failure) }
        )

        val result = useCase("default-channel")

        assertTrue(result.isFailure)
        assertEquals(failure, result.exceptionOrNull())
    }

    private suspend fun runExpectingCancellation(block: suspend () -> Unit): Boolean = try {
        block()
        false
    } catch (_: CancellationException) {
        true
    }

    private fun fakeRepository(handler: suspend (String) -> Result<List<CatalogCategoryInfo>>): CatalogRepository =
        object : CatalogRepository {
            override suspend fun getPage(
                accessScope: AccessScope?,
                request: CatalogPageRequest
            ): Result<CatalogPageResult> = error("Not used")

            override suspend fun getCategories(channelSlug: String): Result<List<CatalogCategoryInfo>> =
                handler(channelSlug)
        }

    private class FakeSessionReader(initial: AccessScope?) : SessionReader {
        override val access = MutableStateFlow(initial)
    }
}
