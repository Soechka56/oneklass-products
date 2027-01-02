package ru.oneklass.products.feature.orders.impl.domain.usecase

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.model.OrderAccessDeniedException
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyState
import ru.oneklass.products.feature.orders.api.domain.model.OrderDeliveryInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderEmptyCompositionException
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage
import ru.oneklass.products.feature.orders.api.domain.model.OrderLineItem
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentState
import ru.oneklass.products.feature.orders.api.domain.model.OrderPickupReadiness
import ru.oneklass.products.feature.orders.api.domain.model.OrderServerCapabilities
import ru.oneklass.products.feature.orders.api.domain.model.OrderShortageLineDiff
import ru.oneklass.products.feature.orders.api.domain.model.OrderShortageProposal
import ru.oneklass.products.feature.orders.api.domain.model.OrderUnsupportedActionException
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.api.domain.usecase.OrderShortageDecision

class RespondToOrderShortageUseCaseTest {
    private val store = StoreId("store-1")
    private val buyerA = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )
    private val buyerB = buyerA.switchAccount(UserId("buyer-2"), UserRole.CUSTOMER, store)
    private val employee = AccessScope(
        userId = UserId("emp-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )
    private val rub = CurrencyCode.RUB

    @Test
    fun `when server supports accept and cancel then verified owner executes decisions cleanly`() = runTest {
        val session = sessionOf(buyerA)
        val acceptedDetails = sampleDetails(status = OrderStatus.Picking, availableQty = 1, canAct = true)
        val cancelledDetails = sampleDetails(status = OrderStatus.Cancelled, availableQty = 1, canAct = true)
        val repo = FakeShortageOrderRepository(
            acceptResult = Result.success(acceptedDetails),
            cancelResult = Result.success(cancelledDetails)
        )
        val useCase = RespondToOrderShortageUseCaseImpl(session = session, orders = repo)
        val reviewDetails = sampleDetails(status = OrderStatus.NeedsReview, availableQty = 1, canAct = true)

        val acceptResult = useCase(buyerA, "ord-1", OrderShortageDecision.ACCEPT, reviewDetails)
        assertTrue(acceptResult.isSuccess)
        assertEquals(OrderStatus.Picking, acceptResult.getOrThrow().summary.status)
        assertEquals(1, repo.acceptCalls)

        val cancelResult = useCase(buyerA, "ord-1", OrderShortageDecision.CANCEL, reviewDetails)
        assertTrue(cancelResult.isSuccess)
        assertEquals(OrderStatus.Cancelled, cancelResult.getOrThrow().summary.status)
        assertEquals(1, repo.cancelCalls)
    }

    @Test
    fun `when all shortage quantities are zero per P2 then accept is rejected while cancel still works`() = runTest {
        val session = sessionOf(buyerA)
        val cancelledDetails = sampleDetails(status = OrderStatus.Cancelled, availableQty = 0, canAct = true)
        val repo = FakeShortageOrderRepository(
            acceptResult = Result.success(sampleDetails(status = OrderStatus.Picking, availableQty = 0, canAct = true)),
            cancelResult = Result.success(cancelledDetails)
        )
        val useCase = RespondToOrderShortageUseCaseImpl(session = session, orders = repo)
        val emptyProposalDetails = sampleDetails(status = OrderStatus.NeedsReview, availableQty = 0, canAct = true)

        val acceptResult = useCase(buyerA, "ord-1", OrderShortageDecision.ACCEPT, emptyProposalDetails)
        assertTrue(acceptResult.exceptionOrNull() is OrderEmptyCompositionException)
        assertEquals(0, repo.acceptCalls)

        val cancelResult = useCase(buyerA, "ord-1", OrderShortageDecision.CANCEL, emptyProposalDetails)
        assertTrue(cancelResult.isSuccess)
        assertEquals(1, repo.cancelCalls)
    }

    @Test
    fun `when server uses Saleor defaults without shortage mutations then unsupported error is returned`() = runTest {
        val session = sessionOf(buyerA)
        val defaultRepo = object : OrderRepository {
            override suspend fun historyPage(first: Int, afterCursor: String?): Result<OrderHistoryPage> =
                error("Unused")

            override suspend fun orderDetails(orderId: String): Result<CustomerOrderDetails> = error("Unused")

            override suspend fun clearCache() = Unit

            override suspend fun history(): Result<List<OrderSummary>> = error("Unused")

            override suspend fun order(orderId: String): Result<OrderSummary> = error("Unused")
        }
        val useCase = RespondToOrderShortageUseCaseImpl(session = session, orders = defaultRepo)
        val saleorDetails = sampleDetails(status = OrderStatus.NeedsReview, availableQty = 1, canAct = false)

        val acceptWithDetails = useCase(buyerA, "ord-1", OrderShortageDecision.ACCEPT, saleorDetails)
        assertTrue(acceptWithDetails.exceptionOrNull() is OrderUnsupportedActionException)

        val cancelWithDetails = useCase(buyerA, "ord-1", OrderShortageDecision.CANCEL, saleorDetails)
        assertTrue(cancelWithDetails.exceptionOrNull() is OrderUnsupportedActionException)

        val acceptWithoutDetails = useCase(buyerA, "ord-1", OrderShortageDecision.ACCEPT, currentDetails = null)
        assertTrue(acceptWithoutDetails.exceptionOrNull() is OrderUnsupportedActionException)

        val cancelWithoutDetails = useCase(buyerA, "ord-1", OrderShortageDecision.CANCEL, currentDetails = null)
        assertTrue(cancelWithoutDetails.exceptionOrNull() is OrderUnsupportedActionException)
    }

    @Test
    fun `when caller is non-customer foreign owner stale session or blank orderId then access is denied`() = runTest {
        val sessionFlow = MutableStateFlow<AccessScope?>(buyerA)
        val session = object : SessionReader {
            override val access = sessionFlow.asStateFlow()
        }
        val repo = FakeShortageOrderRepository(
            acceptResult = Result.success(sampleDetails(status = OrderStatus.Picking, availableQty = 1, canAct = true)),
            cancelResult = Result.success(
                sampleDetails(status = OrderStatus.Cancelled, availableQty = 1, canAct = true)
            )
        )
        val useCase = RespondToOrderShortageUseCaseImpl(session = session, orders = repo)
        val ownDetails = sampleDetails(status = OrderStatus.NeedsReview, availableQty = 1, canAct = true)

        val blankResult = useCase(buyerA, " ", OrderShortageDecision.ACCEPT, ownDetails)
        assertTrue(blankResult.exceptionOrNull() is IllegalArgumentException)
        val employeeResult = useCase(employee, "ord-1", OrderShortageDecision.ACCEPT, ownDetails)
        assertTrue(employeeResult.exceptionOrNull() is SecurityException)

        val foreignDetails = sampleDetails(
            ownerId = buyerB.userId,
            status = OrderStatus.NeedsReview,
            availableQty = 1,
            canAct = true
        )
        assertTrue(
            useCase(buyerA, "ord-1", OrderShortageDecision.ACCEPT, foreignDetails).exceptionOrNull()
                is OrderAccessDeniedException
        )

        // Смена аккаунта делает прежний origin недействительным.
        sessionFlow.value = buyerB
        val staleResult = useCase(buyerA, "ord-1", OrderShortageDecision.CANCEL, ownDetails)
        assertTrue(staleResult.exceptionOrNull() is SecurityException)
        assertEquals(0, repo.acceptCalls)
        assertEquals(0, repo.cancelCalls)

        // Защита от подмены владельца в ответе сервера.
        val mismatchedRepo = FakeShortageOrderRepository(
            acceptResult = Result.success(
                sampleDetails(ownerId = buyerA.userId, status = OrderStatus.Picking, availableQty = 1, canAct = true)
            ),
            cancelResult = Result.failure(OrderUnsupportedActionException("unused"))
        )
        val mismatchedUseCase = RespondToOrderShortageUseCaseImpl(session = session, orders = mismatchedRepo)
        assertTrue(
            mismatchedUseCase(buyerB, "ord-1", OrderShortageDecision.ACCEPT, currentDetails = null).exceptionOrNull()
                is OrderAccessDeniedException
        )
    }

    private fun sessionOf(scope: AccessScope?): SessionReader = object : SessionReader {
        override val access = MutableStateFlow(scope).asStateFlow()
    }

    private fun sampleDetails(
        ownerId: UserId = buyerA.userId,
        status: OrderStatus,
        availableQty: Int,
        canAct: Boolean
    ): CustomerOrderDetails {
        val recalculatedTotal = Money.ofMinor(2539L * availableQty, rub)
        val originalTotal = Money.ofMinor(5078L, rub)
        return CustomerOrderDetails(
            summary = OrderSummary(
                orderId = "ord-1",
                ownerId = ownerId,
                storeId = store,
                fulfillment = FulfillmentType.PICKUP,
                status = status,
                total = originalTotal
            ),
            number = "1042",
            createdAtIso = "2027-01-01T10:00:00+00:00",
            subtotal = originalTotal,
            total = originalTotal,
            currency = rub,
            lines = listOf(
                OrderLineItem(
                    lineId = "l-milk",
                    productName = "Молоко",
                    orderedQuantity = 2,
                    fulfilledQuantity = availableQty,
                    unitPrice = Money.ofMinor(2539L, rub),
                    totalPrice = originalTotal
                )
            ),
            delivery = OrderDeliveryInfo(FulfillmentType.PICKUP, store, storeName = "1K Central"),
            payment = OrderPaymentInfo(state = OrderPaymentState.PAID, isPaid = true),
            assembly = OrderAssemblyInfo(OrderAssemblyState.AWAITING_REVIEW, 2, availableQty),
            pickupReadiness = OrderPickupReadiness.NOT_READY,
            shortageProposal = OrderShortageProposal(
                changedLines = listOf(
                    OrderShortageLineDiff(
                        lineId = "l-milk",
                        productName = "Молоко",
                        orderedQuantity = 2,
                        availableQuantity = availableQty,
                        originalLineTotal = originalTotal,
                        recalculatedLineTotal = recalculatedTotal,
                        reason = "Нет на полке"
                    )
                ),
                originalTotal = originalTotal,
                recalculatedTotal = recalculatedTotal,
                canAcceptOnServer = canAct,
                canCancelOnServer = canAct
            ),
            capabilities = if (canAct) {
                OrderServerCapabilities(canRespondToShortage = true, canCancelOrder = true)
            } else {
                OrderServerCapabilities.SALEOR_DEFAULT
            }
        )
    }

    private class FakeShortageOrderRepository(
        private val acceptResult: Result<CustomerOrderDetails>,
        private val cancelResult: Result<CustomerOrderDetails>
    ) : OrderRepository {
        var acceptCalls: Int = 0
        var cancelCalls: Int = 0

        override suspend fun historyPage(first: Int, afterCursor: String?): Result<OrderHistoryPage> = error("Unused")

        override suspend fun orderDetails(orderId: String): Result<CustomerOrderDetails> = error("Unused")

        override suspend fun acceptShortageProposal(orderId: String): Result<CustomerOrderDetails> {
            acceptCalls += 1
            return acceptResult
        }

        override suspend fun cancelOrder(orderId: String): Result<CustomerOrderDetails> {
            cancelCalls += 1
            return cancelResult
        }

        override suspend fun clearCache() = Unit

        override suspend fun history(): Result<List<OrderSummary>> = error("Unused")

        override suspend fun order(orderId: String): Result<OrderSummary> = error("Unused")
    }
}
