package ru.oneklass.products.feature.cart.impl.presentation.basket

import ru.oneklass.products.core.model.Money

internal data class QuantityControlState(
    val displayCount: Int,
    val canDecrease: Boolean,
    val canIncrease: Boolean,
    val isLocked: Boolean
)

internal enum class CartCheckoutBlockReason {
    EMPTY,
    REVIEW_OPEN,
    UPDATING,
    CAPABILITY_DISABLED,
    STORE_MISSING,
    LINE_ISSUES,
    OWNER_DISABLED
}

internal fun resolveQuantityControlState(line: CartLineUiModel, canEditLines: Boolean): QuantityControlState {
    val isLocked = line.isUpdating || !canEditLines || !line.canEdit
    if (isLocked) {
        return QuantityControlState(
            displayCount = line.confirmedQuantity,
            canDecrease = false,
            canIncrease = false,
            isLocked = true
        )
    }
    val canIncrease = when (val availability = line.availability) {
        CartLineAvailability.InStock -> line.confirmedQuantity < Int.MAX_VALUE
        is CartLineAvailability.LowStock -> {
            val limit = availability.availableQuantity
            limit != null && line.confirmedQuantity < limit && line.confirmedQuantity < Int.MAX_VALUE
        }
        CartLineAvailability.Unavailable -> false
    }
    return QuantityControlState(
        displayCount = line.confirmedQuantity,
        canDecrease = line.confirmedQuantity > 0,
        canIncrease = canIncrease,
        isLocked = false
    )
}

internal fun hasBlockingLineIssue(line: CartLineUiModel): Boolean = when (val availability = line.availability) {
    CartLineAvailability.InStock -> false
    CartLineAvailability.Unavailable -> line.confirmedQuantity > 0
    is CartLineAvailability.LowStock ->
        availability.availableQuantity == null || line.confirmedQuantity > availability.availableQuantity
}

internal fun resolveCheckoutBlockReason(state: CartUiState): CartCheckoutBlockReason? = when {
    state.lines.isEmpty() -> CartCheckoutBlockReason.EMPTY
    state.changesSheet != null -> CartCheckoutBlockReason.REVIEW_OPEN
    state.isClearingCart || state.lines.any { it.isUpdating } -> CartCheckoutBlockReason.UPDATING
    !state.capabilities.canCheckout -> CartCheckoutBlockReason.CAPABILITY_DISABLED
    state.fulfillment.storeName.isNullOrBlank() -> CartCheckoutBlockReason.STORE_MISSING
    state.lines.any(::hasBlockingLineIssue) -> CartCheckoutBlockReason.LINE_ISSUES
    !state.isCheckoutEnabledByOwner -> CartCheckoutBlockReason.OWNER_DISABLED
    else -> null
}

internal fun isZeroAmount(amount: Money?): Boolean = amount != null && amount.minorUnits == 0L

internal fun resolveLineAccessibilityTitle(line: CartLineUiModel): String {
    val variant = line.variantTitle?.trim().orEmpty()
    return if (variant.isEmpty()) line.productName else "${line.productName}, $variant"
}

internal fun canRemoveLine(line: CartLineUiModel, canEditLines: Boolean, isClearingCart: Boolean): Boolean =
    canEditLines && line.canEdit && !line.isUpdating && !isClearingCart

internal fun canRetryLineSave(line: CartLineUiModel, canEditLines: Boolean, isClearingCart: Boolean): Boolean =
    canRemoveLine(line, canEditLines, isClearingCart) &&
        !line.saveErrorMessage.isNullOrBlank() &&
        line.retryQuantity != null

internal fun canClearCart(state: CartUiState): Boolean = state.lines.isNotEmpty() &&
    state.capabilities.canClearCart &&
    !state.isClearingCart &&
    state.lines.none { it.isUpdating }

internal fun canInvokeChangesConsent(state: CartChangesUiState): Boolean =
    state.canConfirmChanges && !state.isSubmitting && !state.hasBlockingChanges

internal fun canSubmitChanges(state: CartChangesUiState): Boolean = state.canConfirm

internal fun formatChangesConsentToggle(state: CartChangesUiState, consented: Boolean): CartIntent.SetChangesConsent =
    CartIntent.SetChangesConsent(
        revision = state.revision,
        consented = consented
    )
