package ru.oneklass.products.feature.cart.impl.presentation.basket

import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.feature.cart.api.domain.model.CartLine
import ru.oneklass.products.feature.cart.api.domain.model.CartLineIssue
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot

internal data class LineErrorState(
    val message: String,
    val retryQuantity: Int? = null,
    val availabilityOverride: CartLineAvailability? = null
)

internal data class CartChangesDiffInput(
    val baselineSnapshot: CartSnapshot?,
    val freshSnapshot: CartSnapshot,
    val unacknowledgedPriorPrices: Map<String, Money>,
    val acknowledgedPrices: Map<String, Money>,
    val includeSnapshotPriorPrices: Boolean,
    val revision: String,
    val previousConsentRevision: String?,
    val messageProvider: CartMessageProvider
)

internal data class CartUiProjectionInput(
    val snapshot: CartSnapshot?,
    val storeName: String?,
    val fulfillment: FulfillmentType,
    val updatingVariantIds: Set<String>,
    val lineErrors: Map<String, LineErrorState>,
    val unacknowledgedPriorPrices: Map<String, Money>,
    val acknowledgedPrices: Map<String, Money>,
    val isClearConfirmationVisible: Boolean,
    val isClearingCart: Boolean,
    val screenErrorMessage: String?,
    val changesSheet: CartChangesUiState?,
    val isCustomerWithStore: Boolean
)

internal object CartUiMapper {
    fun snapshotMatchesScope(snapshot: CartSnapshot, userId: UserId, storeId: StoreId): Boolean {
        val snapshotScope = snapshot.scope ?: return false
        return snapshotScope.userId == userId && snapshotScope.storeId == storeId
    }

    fun mapState(input: CartUiProjectionInput): CartUiState {
        val snapshot = input.snapshot
        val mappedLines = snapshot?.lines.orEmpty().map { line ->
            mapLine(
                line = line,
                isUpdating = line.variantId in input.updatingVariantIds,
                error = input.lineErrors[line.variantId],
                unacknowledgedPriorPrice = input.unacknowledgedPriorPrices[line.variantId],
                acknowledgedPrice = input.acknowledgedPrices[line.variantId],
                canEdit = input.isCustomerWithStore
            )
        }
        val capabilities = CartCapabilities(
            canSelectFulfillment = input.isCustomerWithStore,
            canChangeStore = input.isCustomerWithStore,
            canEditLines = input.isCustomerWithStore,
            canClearCart = input.isCustomerWithStore,
            canCheckout = input.isCustomerWithStore
        )
        return CartUiState(
            lines = mappedLines,
            fulfillment = CartFulfillmentUiState(
                selected = input.fulfillment,
                storeName = input.storeName
            ),
            summary = mapSummary(snapshot = snapshot, fulfillment = input.fulfillment),
            isClearConfirmationVisible = input.isClearConfirmationVisible && mappedLines.isNotEmpty(),
            isClearingCart = input.isClearingCart,
            screenErrorMessage = input.screenErrorMessage,
            changesSheet = input.changesSheet,
            capabilities = capabilities,
            isCheckoutEnabledByOwner = input.isCustomerWithStore
        )
    }

    fun resolveAvailability(line: CartLine, errorOverride: CartLineAvailability?): CartLineAvailability {
        val stockIssue = line.issues.filterIsInstance<CartLineIssue.InsufficientStock>().firstOrNull()
        val available = line.quantityAvailable
        return when {
            line.isUnavailable || errorOverride == CartLineAvailability.Unavailable -> CartLineAvailability.Unavailable
            stockIssue != null -> CartLineAvailability.LowStock(
                availableQuantity = stockIssue.availableQuantity ?: available
            )
            errorOverride is CartLineAvailability.LowStock -> errorOverride
            available != null && available == 0 -> CartLineAvailability.Unavailable
            available != null && line.quantity > available -> CartLineAvailability.LowStock(
                availableQuantity = available
            )
            else -> CartLineAvailability.InStock
        }
    }

    fun buildChangesState(input: CartChangesDiffInput): CartChangesUiState? {
        val baselineSnapshot = input.baselineSnapshot
        val freshSnapshot = input.freshSnapshot
        val baselineByVariant = baselineSnapshot?.lines.orEmpty().associateBy { it.variantId }
        val freshByVariant = freshSnapshot.lines.associateBy { it.variantId }
        val removedItems = baselineSnapshot?.lines.orEmpty()
            .filter { it.variantId !in freshByVariant }
            .map { buildRemovedLineChange(it, input.messageProvider) }
        val updatedPairs = freshSnapshot.lines.mapNotNull { freshLine ->
            buildLineChange(baselineByVariant[freshLine.variantId], freshLine, input)
        }
        val items = removedItems + updatedPairs.map { it.first }
        val hasBlocking = updatedPairs.any { it.second } || (freshSnapshot.lines.isEmpty() && items.isNotEmpty())
        val previousTotal = baselineSnapshot?.totalPrice ?: baselineSnapshot?.subtotalPrice
        val updatedTotal = freshSnapshot.totalPrice ?: freshSnapshot.subtotalPrice
        val totalChanged = previousTotal != null && updatedTotal != null && previousTotal != updatedTotal

        return if (items.isEmpty() && !totalChanged) {
            null
        } else {
            CartChangesUiState(
                revision = input.revision,
                items = items,
                previousTotal = previousTotal,
                updatedTotal = updatedTotal,
                previousDeliveryFee = baselineSnapshot?.shippingPrice?.takeIf { it.minorUnits > 0L },
                updatedDeliveryFee = freshSnapshot.shippingPrice?.takeIf { it.minorUnits > 0L },
                consentedRevision = input.previousConsentRevision,
                isSubmitting = false,
                errorMessage = null,
                hasBlockingChanges = hasBlocking,
                canConfirmChanges = !hasBlocking && freshSnapshot.lines.isNotEmpty()
            )
        }
    }

    private fun mapLine(
        line: CartLine,
        isUpdating: Boolean,
        error: LineErrorState?,
        unacknowledgedPriorPrice: Money?,
        acknowledgedPrice: Money?,
        canEdit: Boolean
    ): CartLineUiModel {
        val previousUnitPrice = resolvePreviousUnitPrice(line, unacknowledgedPriorPrice, acknowledgedPrice)
        val isAcknowledged = acknowledgedPrice == line.unitPrice && unacknowledgedPriorPrice == null
        return CartLineUiModel(
            lineId = line.lineId,
            variantId = line.variantId,
            productName = line.productName,
            variantTitle = line.variantName.takeIf { it.isNotBlank() },
            thumbnailUrl = line.thumbnailUrl,
            unitPrice = line.unitPrice,
            previousUnitPrice = previousUnitPrice,
            confirmedQuantity = line.quantity,
            lineTotal = line.totalPrice,
            previousLineTotal = if (isAcknowledged) null else line.priorTotalPrice?.takeIf { it != line.totalPrice },
            availability = resolveAvailability(line, error?.availabilityOverride),
            isUpdating = isUpdating,
            saveErrorMessage = error?.message,
            retryQuantity = error?.retryQuantity,
            canEdit = canEdit
        )
    }

    private fun mapSummary(snapshot: CartSnapshot?, fulfillment: FulfillmentType): CartSummaryUiModel {
        val hasLines = snapshot != null && snapshot.lines.isNotEmpty()
        // До выбора тарифа на оформлении нулевая доставка трактуется как неизвестная, а не бесплатная.
        val deliveryFee = if (fulfillment == FulfillmentType.DELIVERY) {
            snapshot?.shippingPrice?.takeIf { it.minorUnits > 0L }
        } else {
            null
        }
        return CartSummaryUiModel(
            itemCount = snapshot?.totalQuantity ?: 0,
            goodsSubtotal = if (hasLines) snapshot.subtotalPrice else null,
            deliveryFee = deliveryFee,
            total = if (hasLines) (snapshot.totalPrice ?: snapshot.subtotalPrice) else null
        )
    }

    private fun buildRemovedLineChange(oldLine: CartLine, messageProvider: CartMessageProvider): CartChangeLineUiModel =
        CartChangeLineUiModel(
            lineId = oldLine.lineId,
            variantId = oldLine.variantId,
            productName = oldLine.productName,
            variantTitle = oldLine.variantName.takeIf { it.isNotBlank() },
            previousUnitPrice = oldLine.unitPrice,
            updatedUnitPrice = null,
            previousQuantity = oldLine.quantity,
            updatedQuantity = 0,
            previousLineTotal = oldLine.totalPrice,
            updatedLineTotal = null,
            reason = messageProvider.changeReasonRemoved(),
            isRemoved = true
        )

    private fun buildLineChange(
        oldLine: CartLine?,
        freshLine: CartLine,
        input: CartChangesDiffInput
    ): Pair<CartChangeLineUiModel, Boolean>? {
        val availability = resolveAvailability(freshLine, errorOverride = null)
        val isBlocking = isBlockingAvailability(availability, freshLine.quantity)
        val baselinePrice = resolveBaselinePrice(oldLine, freshLine, input)
        val priceChanged = baselinePrice != null && baselinePrice != freshLine.unitPrice
        val previousQty = resolvePreviousQuantity(oldLine, freshLine, input.includeSnapshotPriorPrices)
        val qtyChanged = previousQty != null

        if (!priceChanged && !qtyChanged && !isBlocking) return null

        val previousLineTotal = resolvePreviousLineTotal(oldLine, freshLine, input)
        val model = CartChangeLineUiModel(
            lineId = freshLine.lineId,
            variantId = freshLine.variantId,
            productName = freshLine.productName,
            variantTitle = freshLine.variantName.takeIf { it.isNotBlank() },
            previousUnitPrice = baselinePrice.takeIf { priceChanged },
            updatedUnitPrice = freshLine.unitPrice.takeIf { priceChanged },
            previousQuantity = previousQty,
            updatedQuantity = freshLine.quantity.takeIf { qtyChanged },
            previousLineTotal = previousLineTotal,
            updatedLineTotal = freshLine.totalPrice.takeIf { previousLineTotal != null },
            reason = resolveChangeReason(availability, priceChanged, input.messageProvider),
            isRemoved = false
        )
        return model to isBlocking
    }

    private fun resolveBaselinePrice(oldLine: CartLine?, freshLine: CartLine, input: CartChangesDiffInput): Money? {
        val alreadyConsented = input.acknowledgedPrices[freshLine.variantId] == freshLine.unitPrice
        return if (!input.includeSnapshotPriorPrices || alreadyConsented) {
            oldLine?.unitPrice
        } else {
            input.unacknowledgedPriorPrices[freshLine.variantId] ?: freshLine.priorUnitPrice ?: oldLine?.unitPrice
        }
    }

    private fun resolvePreviousQuantity(
        oldLine: CartLine?,
        freshLine: CartLine,
        includeSnapshotPriorPrices: Boolean
    ): Int? {
        val adjusted = freshLine.issues.filterIsInstance<CartLineIssue.QuantityAdjusted>().firstOrNull()
        val fromDiff = oldLine?.quantity?.takeIf { it != freshLine.quantity }
        val fromIssue = adjusted?.requestedQuantity?.takeIf { includeSnapshotPriorPrices && it != freshLine.quantity }
        return fromDiff ?: fromIssue
    }

    private fun resolvePreviousLineTotal(oldLine: CartLine?, freshLine: CartLine, input: CartChangesDiffInput): Money? {
        val alreadyConsented = input.acknowledgedPrices[freshLine.variantId] == freshLine.unitPrice
        val fromOld = oldLine?.totalPrice?.takeIf { it != freshLine.totalPrice }
        val fromPrior = freshLine.priorTotalPrice?.takeIf {
            input.includeSnapshotPriorPrices && !alreadyConsented && it != freshLine.totalPrice
        }
        return fromOld ?: fromPrior
    }

    private fun resolveChangeReason(
        availability: CartLineAvailability,
        priceChanged: Boolean,
        messageProvider: CartMessageProvider
    ): String = when {
        availability == CartLineAvailability.Unavailable -> messageProvider.changeReasonUnavailable()
        availability is CartLineAvailability.LowStock ->
            messageProvider.changeReasonStock(availability.availableQuantity)
        priceChanged -> messageProvider.changeReasonPrice()
        else -> messageProvider.changeReasonQuantity()
    }

    private fun isBlockingAvailability(availability: CartLineAvailability, quantity: Int): Boolean =
        when (availability) {
            CartLineAvailability.InStock -> false
            CartLineAvailability.Unavailable -> quantity > 0
            is CartLineAvailability.LowStock ->
                availability.availableQuantity == null || quantity > availability.availableQuantity
        }

    private fun resolvePreviousUnitPrice(
        line: CartLine,
        unacknowledgedPriorPrice: Money?,
        acknowledgedPrice: Money?
    ): Money? {
        if (acknowledgedPrice == line.unitPrice && unacknowledgedPriorPrice == null) return null
        val candidate = unacknowledgedPriorPrice
            ?: line.priorUnitPrice
            ?: line.issues.filterIsInstance<CartLineIssue.PriceChanged>().firstOrNull()?.previousUnitPrice
        return candidate?.takeIf { it != line.unitPrice }
    }
}
