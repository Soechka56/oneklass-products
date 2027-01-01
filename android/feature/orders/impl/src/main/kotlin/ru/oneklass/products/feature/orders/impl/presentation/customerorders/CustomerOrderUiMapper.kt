package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import android.content.Context
import androidx.annotation.StringRes
import java.io.IOException
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.model.OrderLineItem
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentState
import ru.oneklass.products.feature.orders.api.domain.model.OrderPickupReadiness
import ru.oneklass.products.feature.orders.impl.R
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadState

/** Поставщик локализованных подписей состояния оплаты из XML-ресурсов. */
fun interface OrderPaymentLabelProvider {
    fun labelFor(state: OrderPaymentState): String
}

/** Возвращает строковый XML-ресурс для состояния оплаты без смешивания со сборкой и выдачей. */
@StringRes
internal fun paymentStateStringRes(state: OrderPaymentState): Int = when (state) {
    OrderPaymentState.UNPAID -> R.string.customerorders_payment_unpaid
    OrderPaymentState.PENDING -> R.string.customerorders_payment_pending
    OrderPaymentState.PARTIALLY_PAID -> R.string.customerorders_payment_partially_paid
    OrderPaymentState.PAID -> R.string.customerorders_payment_paid
    OrderPaymentState.PARTIALLY_REFUNDED -> R.string.customerorders_payment_partially_refunded
    OrderPaymentState.REFUNDED -> R.string.customerorders_payment_refunded
    OrderPaymentState.REFUSED -> R.string.customerorders_payment_refused
    OrderPaymentState.CANCELLED -> R.string.customerorders_payment_cancelled
    OrderPaymentState.UNKNOWN -> R.string.customerorders_payment_unknown
}

internal fun createAndroidPaymentLabelProvider(context: Context): OrderPaymentLabelProvider =
    OrderPaymentLabelProvider { state -> context.getString(paymentStateStringRes(state)) }

internal object CustomerOrderUiMapper {
    private const val ISO_DATE_PREFIX_LENGTH: Int = 10

    fun mapError(error: Throwable): OrderLoadError = when (error) {
        is SecurityException -> OrderLoadError.ACCESS_DENIED
        is IOException -> OrderLoadError.NETWORK
        else -> OrderLoadError.UNAVAILABLE
    }

    fun mapDetailsToUiState(
        details: CustomerOrderDetails,
        origin: AccessScope,
        showBackButton: Boolean,
        paymentLabelProvider: OrderPaymentLabelProvider
    ): OrderDetailsUiState {
        val summary = details.summary
        val canRequestPickup = summary.canRequestPickupCode(origin) &&
            details.pickupReadiness == OrderPickupReadiness.READY_FOR_PICKUP
        val promo = details.voucherCode?.let { code ->
            val discount = computeDiscountOrNull(details.undiscountedTotal, details.total)
            OrderPromoSummaryUi(
                code = code,
                discount = discount ?: Money.zero(details.currency, details.total.scale)
            )
        }
        return OrderDetailsUiState(
            loadState = OrderLoadState(data = summary, loading = false, error = null),
            expectedOrderId = summary.orderId,
            displayNumber = details.number,
            createdAtLabel = formatIsoDate(details.createdAtIso),
            storeLabel = details.delivery.storeName ?: details.delivery.storeId.value,
            deliveryAddress = details.delivery.shippingAddressSummary,
            comment = details.customerNote,
            paymentStatusLabel = paymentLabelProvider.labelFor(details.payment.state),
            partnerLabel = details.delivery.shippingMethodName,
            partnerIsDemo = false,
            lines = details.lines.map(::mapLine),
            promo = promo,
            statusHistory = emptyList(),
            canOpenStatusHistory = false,
            review = null,
            pickupHandoff = PickupHandoffPermission(
                isOwnerVerified = summary.isVisibleTo(origin),
                canRequestCode = canRequestPickup,
                serverIssuedCode = null
            ),
            showBackButton = showBackButton,
            actionInProgress = false
        )
    }

    private fun mapLine(line: OrderLineItem): OrderLineUi = OrderLineUi(
        lineId = line.lineId,
        title = listOfNotNull(line.productName, line.variantName).joinToString(" · "),
        orderedQuantity = line.orderedQuantity,
        pickedQuantity = line.fulfilledQuantity.takeIf { it > 0 },
        unitPrice = line.unitPrice,
        originalUnitPrice = line.undiscountedUnitPrice?.takeIf { it != line.unitPrice },
        lineTotal = line.totalPrice,
        isFinalPrice = false
    )

    private fun computeDiscountOrNull(undiscounted: Money?, total: Money): Money? =
        if (undiscounted != null && undiscounted.currency == total.currency && undiscounted.scale == total.scale) {
            val diff = undiscounted - total
            diff.takeIf { it.minorUnits > 0L }
        } else {
            null
        }

    private fun formatIsoDate(rawIso: String): String = rawIso.trim().take(ISO_DATE_PREFIX_LENGTH).ifEmpty { rawIso }
}
