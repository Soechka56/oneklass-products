package ru.oneklass.products.feature.cart.impl.presentation.basket

import ru.oneklass.products.core.common.mvi.UiEffect
import ru.oneklass.products.core.common.mvi.UiIntent
import ru.oneklass.products.core.common.mvi.UiState
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money

data class CartCapabilities(
    val canSelectFulfillment: Boolean = true,
    val canChangeStore: Boolean = true,
    val canEditLines: Boolean = true,
    val canClearCart: Boolean = true,
    val canCheckout: Boolean = true
)

sealed interface CartLineAvailability {
    data object InStock : CartLineAvailability

    data class LowStock(val availableQuantity: Int? = null) : CartLineAvailability {
        init {
            require(availableQuantity == null || availableQuantity >= 0) {
                "Available quantity must be non-negative"
            }
        }
    }

    data object Unavailable : CartLineAvailability
}

data class CartLineUiModel(
    val lineId: String,
    val variantId: String,
    val productName: String,
    val variantTitle: String? = null,
    val unitLabel: String? = null,
    val thumbnailUrl: String? = null,
    val unitPrice: Money,
    val previousUnitPrice: Money? = null,
    val confirmedQuantity: Int,
    val lineTotal: Money,
    val previousLineTotal: Money? = null,
    val availability: CartLineAvailability = CartLineAvailability.InStock,
    val isFinalPrice: Boolean = false,
    val isAdultOnly: Boolean = false,
    val isUpdating: Boolean = false,
    val saveErrorMessage: String? = null,
    val retryQuantity: Int? = null,
    val canEdit: Boolean = true
) {
    init {
        require(lineId.isNotBlank()) { "Line ID must not be blank" }
        require(variantId.isNotBlank()) { "Variant ID must not be blank" }
        require(confirmedQuantity >= 0) { "Confirmed quantity must be non-negative" }
        require(retryQuantity == null || retryQuantity >= 0) { "Retry quantity must be non-negative" }
    }

    val hasPriceChange: Boolean
        get() = previousUnitPrice != null && previousUnitPrice != unitPrice

    val isUnavailable: Boolean
        get() = availability == CartLineAvailability.Unavailable
}

data class CartFulfillmentUiState(
    val selected: FulfillmentType = FulfillmentType.PICKUP,
    val storeName: String? = null,
    val storeAddress: String? = null,
    val deliveryAddress: String? = null
)

data class CartSummaryUiModel(
    val itemCount: Int,
    val goodsSubtotal: Money?,
    val discountAmount: Money? = null,
    val promoLabel: String? = null,
    val promoNotice: String? = null,
    val deliveryFee: Money? = null,
    val total: Money?,
    val note: String? = null
) {
    init {
        require(itemCount >= 0) { "Item count must be non-negative" }
    }
}

data class CartChangeLineUiModel(
    val lineId: String,
    val variantId: String,
    val productName: String,
    val variantTitle: String? = null,
    val previousUnitPrice: Money? = null,
    val updatedUnitPrice: Money? = null,
    val previousQuantity: Int? = null,
    val updatedQuantity: Int? = null,
    val previousLineTotal: Money? = null,
    val updatedLineTotal: Money? = null,
    val reason: String? = null,
    val isRemoved: Boolean = false
) {
    init {
        require(lineId.isNotBlank()) { "Line ID must not be blank" }
        require(variantId.isNotBlank()) { "Variant ID must not be blank" }
    }
}

data class CartChangesUiState(
    val revision: String,
    val items: List<CartChangeLineUiModel>,
    val previousTotal: Money? = null,
    val updatedTotal: Money? = null,
    val previousDeliveryFee: Money? = null,
    val updatedDeliveryFee: Money? = null,
    val consentedRevision: String? = null,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val hasBlockingChanges: Boolean = false,
    val canConfirmChanges: Boolean = true
) {
    init {
        require(revision.isNotBlank()) { "Changes revision must not be blank" }
    }

    // Согласие привязано к конкретной ревизии, поэтому новое изменение автоматически его сбрасывает.
    val isConsentCurrent: Boolean
        get() = consentedRevision != null && consentedRevision == revision

    val isConsentInvalidated: Boolean
        get() = consentedRevision != null && consentedRevision != revision

    val canConfirm: Boolean
        get() = canConfirmChanges && !isSubmitting && !hasBlockingChanges && isConsentCurrent
}

data class CartUiState(
    val lines: List<CartLineUiModel> = emptyList(),
    val fulfillment: CartFulfillmentUiState = CartFulfillmentUiState(),
    val summary: CartSummaryUiModel = CartSummaryUiModel(
        itemCount = 0,
        goodsSubtotal = null,
        total = null
    ),
    val isClearConfirmationVisible: Boolean = false,
    val isClearingCart: Boolean = false,
    val screenErrorMessage: String? = null,
    val changesSheet: CartChangesUiState? = null,
    val capabilities: CartCapabilities = CartCapabilities(),
    val isCheckoutEnabledByOwner: Boolean = true
) : UiState

sealed interface CartIntent : UiIntent {
    data object NavigateToCatalog : CartIntent

    data class SelectFulfillment(val fulfillment: FulfillmentType) : CartIntent

    data object ChangeStore : CartIntent

    data class SetLineQuantity(val lineId: String, val variantId: String, val quantity: Int) : CartIntent

    data class RemoveLine(val lineId: String, val variantId: String) : CartIntent

    data class RetryLineSave(val lineId: String, val variantId: String, val quantity: Int) : CartIntent

    data object RequestClearCart : CartIntent

    data object ConfirmClearCart : CartIntent

    data object DismissClearCart : CartIntent

    data object ProceedToCheckout : CartIntent

    data class SetChangesConsent(val revision: String, val consented: Boolean) : CartIntent

    data class ConfirmChanges(val revision: String) : CartIntent

    data object DismissChanges : CartIntent
}

sealed interface CartEffect : UiEffect {
    data object NavigateToCatalog : CartEffect

    data object OpenStorePicker : CartEffect

    data class OpenCheckout(val fulfillment: FulfillmentType) : CartEffect
}
