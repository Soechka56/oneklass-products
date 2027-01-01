package ru.oneklass.products.feature.catalog.impl.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataErrorReason
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageResult
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.api.domain.repository.CatalogRepository

class GetCatalogProductsUseCaseTest {
    private val customer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = StoreId("store-1"),
        allowedStoreIds = setOf(StoreId("store-1")),
        generation = SessionGeneration.INITIAL
    )
    private val request = CatalogPageRequest(channelSlug = "default-channel")

    @Test
    fun `when guest session stays null then catalog page is returned`() = runTest {
        val session = FakeSessionReader(null)
        val expected = samplePage()
        val useCase = GetCatalogProductsUseCaseImpl(session, fakeRepository { Result.success(expected) })

        val actual = useCase(origin = null, request = request).getOrThrow()

        assertEquals(expected, actual)
    }

    @Test
    fun `when customer session stays current then catalog page is returned`() = runTest {
        val session = FakeSessionReader(customer)
        val expected = samplePage()
        val useCase = GetCatalogProductsUseCaseImpl(session, fakeRepository { Result.success(expected) })

        val actual = useCase(request).getOrThrow()

        assertEquals(expected, actual)
    }

    @Test
    fun `when employee opens customer catalog then SecurityException is returned without calling repository`() =
        runTest {
            val employee = customer.switchAccount(
                userId = UserId("staff-1"),
                role = UserRole.EMPLOYEE,
                activeStoreId = StoreId("store-1"),
                allowedStoreIds = setOf(StoreId("store-1"))
            )
            val session = FakeSessionReader(employee)
            var called = false
            val useCase = GetCatalogProductsUseCaseImpl(
                session,
                fakeRepository {
                    called = true
                    Result.success(samplePage())
                }
            )

            val result = useCase(employee, request)

            assertTrue(result.exceptionOrNull() is SecurityException)
            assertTrue(!called)
        }

    @Test
    fun `when store switches during loading then stale catalog result is discarded`() = runTest {
        val session = FakeSessionReader(customer)
        val useCase = GetCatalogProductsUseCaseImpl(
            session,
            fakeRepository {
                session.access.value = customer.switchStore(StoreId("store-2"))
                Result.success(samplePage())
            }
        )

        val cancelled = runExpectingCancellation { useCase(customer, request) }

        assertTrue(cancelled)
    }

    @Test
    fun `when account switches during loading then stale catalog result is discarded`() = runTest {
        val session = FakeSessionReader(customer)
        val useCase = GetCatalogProductsUseCaseImpl(
            session,
            fakeRepository {
                session.access.value = customer.switchAccount(
                    userId = UserId("buyer-2"),
                    role = UserRole.CUSTOMER,
                    activeStoreId = StoreId("store-1"),
                    allowedStoreIds = setOf(StoreId("store-1"))
                )
                Result.success(samplePage())
            }
        )

        val cancelled = runExpectingCancellation { useCase(customer, request) }

        assertTrue(cancelled)
    }

    @Test
    fun `when user logs out during loading then stale catalog result is discarded`() = runTest {
        val session = FakeSessionReader(customer)
        val useCase = GetCatalogProductsUseCaseImpl(
            session,
            fakeRepository {
                session.access.value = null
                Result.success(samplePage())
            }
        )

        val cancelled = runExpectingCancellation { useCase(customer, request) }

        assertTrue(cancelled)
    }

    @Test
    fun `when same user re-logs in with new session generation during loading then stale result is discarded`() =
        runTest {
            val session = FakeSessionReader(customer)
            var persistedWhenStale: Boolean? = null
            val repo = object : CatalogRepository {
                override suspend fun getPage(
                    accessScope: AccessScope?,
                    request: CatalogPageRequest
                ): Result<CatalogPageResult> = Result.success(samplePage())

                override suspend fun getPage(
                    accessScope: AccessScope?,
                    request: CatalogPageRequest,
                    shouldPersist: () -> Boolean
                ): Result<CatalogPageResult> {
                    session.access.value = customer.copy(generation = customer.generation.next())
                    persistedWhenStale = shouldPersist()
                    return Result.success(samplePage())
                }
            }
            val useCase = GetCatalogProductsUseCaseImpl(session, repo)

            val cancelled = runExpectingCancellation { useCase(customer, request) }

            assertTrue(cancelled)
            assertEquals(false, persistedWhenStale)
        }

    @Test
    fun `when guest logs in during loading then guest catalog result is discarded`() = runTest {
        val session = FakeSessionReader(null)
        val useCase = GetCatalogProductsUseCaseImpl(
            session,
            fakeRepository {
                session.access.value = customer
                Result.success(samplePage())
            }
        )

        val cancelled = runExpectingCancellation { useCase(origin = null, request = request) }

        assertTrue(cancelled)
    }

    @Test
    fun `when origin is already stale before call then repository is not invoked`() = runTest {
        val session = FakeSessionReader(customer.switchStore(StoreId("store-2")))
        var called = false
        val useCase = GetCatalogProductsUseCaseImpl(
            session,
            fakeRepository {
                called = true
                Result.success(samplePage())
            }
        )

        val cancelled = runExpectingCancellation { useCase(origin = customer, request = request) }

        assertTrue(cancelled)
        assertTrue(!called)
    }

    @Test
    fun `when repository returns variantId colliding with another productId then use case rejects page`() = runTest {
        val session = FakeSessionReader(customer)
        val collidingPage = CatalogPageResult(
            products = listOf(
                CatalogProduct(
                    productId = "ID-1",
                    name = "First",
                    availability = CatalogAvailability.AVAILABLE,
                    thumbnailUrl = null,
                    variants = listOf(
                        CatalogVariant(
                            variantId = "V-1",
                            name = "Default",
                            price = Money.ofMinor(199L, CurrencyCode("USD")),
                            stockState = CatalogStockState.InStock(10)
                        )
                    )
                ),
                CatalogProduct(
                    productId = "ID-2",
                    name = "Second",
                    availability = CatalogAvailability.AVAILABLE,
                    thumbnailUrl = null,
                    variants = listOf(
                        CatalogVariant(
                            variantId = "ID-1",
                            name = "Colliding",
                            price = Money.ofMinor(299L, CurrencyCode("USD")),
                            stockState = CatalogStockState.InStock(10)
                        )
                    )
                )
            ),
            nextCursor = null,
            hasNextPage = false,
            totalCount = 2,
            isStale = false,
            updatedAtEpochMs = 1000L,
            allowsOrdering = true
        )
        val useCase = GetCatalogProductsUseCaseImpl(session, fakeRepository { Result.success(collidingPage) })

        val result = useCase(customer, request)

        assertTrue(result.isFailure)
        assertEquals(
            CatalogDataErrorReason.ID_COLLISION,
            (result.exceptionOrNull() as CatalogDataException).reason
        )
    }

    private suspend fun runExpectingCancellation(block: suspend () -> Unit): Boolean = try {
        block()
        false
    } catch (_: CancellationException) {
        true
    }

    private fun fakeRepository(handler: suspend (CatalogPageRequest) -> Result<CatalogPageResult>): CatalogRepository =
        object : CatalogRepository {
            override suspend fun getPage(
                accessScope: AccessScope?,
                request: CatalogPageRequest
            ): Result<CatalogPageResult> = handler(request)
        }

    private fun samplePage(): CatalogPageResult = CatalogPageResult(
        products = listOf(
            CatalogProduct(
                productId = "UHJvZHVjdDoxNTI=",
                name = "Apple Juice",
                availability = CatalogAvailability.AVAILABLE,
                thumbnailUrl = "https://cdn.example/apple.png",
                variants = listOf(
                    CatalogVariant(
                        variantId = "UHJvZHVjdFZhcmlhbnQ6Mzg0",
                        name = "1L",
                        price = Money.ofMinor(199L, CurrencyCode("USD")),
                        stockState = CatalogStockState.InStock(50)
                    )
                )
            )
        ),
        nextCursor = null,
        hasNextPage = false,
        totalCount = 1,
        isStale = false,
        updatedAtEpochMs = 1000L,
        allowsOrdering = true
    )

    private class FakeSessionReader(initial: AccessScope?) : SessionReader {
        override val access = MutableStateFlow(initial)
    }
}
