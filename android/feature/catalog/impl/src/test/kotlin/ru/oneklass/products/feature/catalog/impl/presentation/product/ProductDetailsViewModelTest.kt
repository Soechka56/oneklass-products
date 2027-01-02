package ru.oneklass.products.feature.catalog.impl.presentation.product

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot
import ru.oneklass.products.feature.cart.api.domain.repository.CartQuantity
import ru.oneklass.products.feature.cart.api.domain.repository.CartReader
import ru.oneklass.products.feature.cart.api.domain.usecase.SetCartQuantityUseCase
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataErrorReason
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProductDetails
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetProductDetailsUseCase

@OptIn(ExperimentalCoroutinesApi::class)
class ProductDetailsViewModelTest {
    private val store = StoreId("store-1")
    private val buyer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )

    @Test
    fun `when multi-variant product loads then user selects variant explicitly and updates cart quantity`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val usd = CurrencyCode("USD")
        val multiVariant = CatalogProduct(
            productId = "prod-tee",
            name = "Monospace Tee",
            availability = CatalogAvailability.AVAILABLE,
            thumbnailUrl = null,
            variants = listOf(
                CatalogVariant("var-s", "S", Money.ofMinor(1600L, usd), CatalogStockState.InStock(10)),
                CatalogVariant("var-m", "M", Money.ofMinor(1600L, usd), CatalogStockState.InStock(5))
            )
        )
        val details = CatalogProductDetails(
            product = multiVariant,
            description = "Cotton tee",
            categoryName = "Apparel",
            sku = "TEE-01"
        )
        val writes = mutableListOf<CartQuantity>()

        val vm = ProductDetailsViewModel(
            productId = "prod-tee",
            session = object : SessionReader {
                override val access = sessionFlow.asStateFlow()
            },
            getProductDetails = object : GetProductDetailsUseCase {
                override suspend fun invoke(
                    origin: AccessScope?,
                    productId: String,
                    channelSlug: String
                ): Result<CatalogProductDetails> = Result.success(details)
            },
            cartReader = object : CartReader {
                override val cart = MutableStateFlow(CartSnapshot.EMPTY).asStateFlow()
            },
            setCartQuantity = object : SetCartQuantityUseCase {
                override suspend fun invoke(origin: AccessScope, target: CartQuantity): Result<CartQuantity> {
                    writes += target
                    return Result.success(target)
                }
            },
            analytics = AnalyticsTracker { }
        )
        try {
            runCurrent()
            val loaded = vm.state.value as ProductDetailsUiState.Content
            assertNull("Multi-variant product must require explicit selection", loaded.selectedVariantId)
            assertEquals("Cotton tee", loaded.extraInfo.description)

            vm.onIntent(ProductDetailsIntent.VariantSelected("var-m"))
            runCurrent()
            assertEquals("var-m", (vm.state.value as ProductDetailsUiState.Content).selectedVariantId)

            vm.onIntent(ProductDetailsIntent.QuantityChanged("prod-tee", "var-m", 2))
            runCurrent()
            assertEquals(listOf(CartQuantity("var-m", 2)), writes)
            assertEquals(2, (vm.state.value as ProductDetailsUiState.Content).quantitiesByVariantId["var-m"])
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when product is missing or staff opens PDP then Unavailable state renders`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)

        val vm = ProductDetailsViewModel(
            productId = "missing",
            session = object : SessionReader {
                override val access = sessionFlow.asStateFlow()
            },
            getProductDetails = object : GetProductDetailsUseCase {
                override suspend fun invoke(
                    origin: AccessScope?,
                    productId: String,
                    channelSlug: String
                ): Result<CatalogProductDetails> =
                    Result.failure(CatalogDataException(CatalogDataErrorReason.MISSING_PRODUCTS, "Missing"))
            },
            cartReader = object : CartReader {
                override val cart = MutableStateFlow(CartSnapshot.EMPTY).asStateFlow()
            },
            setCartQuantity = object : SetCartQuantityUseCase {
                override suspend fun invoke(origin: AccessScope, target: CartQuantity): Result<CartQuantity> =
                    Result.success(target)
            },
            analytics = AnalyticsTracker { }
        )
        try {
            runCurrent()
            assertTrue(vm.state.value is ProductDetailsUiState.Unavailable)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when variant is selected then SavedStateHandle restores selectedVariantId after process recreation`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
            val usd = CurrencyCode("USD")
            val multiVariant = CatalogProduct(
                productId = "prod-tee",
                name = "Monospace Tee",
                availability = CatalogAvailability.AVAILABLE,
                thumbnailUrl = null,
                variants = listOf(
                    CatalogVariant("var-s", "S", Money.ofMinor(1600L, usd), CatalogStockState.InStock(10)),
                    CatalogVariant("var-m", "M", Money.ofMinor(1600L, usd), CatalogStockState.InStock(5))
                )
            )
            val details = CatalogProductDetails(
                product = multiVariant,
                description = "Cotton tee",
                categoryName = "Apparel",
                sku = "TEE-01"
            )
            val handle = SavedStateHandle()
            val detailsUseCase = object : GetProductDetailsUseCase {
                override suspend fun invoke(
                    origin: AccessScope?,
                    productId: String,
                    channelSlug: String
                ): Result<CatalogProductDetails> = Result.success(details)
            }
            val cartReader = object : CartReader {
                override val cart = MutableStateFlow(CartSnapshot.EMPTY).asStateFlow()
            }
            val setCart = object : SetCartQuantityUseCase {
                override suspend fun invoke(origin: AccessScope, target: CartQuantity): Result<CartQuantity> =
                    Result.success(target)
            }

            val firstVm = ProductDetailsViewModel(
                productId = "prod-tee",
                session = object : SessionReader {
                    override val access = sessionFlow.asStateFlow()
                },
                getProductDetails = detailsUseCase,
                cartReader = cartReader,
                setCartQuantity = setCart,
                analytics = AnalyticsTracker { },
                savedStateHandle = handle
            )
            try {
                runCurrent()
                firstVm.onIntent(ProductDetailsIntent.VariantSelected("var-m"))
                runCurrent()
                assertEquals("var-m", (firstVm.state.value as ProductDetailsUiState.Content).selectedVariantId)
            } finally {
                firstVm.viewModelScope.cancel()
                runCurrent()
            }

            val restoredVm = ProductDetailsViewModel(
                productId = "prod-tee",
                session = object : SessionReader {
                    override val access = sessionFlow.asStateFlow()
                },
                getProductDetails = detailsUseCase,
                cartReader = cartReader,
                setCartQuantity = setCart,
                analytics = AnalyticsTracker { },
                savedStateHandle = handle
            )
            try {
                runCurrent()
                assertEquals("var-m", (restoredVm.state.value as ProductDetailsUiState.Content).selectedVariantId)
            } finally {
                restoredVm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }
}
