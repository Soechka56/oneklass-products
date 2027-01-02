package ru.oneklass.products.feature.orders.impl.domain.usecase

import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.common.session.runForCustomer
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.model.OrderAccessDeniedException
import ru.oneklass.products.feature.orders.api.domain.model.OrderEmptyCompositionException
import ru.oneklass.products.feature.orders.api.domain.model.OrderUnavailableException
import ru.oneklass.products.feature.orders.api.domain.model.OrderUnsupportedActionException
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.usecase.OrderShortageDecision
import ru.oneklass.products.feature.orders.api.domain.usecase.RespondToOrderShortageUseCase

internal class RespondToOrderShortageUseCaseImpl(
    private val session: SessionReader,
    private val orders: OrderRepository
) : RespondToOrderShortageUseCase {
    override suspend operator fun invoke(
        origin: AccessScope,
        orderId: String,
        decision: OrderShortageDecision,
        currentDetails: CustomerOrderDetails?
    ): Result<CustomerOrderDetails> {
        if (orderId.isBlank()) {
            return Result.failure(IllegalArgumentException("Order ID required"))
        }

        return session.runForCustomer(origin) {
            val validationError = validateRequest(origin, orderId, decision, currentDetails)
            if (validationError != null) {
                Result.failure(validationError)
            } else {
                when (decision) {
                    OrderShortageDecision.ACCEPT -> orders.acceptShortageProposal(orderId)
                    OrderShortageDecision.CANCEL -> orders.cancelOrder(orderId)
                }
            }
        }.mapCatching { updated ->
            if (updated.summary.orderId != orderId || !updated.summary.isVisibleTo(origin)) {
                throw OrderAccessDeniedException("Order unavailable")
            }
            updated.copy(lines = updated.lines.toList())
        }
    }

    private fun validateRequest(
        origin: AccessScope,
        orderId: String,
        decision: OrderShortageDecision,
        currentDetails: CustomerOrderDetails?
    ): Throwable? = when {
        currentDetails == null -> null
        currentDetails.summary.orderId != orderId || !currentDetails.summary.isVisibleTo(origin) ->
            OrderAccessDeniedException("Order unavailable")
        decision == OrderShortageDecision.ACCEPT -> validateAccept(currentDetails)
        else -> validateCancel(currentDetails)
    }

    private fun validateAccept(details: CustomerOrderDetails): Throwable? {
        val proposal = details.shortageProposal
        return when {
            !details.summary.status.requiresCustomerReview ->
                OrderUnavailableException("Order does not require shortage review")
            proposal != null && proposal.isCompositionEmpty(details.lines) ->
                OrderEmptyCompositionException("Cannot accept empty order composition per P2")
            !details.capabilities.canRespondToShortage || proposal?.canAcceptOnServer != true ->
                OrderUnsupportedActionException(
                    message = "Server does not support accepting shortage proposal",
                    actionCode = "SHORTAGE_ACCEPT_UNSUPPORTED"
                )
            else -> null
        }
    }

    private fun validateCancel(details: CustomerOrderDetails): Throwable? {
        val proposal = details.shortageProposal
        val supported = details.capabilities.canCancelOrder && (proposal == null || proposal.canCancelOnServer)
        return if (!supported) {
            OrderUnsupportedActionException(
                message = "Server does not support customer order cancellation",
                actionCode = "ORDER_CANCEL_UNSUPPORTED"
            )
        } else {
            null
        }
    }
}
