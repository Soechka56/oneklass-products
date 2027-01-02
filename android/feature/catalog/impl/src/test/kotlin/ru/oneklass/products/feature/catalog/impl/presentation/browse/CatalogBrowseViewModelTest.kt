package ru.oneklass.products.feature.catalog.impl.presentation.browse

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.model.CartLine
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot
import ru.oneklass.products.feature.cart.api.domain.repository.CartQuantity
import ru.oneklass.products.feature.cart.api.domain.repository.CartReader
import ru.oneklass.products.feature.cart.api.domain.usecase.SetCartQuantityUseCase
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogCategoryInfo
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageResult
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetCatalogCategoriesUseCase
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetCatalogProductsUseCase

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogBrowseViewModelTest {
    private val store = StoreId("store-1")
    private val buyer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when buyer browses paginates searches and changes quantity then cart and catalog stay in sync`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val cartFlow = MutableStateFlow(CartSnapshot.EMPTY)
        val writes = mutableListOf<CartQuantity>()
        val getCatalog = createStubCatalogUseCase()
        val setCart = object : SetCartQuantityUseCase {
            override suspend fun invoke(origin: AccessScope, target: CartQuantity): Result<CartQuantity> {
                writes += target
                return Result.success(target)
            }
        }

        val vm = CatalogBrowseViewModel(
            session = object : SessionReader {
                override val access = sessionFlow.asStateFlow()
            },
            getCatalogProducts = getCatalog,
            cartReader = object : CartReader {
                override val cart = cartFlow.asStateFlow()
            },
            setCartQuantity = setCart,
            analytics = AnalyticsTracker { }
        )
        try {
            runCurrent()
            assertEquals(listOf("p1"), vm.state.value.items.map { it.product.productId })
            assertTrue(vm.state.value.hasNextPage)

            vm.onIntent(CatalogBrowseIntent.LoadNextPage)
            runCurrent()
            assertEquals(listOf("p1", "p2"), vm.state.value.items.map { it.product.productId })
            assertFalse(vm.state.value.hasNextPage)

            vm.onIntent(CatalogBrowseIntent.ChangeVariantQuantity("p1", "v1", 2))
            runCurrent()
            assertEquals(listOf(CartQuantity("v1", 2)), writes)
            assertEquals(2, vm.state.value.cartQuantitiesByVariantId["v1"])

            // Внешнее обновление CartReader мгновенно отражается в каталоге.
            val usd = CurrencyCode("USD")
            cartFlow.value = CartSnapshot(
                lines = listOf(
                    CartLine(
                        "l1",
                        "p1",
                        "v1",
                        "Apple",
                        "1L",
                        quantity = 3,
                        unitPrice = Money.ofMinor(199L, usd),
                        totalPrice = Money.ofMinor(597L, usd)
                    )
                ),
                totalQuantity = 3
            )
            runCurrent()
            assertEquals(3, vm.state.value.cartQuantitiesByVariantId["v1"])

            vm.onIntent(CatalogBrowseIntent.ChangeQuery("juice"))
            runCurrent()
            assertEquals(listOf("p-search"), vm.state.value.items.map { it.product.productId })
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when guest taps quantity then RequireCustomerSignIn effect fires without writing cart`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(null)
        val effects = mutableListOf<CatalogBrowseEffect>()
        var cartCalled = false

        val vm = CatalogBrowseViewModel(
            session = object : SessionReader {
                override val access = sessionFlow.asStateFlow()
            },
            getCatalogProducts = createStubCatalogUseCase(),
            cartReader = object : CartReader {
                override val cart = MutableStateFlow(CartSnapshot.EMPTY).asStateFlow()
            },
            setCartQuantity = object : SetCartQuantityUseCase {
                override suspend fun invoke(origin: AccessScope, target: CartQuantity): Result<CartQuantity> {
                    cartCalled = true
                    error("Guest must not mutate cart")
                }
            },
            analytics = AnalyticsTracker { }
        )
        val collector = launch { vm.effects.collect { effects += it } }
        try {
            runCurrent()
            vm.onIntent(CatalogBrowseIntent.ChangeVariantQuantity("p1", "v1", 1))
            runCurrent()

            assertFalse(cartCalled)
            assertEquals(listOf(CatalogBrowseEffect.RequireCustomerSignIn), effects)
        } finally {
            collector.cancel()
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when categories load and filter changes then products reload and SavedStateHandle persists`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(null)
        val recordedRequests = mutableListOf<CatalogPageRequest>()
        val handle = SavedStateHandle()
        val catalogUseCase = object : GetCatalogProductsUseCase {
            override suspend fun invoke(origin: AccessScope?, request: CatalogPageRequest): Result<CatalogPageResult> {
                recordedRequests += request
                val id = when {
                    request.categoryId == "cat-drinks" && request.query == "apple" -> "p-cat-query"
                    request.categoryId == "cat-drinks" -> "p-cat"
                    else -> "p-all"
                }
                return Result.success(
                    CatalogPageResult(listOf(sampleProduct(id, "v-$id")), null, false, 1, false, 100L)
                )
            }

            override suspend fun invoke(request: CatalogPageRequest): Result<CatalogPageResult> = invoke(null, request)
        }
        val categoriesUseCase = object : GetCatalogCategoriesUseCase {
            override suspend fun invoke(origin: AccessScope?, channelSlug: String): Result<List<CatalogCategoryInfo>> =
                Result.success(
                    listOf(
                        CatalogCategoryInfo("cat-drinks", "Drinks"),
                        CatalogCategoryInfo("cat-bakery", "Bakery")
                    )
                )

            override suspend fun invoke(channelSlug: String): Result<List<CatalogCategoryInfo>> =
                invoke(null, channelSlug)
        }

        val vm = CatalogBrowseViewModel(
            session = object : SessionReader {
                override val access = sessionFlow.asStateFlow()
            },
            getCatalogProducts = catalogUseCase,
            cartReader = object : CartReader {
                override val cart = MutableStateFlow(CartSnapshot.EMPTY).asStateFlow()
            },
            setCartQuantity = object : SetCartQuantityUseCase {
                override suspend fun invoke(origin: AccessScope, target: CartQuantity): Result<CartQuantity> =
                    Result.success(target)
            },
            analytics = AnalyticsTracker { },
            getCatalogCategories = categoriesUseCase,
            savedStateHandle = handle
        )
        try {
            runCurrent()
            assertEquals(
                listOf(CatalogCategory("cat-drinks", "Drinks"), CatalogCategory("cat-bakery", "Bakery")),
                vm.state.value.categories
            )
            assertEquals(listOf("p-all"), vm.state.value.items.map { it.product.productId })

            vm.onIntent(CatalogBrowseIntent.SelectCategory("cat-drinks"))
            runCurrent()
            assertEquals("cat-drinks", vm.state.value.selectedCategoryId)
            assertEquals(listOf("p-cat"), vm.state.value.items.map { it.product.productId })

            // ResetFilters при активной категории без query сбрасывает категорию и перезагружает товары.
            vm.onIntent(CatalogBrowseIntent.ResetFilters)
            runCurrent()
            assertNull(vm.state.value.selectedCategoryId)
            assertEquals(listOf("p-all"), vm.state.value.items.map { it.product.productId })

            // Изменяем query + category + fulfillment и проверяем восстановление через SavedStateHandle.
            vm.onIntent(CatalogBrowseIntent.SelectCategory("cat-drinks"))
            vm.onIntent(CatalogBrowseIntent.ChangeQuery("apple"))
            vm.onIntent(CatalogBrowseIntent.SelectFulfillment(FulfillmentType.DELIVERY))
            runCurrent()
            assertEquals(listOf("p-cat-query"), vm.state.value.items.map { it.product.productId })
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
        }

        // Симулируем пересоздание ViewModel после смерти процесса с тем же SavedStateHandle.
        val restoredVm = CatalogBrowseViewModel(
            session = object : SessionReader {
                override val access = sessionFlow.asStateFlow()
            },
            getCatalogProducts = catalogUseCase,
            cartReader = object : CartReader {
                override val cart = MutableStateFlow(CartSnapshot.EMPTY).asStateFlow()
            },
            setCartQuantity = object : SetCartQuantityUseCase {
                override suspend fun invoke(origin: AccessScope, target: CartQuantity): Result<CartQuantity> =
                    Result.success(target)
            },
            analytics = AnalyticsTracker { },
            getCatalogCategories = categoriesUseCase,
            savedStateHandle = handle
        )
        try {
            runCurrent()
            assertEquals("apple", restoredVm.state.value.query)
            assertEquals("cat-drinks", restoredVm.state.value.selectedCategoryId)
            assertEquals(FulfillmentType.DELIVERY, restoredVm.state.value.fulfillmentType)
            assertEquals(listOf("p-cat-query"), restoredVm.state.value.items.map { it.product.productId })
            assertEquals("cat-drinks", recordedRequests.last().categoryId)
            assertEquals("apple", recordedRequests.last().query)
        } finally {
            restoredVm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when categories fail to load then catalog products still render without error`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(null)
        val vm = CatalogBrowseViewModel(
            session = object : SessionReader {
                override val access = sessionFlow.asStateFlow()
            },
            getCatalogProducts = createStubCatalogUseCase(),
            cartReader = object : CartReader {
                override val cart = MutableStateFlow(CartSnapshot.EMPTY).asStateFlow()
            },
            setCartQuantity = object : SetCartQuantityUseCase {
                override suspend fun invoke(origin: AccessScope, target: CartQuantity): Result<CartQuantity> =
                    Result.success(target)
            },
            analytics = AnalyticsTracker { },
            getCatalogCategories = object : GetCatalogCategoriesUseCase {
                override suspend fun invoke(
                    origin: AccessScope?,
                    channelSlug: String
                ): Result<List<CatalogCategoryInfo>> = Result.failure(IllegalStateException("categories offline"))

                override suspend fun invoke(channelSlug: String): Result<List<CatalogCategoryInfo>> =
                    invoke(null, channelSlug)
            }
        )
        try {
            runCurrent()
            assertTrue(vm.state.value.categories.isEmpty())
            assertEquals(listOf("p1"), vm.state.value.items.map { it.product.productId })
            assertNull(vm.state.value.initialError)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private fun createStubCatalogUseCase(): GetCatalogProductsUseCase = object : GetCatalogProductsUseCase {
        override suspend fun invoke(origin: AccessScope?, request: CatalogPageRequest): Result<CatalogPageResult> =
            when {
                request.query == "juice" -> Result.success(
                    CatalogPageResult(listOf(sampleProduct("p-search", "v-s")), null, false, 1, false, 100L)
                )
                request.pageIndex == 0 -> Result.success(
                    CatalogPageResult(listOf(sampleProduct("p1", "v1")), "cursor-1", true, 2, false, 100L)
                )
                else -> Result.success(
                    CatalogPageResult(listOf(sampleProduct("p2", "v2")), null, false, 2, false, 100L)
                )
            }

        override suspend fun invoke(request: CatalogPageRequest): Result<CatalogPageResult> = invoke(null, request)
    }

    private fun sampleProduct(productId: String, variantId: String): CatalogProduct = CatalogProduct(
        productId = productId,
        name = "Item $productId",
        availability = CatalogAvailability.AVAILABLE,
        thumbnailUrl = null,
        variants = listOf(
            CatalogVariant(variantId, "1L", Money.ofMinor(199L, CurrencyCode("USD")), CatalogStockState.InStock(10))
        )
    )
}
