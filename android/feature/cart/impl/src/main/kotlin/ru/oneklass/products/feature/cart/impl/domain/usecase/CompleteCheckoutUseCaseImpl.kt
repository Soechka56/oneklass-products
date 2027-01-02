package ru.oneklass.products.feature.cart.impl.domain.usecase

import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutCompletionOutcome
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFailureReason
import ru.oneklass.products.feature.cart.api.domain.model.PreparedCheckoutConfirmation
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutConfirmationHandler
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutRepository
import ru.oneklass.products.feature.cart.api.domain.usecase.CompleteCheckoutUseCase

internal class CompleteCheckoutUseCaseImpl(
    private val session: SessionReader,
    private val checkoutRepository: CheckoutRepository
) : CompleteCheckoutUseCase {

    override suspend operator fun invoke(
        origin: AccessScope,
        confirmation: PreparedCheckoutConfirmation
    ): CheckoutConfirmationResult {
        currentCoroutineContext().ensureActive()
        val scopeValid = origin.role == UserRole.CUSTOMER &&
            origin.activeStoreId != null &&
            session.isCurrent(origin) &&
            confirmation.scope.userId == origin.userId &&
            confirmation.scope.storeId == origin.activeStoreId
        val paymentAllowed = confirmation.allowUnpaid || !confirmation.paymentGatewayId.isNullOrBlank()
        return when {
            !scopeValid -> CheckoutConfirmationResult.Failed(reason = CheckoutFailureReason.UNAUTHORIZED)
            !paymentAllowed -> CheckoutConfirmationResult.BlockedPaymentUnavailable()
            else -> {
                val completion = checkoutRepository.completeCheckout()
                if (!session.isCurrent(origin)) {
                    throw CancellationException("Customer session changed during checkout completion")
                }
                completion.fold(
                    onSuccess = ::mapOutcome,
                    onFailure = ::mapFailure
                )
            }
        }
    }

    private fun mapOutcome(outcome: CheckoutCompletionOutcome): CheckoutConfirmationResult = when (outcome) {
        is CheckoutCompletionOutcome.Confirmed -> CheckoutConfirmationResult.Confirmed(
            orderId = outcome.orderId,
            orderNumber = outcome.orderNumber
        )
        is CheckoutCompletionOutcome.ConfirmationRequired -> CheckoutConfirmationResult.ConfirmationRequired(
            confirmationData = outcome.confirmationData,
            orderId = outcome.orderId,
            orderNumber = outcome.orderNumber
        )
        is CheckoutCompletionOutcome.VerificationRequired -> CheckoutConfirmationResult.VerificationRequired(
            message = outcome.reason
        )
        is CheckoutCompletionOutcome.BlockedPaymentUnavailable -> CheckoutConfirmationResult.BlockedPaymentUnavailable(
            reason = outcome.reason
        )
    }

    private fun mapFailure(error: Throwable): CheckoutConfirmationResult {
        if (error is SecurityException) {
            return CheckoutConfirmationResult.Failed(reason = CheckoutFailureReason.UNAUTHORIZED)
        }
        val opError = error as? CartOperationException
        val normalizedCode = opError?.errorCode?.trim()?.uppercase(Locale.ROOT)
        val reason = resolveFailureReason(normalizedCode, opError?.reason)
        val requiresRefresh = reason in REFRESH_REASONS ||
            opError?.reason in TRANSPORT_RECOVERY_REASONS ||
            normalizedCode in PRICE_OR_TAX_ERROR_CODES
        return CheckoutConfirmationResult.Failed(
            message = opError?.message?.takeIf { it.isNotBlank() },
            reason = reason,
            requiresRefresh = requiresRefresh
        )
    }

    private fun resolveFailureReason(code: String?, cartReason: CartErrorReason?): CheckoutFailureReason = when (code) {
        "CHECKOUT_NOT_FULLY_PAID" -> CheckoutFailureReason.PAYMENT_NOT_COMPLETED
        "INSUFFICIENT_STOCK",
        "QUANTITY_GREATER_THAN_LIMIT" -> CheckoutFailureReason.INSUFFICIENT_STOCK
        "PRODUCT_UNAVAILABLE_FOR_PURCHASE",
        "PRODUCT_NOT_PUBLISHED",
        "UNAVAILABLE_VARIANT_IN_CHANNEL",
        "CHANNEL_INACTIVE" -> CheckoutFailureReason.PRODUCT_UNAVAILABLE
        "SHIPPING_METHOD_NOT_SET" -> CheckoutFailureReason.DELIVERY_METHOD_REQUIRED
        "DELIVERY_METHOD_NOT_APPLICABLE",
        "SHIPPING_METHOD_NOT_APPLICABLE" -> CheckoutFailureReason.DELIVERY_METHOD_NOT_APPLICABLE
        "BILLING_ADDRESS_NOT_SET",
        "SHIPPING_ADDRESS_NOT_SET",
        "SHIPPING_ADDRESS_NOT_SET_FOR_DELIVERY" -> CheckoutFailureReason.ADDRESS_REQUIRED
        "NO_LINES",
        "ZERO_QUANTITY" -> CheckoutFailureReason.EMPTY_CHECKOUT
        "NOT_FOUND" -> CheckoutFailureReason.CHECKOUT_NOT_FOUND
        else -> resolveByCartReason(cartReason)
    }

    private fun resolveByCartReason(cartReason: CartErrorReason?): CheckoutFailureReason = when (cartReason) {
        CartErrorReason.INSUFFICIENT_STOCK,
        CartErrorReason.QUANTITY_LIMIT_EXCEEDED -> CheckoutFailureReason.INSUFFICIENT_STOCK
        CartErrorReason.VARIANT_UNAVAILABLE -> CheckoutFailureReason.PRODUCT_UNAVAILABLE
        CartErrorReason.CHECKOUT_NOT_FOUND -> CheckoutFailureReason.CHECKOUT_NOT_FOUND
        CartErrorReason.UNAUTHORIZED,
        CartErrorReason.FORBIDDEN -> CheckoutFailureReason.UNAUTHORIZED
        else -> CheckoutFailureReason.GENERIC
    }

    private companion object {
        val REFRESH_REASONS = setOf(
            CheckoutFailureReason.PAYMENT_NOT_COMPLETED,
            CheckoutFailureReason.INSUFFICIENT_STOCK,
            CheckoutFailureReason.PRODUCT_UNAVAILABLE,
            CheckoutFailureReason.DELIVERY_METHOD_REQUIRED,
            CheckoutFailureReason.DELIVERY_METHOD_NOT_APPLICABLE,
            CheckoutFailureReason.EMPTY_CHECKOUT,
            CheckoutFailureReason.CHECKOUT_NOT_FOUND
        )
        val TRANSPORT_RECOVERY_REASONS = setOf(
            CartErrorReason.TIMEOUT,
            CartErrorReason.NETWORK_UNAVAILABLE
        )
        val PRICE_OR_TAX_ERROR_CODES = setOf(
            "TAX_ERROR",
            "VOUCHER_NOT_APPLICABLE",
            "GIFT_CARD_NOT_APPLICABLE"
        )
    }
}

/**
 * Продакшен-обработчик подтверждения заказа Saleor, делегирующий `checkoutComplete` в [CompleteCheckoutUseCase].
 */
class SaleorCheckoutConfirmationHandler(private val completeCheckout: CompleteCheckoutUseCase) :
    CheckoutConfirmationHandler {
    override suspend fun confirm(
        origin: AccessScope,
        confirmation: PreparedCheckoutConfirmation
    ): CheckoutConfirmationResult = completeCheckout(origin, confirmation)
}
