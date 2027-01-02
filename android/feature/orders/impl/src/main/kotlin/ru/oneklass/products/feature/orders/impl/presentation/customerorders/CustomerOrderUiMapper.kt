package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import android.content.Context
import androidx.annotation.StringRes
import java.io.IOException
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyState
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryItemMeta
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

/** Поставщик локализованных подписей состояния сборки из XML-ресурсов. */
fun interface OrderAssemblyLabelProvider {
    fun labelFor(assembly: OrderAssemblyInfo): String
}

internal val DefaultOrderAssemblyLabelProvider: OrderAssemblyLabelProvider =
    OrderAssemblyLabelProvider { assembly ->
        val showProgress = assembly.totalOrderedQuantity > 0 &&
            (assembly.state == OrderAssemblyState.IN_PROGRESS || assembly.state == OrderAssemblyState.COMPLETED)
        if (showProgress) {
            "${assembly.state.name} (${assembly.totalFulfilledQuantity}/${assembly.totalOrderedQuantity})"
        } else {
            assembly.state.name
        }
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

internal fun createAndroidAssemblyLabelProvider(context: Context): OrderAssemblyLabelProvider =
    OrderAssemblyLabelProvider { assembly ->
        when (assembly.state) {
            OrderAssemblyState.NOT_STARTED -> context.getString(R.string.customerorders_assembly_not_started)
            OrderAssemblyState.IN_PROGRESS -> if (assembly.totalOrderedQuantity > 0) {
                context.getString(
                    R.string.customerorders_assembly_in_progress_count,
                    assembly.totalFulfilledQuantity,
                    assembly.totalOrderedQuantity
                )
            } else {
                context.getString(R.string.customerorders_assembly_in_progress)
            }
            OrderAssemblyState.AWAITING_REVIEW -> context.getString(R.string.customerorders_assembly_awaiting_review)
            OrderAssemblyState.COMPLETED -> if (assembly.totalOrderedQuantity > 0) {
                context.getString(
                    R.string.customerorders_assembly_completed_count,
                    assembly.totalFulfilledQuantity,
                    assembly.totalOrderedQuantity
                )
            } else {
                context.getString(R.string.customerorders_assembly_completed)
            }
            OrderAssemblyState.CANCELLED -> context.getString(R.string.customerorders_assembly_cancelled)
            OrderAssemblyState.UNKNOWN -> context.getString(R.string.customerorders_assembly_unknown)
        }
    }

internal object CustomerOrderUiMapper {
    private const val ISO_DATE_PREFIX_LENGTH: Int = 10

    fun mapError(error: Throwable): OrderLoadError = when (error) {
        is SecurityException -> OrderLoadError.ACCESS_DENIED
        is IOException -> OrderLoadError.NETWORK
        else -> OrderLoadError.UNAVAILABLE
    }

    fun mapHistoryMetadata(metadataByOrderId: Map<String, OrderHistoryItemMeta>): Map<String, OrderListMetadata> =
        metadataByOrderId.mapValues { (_, meta) ->
            OrderListMetadata(
                displayNumber = meta.displayNumber?.trim()?.takeIf { it.isNotEmpty() },
                createdAtLabel = meta.createdAtIso?.let(::formatIsoDate)?.takeIf { it.isNotEmpty() },
                lineCount = meta.lineCount?.takeIf { it >= 0 },
                storeName = meta.storeName?.trim()?.takeIf { it.isNotEmpty() }
            )
        }

    fun mapDetailsToUiState(
        details: CustomerOrderDetails,
        origin: AccessScope,
        showBackButton: Boolean,
        paymentLabelProvider: OrderPaymentLabelProvider,
        assemblyLabelProvider: OrderAssemblyLabelProvider = DefaultOrderAssemblyLabelProvider
    ): OrderDetailsUiState {
        val summary = details.summary
        val canRequestPickup = summary.canRequestPickupCode(origin) &&
            details.pickupReadiness == OrderPickupReadiness.READY_FOR_PICKUP
        val discount = computeDiscountOrNull(details.undiscountedTotal, details.total)
        val promo = details.voucherCode?.let { code ->
            OrderPromoSummaryUi(
                code = code,
                discount = discount ?: Money.zero(details.currency, details.total.scale)
            )
        }
        val showFulfilledZero = details.assembly.state == OrderAssemblyState.IN_PROGRESS ||
            details.assembly.state == OrderAssemblyState.COMPLETED
        return OrderDetailsUiState(
            loadState = OrderLoadState(data = summary, loading = false, error = null),
            expectedOrderId = summary.orderId,
            displayNumber = details.number,
            createdAtLabel = formatIsoDate(details.createdAtIso),
            storeLabel = details.delivery.storeName ?: details.delivery.storeId.value,
            deliveryAddress = details.delivery.shippingAddressSummary,
            comment = details.customerNote,
            paymentStatusLabel = paymentLabelProvider.labelFor(details.payment.state),
            assemblyStatusLabel = assemblyLabelProvider.labelFor(details.assembly),
            partnerLabel = details.delivery.shippingMethodName,
            partnerIsDemo = false,
            trackingNumbers = details.delivery.trackingNumbers,
            subtotal = details.subtotal,
            shippingPrice = details.shippingPrice,
            discount = if (promo == null) discount else null,
            lines = details.lines.map { line -> mapLine(line, showFulfilledZero) },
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

    private fun mapLine(line: OrderLineItem, showFulfilledZero: Boolean): OrderLineUi = OrderLineUi(
        lineId = line.lineId,
        title = listOfNotNull(line.productName, line.variantName).joinToString(" · "),
        orderedQuantity = line.orderedQuantity,
        pickedQuantity = line.fulfilledQuantity.takeIf { it > 0 || showFulfilledZero },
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
