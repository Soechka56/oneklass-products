package ru.oneklass.products.feature.catalog.impl.presentation.product

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ru.oneklass.products.core.common.analytics.AnalyticsScreen
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.mvi.MviViewModel
import ru.oneklass.products.core.common.mvi.UiEffect
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.repository.CartQuantity
import ru.oneklass.products.feature.cart.api.domain.repository.CartReader
import ru.oneklass.products.feature.cart.api.domain.usecase.SetCartQuantityUseCase
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataErrorReason
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProductDetails
import ru.oneklass.products.feature.catalog.api.domain.usecase.GetProductDetailsUseCase
import ru.oneklass.products.feature.catalog.impl.presentation.browse.CatalogChannelResolver

/** Одноразовые эффекты карточки товара (PDP). */
sealed interface ProductDetailsEffect : UiEffect {
    data object NavigateBack : ProductDetailsEffect

    data object RequireCustomerSignIn : ProductDetailsEffect

    data object OpenLocationPicker : ProductDetailsEffect
}

/**
 * MVI ViewModel карточки товара (B4), загружающий реальные детали из Saleor
 * и синхронизирующий выбор варианта и количество с удалённой корзиной.
 */
class ProductDetailsViewModel(
    private val productId: String,
    private val session: SessionReader,
    private val getProductDetails: GetProductDetailsUseCase,
    private val cartReader: CartReader,
    private val setCartQuantity: SetCartQuantityUseCase,
    analytics: AnalyticsTracker,
    private val channelResolver: CatalogChannelResolver = CatalogChannelResolver { DEFAULT_CHANNEL_SLUG },
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : MviViewModel<ProductDetailsUiState, ProductDetailsIntent, ProductDetailsEffect>(
    initialState = ProductDetailsUiState.Loading,
    screen = AnalyticsScreen("product_details"),
    analyticsTracker = analytics
) {
    private var loadJob: Job? = null
    private var latestQuantities: Map<String, Int> = cartReader.cart.value.quantitiesByVariantId

    init {
        viewModelScope.launch {
            cartReader.cart.collect { snapshot ->
                latestQuantities = snapshot.quantitiesByVariantId
                reduce { current ->
                    if (current is ProductDetailsUiState.Content) {
                        current.copy(quantitiesByVariantId = latestQuantities)
                    } else {
                        current
                    }
                }
            }
        }
        viewModelScope.launch {
            session.access.collect {
                loadDetails()
            }
        }
    }

    override fun onIntent(intent: ProductDetailsIntent) {
        when (intent) {
            ProductDetailsIntent.BackClicked -> sendEffect(ProductDetailsEffect.NavigateBack)
            ProductDetailsIntent.RetryClicked -> loadDetails()
            is ProductDetailsIntent.VariantSelected -> selectVariant(intent.variantId)
            is ProductDetailsIntent.QuantityChanged -> submitQuantity(intent.variantId, intent.quantity)
        }
    }

    private fun selectVariant(variantId: String) {
        reduce { current ->
            if (current is ProductDetailsUiState.Content &&
                current.product.variants.any { it.variantId == variantId }
            ) {
                savedStateHandle[KEY_SELECTED_VARIANT_ID] = variantId
                current.copy(selectedVariantId = variantId, quantityError = null)
            } else {
                current
            }
        }
    }

    private fun loadDetails() {
        val origin = session.access.value
        if (origin?.role == UserRole.EMPLOYEE) {
            loadJob?.cancel()
            reduce { ProductDetailsUiState.Unavailable(canRetry = false) }
            return
        }

        loadJob?.cancel()
        val channel = channelResolver.resolveChannelSlug(origin?.activeStoreId)
        val previousSelected = (state.value as? ProductDetailsUiState.Content)?.selectedVariantId
            ?: savedStateHandle.get<String>(KEY_SELECTED_VARIANT_ID)?.takeIf { it.isNotBlank() }
        reduce { ProductDetailsUiState.Loading }

        loadJob = viewModelScope.launch {
            val result = getProductDetails(origin = origin, productId = productId, channelSlug = channel)
            if (isOriginCurrent(origin)) {
                result.fold(
                    onSuccess = { details -> applyLoadedDetails(details, previousSelected) },
                    onFailure = ::applyLoadFailure
                )
            }
        }
    }

    private fun applyLoadedDetails(details: CatalogProductDetails, previousSelectedVariantId: String?) {
        val preservedSelection = previousSelectedVariantId?.takeIf { id ->
            details.product.variants.any { it.variantId == id }
        }
        savedStateHandle[KEY_SELECTED_VARIANT_ID] = preservedSelection
        reduce {
            ProductDetailsUiState.Content(
                product = details.product,
                selectedVariantId = preservedSelection,
                quantitiesByVariantId = latestQuantities,
                allowsOrdering = details.allowsOrdering,
                isStale = details.isStale,
                extraInfo = ProductExtraInfo(
                    sku = details.sku,
                    categoryLabel = details.categoryName,
                    description = details.description
                )
            )
        }
    }

    private fun applyLoadFailure(error: Throwable) {
        val isUnavailable = error is CatalogDataException &&
            error.reason == CatalogDataErrorReason.MISSING_PRODUCTS
        reduce {
            if (isUnavailable) {
                ProductDetailsUiState.Unavailable(canRetry = false)
            } else {
                ProductDetailsUiState.Error(canRetry = true)
            }
        }
    }

    private fun submitQuantity(variantId: String, targetQuantity: Int) {
        val origin = session.access.value
        val content = state.value as? ProductDetailsUiState.Content
        when {
            content == null -> Unit
            origin == null || origin.role != UserRole.CUSTOMER -> sendEffect(ProductDetailsEffect.RequireCustomerSignIn)
            origin.activeStoreId == null -> sendEffect(ProductDetailsEffect.OpenLocationPicker)
            variantId in content.pendingVariantIds -> Unit
            else -> launchQuantityUpdate(origin, variantId, targetQuantity)
        }
    }

    private fun sendEffect(effect: ProductDetailsEffect) {
        viewModelScope.launch { emitEffect(effect) }
    }

    private fun launchQuantityUpdate(origin: AccessScope, variantId: String, targetQuantity: Int) {
        reduce { current ->
            if (current is ProductDetailsUiState.Content) {
                current.copy(
                    pendingVariantIds = current.pendingVariantIds + variantId,
                    quantityError = null
                )
            } else {
                current
            }
        }
        viewModelScope.launch {
            try {
                val result = setCartQuantity(origin, CartQuantity(variantId, targetQuantity))
                if (isOriginCurrent(origin)) {
                    result.fold(
                        onSuccess = { confirmed -> applyConfirmedQuantity(confirmed) },
                        onFailure = { error -> applyQuantityError(error) }
                    )
                }
            } finally {
                reduce { current ->
                    if (current is ProductDetailsUiState.Content) {
                        current.copy(pendingVariantIds = current.pendingVariantIds - variantId)
                    } else {
                        current
                    }
                }
            }
        }
    }

    private fun applyConfirmedQuantity(confirmed: CartQuantity) {
        val updated = LinkedHashMap(latestQuantities)
        if (confirmed.quantity == 0) {
            updated.remove(confirmed.variantId)
        } else {
            updated[confirmed.variantId] = confirmed.quantity
        }
        latestQuantities = updated
        reduce { current ->
            if (current is ProductDetailsUiState.Content) {
                current.copy(quantitiesByVariantId = updated, quantityError = null)
            } else {
                current
            }
        }
    }

    private fun applyQuantityError(error: Throwable) {
        reduce { current ->
            if (current is ProductDetailsUiState.Content) {
                current.copy(quantityError = error.message?.takeIf { it.isNotBlank() })
            } else {
                current
            }
        }
    }

    private fun isOriginCurrent(origin: AccessScope?): Boolean {
        val current = session.access.value
        return when (origin) {
            null -> current == null
            else -> !origin.isStaleFor(current)
        }
    }

    companion object {
        const val DEFAULT_CHANNEL_SLUG: String = "default-channel"
        internal const val KEY_SELECTED_VARIANT_ID: String = "product_details_selected_variant_id"
    }
}
