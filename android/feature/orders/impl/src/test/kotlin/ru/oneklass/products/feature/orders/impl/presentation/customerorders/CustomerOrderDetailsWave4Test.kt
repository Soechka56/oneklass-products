package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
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
import ru.oneklass.products.feature.orders.api.domain.model.DeliveryStatusSource
import ru.oneklass.products.feature.orders.api.domain.model.OrderAccessDeniedException
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyState
import ru.oneklass.products.feature.orders.api.domain.model.OrderDeliveryInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderDeliveryPartnerClaim
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage
import ru.oneklass.products.feature.orders.api.domain.model.OrderLineItem
import ru.oneklass.products.feature.orders.api.domain.model.OrderNetworkException
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentState
import ru.oneklass.products.feature.orders.api.domain.model.OrderPickupReadiness
import ru.oneklass.products.feature.orders.api.domain.model.OrderServerCapabilities
import ru.oneklass.products.feature.orders.api.domain.model.OrderShortageLineDiff
import ru.oneklass.products.feature.orders.api.domain.model.OrderShortageProposal
import ru.oneklass.products.feature.orders.api.domain.model.OrderUnavailableException
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError

@OptIn(ExperimentalCoroutinesApi::class)
class CustomerOrderDetailsWave4Test {
    private val store = StoreId("store-central")
    private val buyerA = AccessScope(
        userId = UserId("buyer-a"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )
    private val buyerB = buyerA.switchAccount(UserId("buyer-b"), UserRole.CUSTOMER, store)
    private val employee = AccessScope(
        userId = UserId("emp-1"),
        role = UserRole.EMPLOYEE,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )
    private val rub = CurrencyCode.RUB

    @Test
    fun `when refreshing loaded order then network failure preserves details while access denied wipes immediately`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyerA)
            val refreshGate = CompletableDeferred<Result<CustomerOrderDetails>>()
            val initialDetails = sampleDetails(status = OrderStatus.Picking)
            val repo = Wave4OrderRepository(initialResult = Result.success(initialDetails))
            val vm = createViewModel(buyerA, sessionFlow, repo)
            try {
                runCurrent()
                assertEquals("1042", vm.state.value.displayNumber)
                assertFalse(vm.state.value.isRefreshing)

                // Повторное обновление сохраняет загруженные данные, не сбрасывая экран в скелетон.
                repo.nextDetailsGate = refreshGate
                vm.onIntent(OrderDetailsIntent.Refresh)
                runCurrent()
                assertTrue(vm.state.value.isRefreshing)
                assertEquals("1042", vm.state.value.displayNumber)
                val refreshingDisplay = buildOrderDetailsDisplay(vm.state.value) as OrderDetailsDisplayState.Content
                assertTrue(refreshingDisplay.content.isRefreshing)

                // Временная сетевая ошибка оставляет карточку и показывает баннер ошибки обновления.
                repo.nextDetailsGate = null
                refreshGate.complete(Result.failure(OrderNetworkException("offline")))
                runCurrent()
                assertFalse(vm.state.value.isRefreshing)
                assertEquals(OrderLoadError.NETWORK, vm.state.value.refreshError)
                assertEquals("1042", vm.state.value.displayNumber)
                val netDisplay = buildOrderDetailsDisplay(vm.state.value) as OrderDetailsDisplayState.Content
                assertEquals(OrderLoadError.NETWORK, netDisplay.content.refreshBannerError)

                // ACCESS_DENIED немедленно очищает все приватные данные.
                repo.nextDetailsResult = Result.failure(OrderAccessDeniedException("forbidden"))
                vm.onIntent(OrderDetailsIntent.Refresh)
                runCurrent()
                assertEquals(OrderLoadError.ACCESS_DENIED, vm.state.value.loadState.error)
                assertNull(vm.state.value.loadState.data)
                assertTrue(vm.state.value.lines.isEmpty())
                assertNull(vm.state.value.displayNumber)

                // UNAVAILABLE на повторном обновлении также немедленно очищает данные.
                repo.nextDetailsResult = Result.success(initialDetails)
                vm.onIntent(OrderDetailsIntent.Refresh)
                runCurrent()
                assertEquals("1042", vm.state.value.displayNumber)
                repo.nextDetailsResult = Result.failure(OrderUnavailableException("gone"))
                vm.onIntent(OrderDetailsIntent.Refresh)
                runCurrent()
                assertEquals(OrderLoadError.UNAVAILABLE, vm.state.value.loadState.error)
                assertNull(vm.state.value.loadState.data)
                assertTrue(vm.state.value.lines.isEmpty())
            } finally {
                vm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `when shortage proposal is on Saleor default then recalculation shows and actions stay blocked`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyerA)
        val saleorShortage = sampleDetails(
            status = OrderStatus.NeedsReview,
            shortageProposal = sampleShortageProposal(availableQty = 1, serverSupported = false),
            capabilities = OrderServerCapabilities.SALEOR_DEFAULT
        )
        val saleorVm = createViewModel(buyerA, sessionFlow, Wave4OrderRepository(Result.success(saleorShortage)))
        try {
            runCurrent()
            val display = buildOrderDetailsDisplay(saleorVm.state.value) as OrderDetailsDisplayState.Content
            val review = display.content.review!!
            assertEquals("63,05\u00A0₽", review.originalTotalFormatted)
            assertEquals("37,66\u00A0₽", review.newTotalFormatted)
            assertEquals("−25,39\u00A0₽", review.deltaFormatted)
            assertFalse(review.showAcceptAction)
            assertFalse(review.showCancelAction)

            saleorVm.onIntent(OrderDetailsIntent.AcceptShortageReview("ord-1"))
            runCurrent()
            assertEquals(OrderActionMessage.SHORTAGE_ACCEPT_UNSUPPORTED, saleorVm.state.value.actionMessage)
            assertEquals(OrderStatus.NeedsReview, saleorVm.state.value.loadState.data?.status)

            saleorVm.onIntent(OrderDetailsIntent.CancelOrder("ord-1"))
            runCurrent()
            assertEquals(OrderActionMessage.ORDER_CANCEL_UNSUPPORTED, saleorVm.state.value.actionMessage)
            assertEquals(OrderStatus.NeedsReview, saleorVm.state.value.loadState.data?.status)
        } finally {
            saleorVm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when shortage server actions are supported then accept double-tap guard and P2 zero-qty cancel hold`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyerA)
            val supportedShortage = sampleDetails(
                status = OrderStatus.NeedsReview,
                shortageProposal = sampleShortageProposal(availableQty = 1, serverSupported = true),
                capabilities = OrderServerCapabilities(canRespondToShortage = true, canCancelOrder = true)
            )
            val acceptGate = CompletableDeferred<Result<CustomerOrderDetails>>()
            val supportedRepo = Wave4OrderRepository(
                initialResult = Result.success(supportedShortage),
                acceptGate = acceptGate
            )
            val supportedVm = createViewModel(buyerA, sessionFlow, supportedRepo)
            val zeroShortage = sampleDetails(
                status = OrderStatus.NeedsReview,
                shortageProposal = sampleShortageProposal(availableQty = 0, serverSupported = true),
                capabilities = OrderServerCapabilities(canRespondToShortage = true, canCancelOrder = true)
            )
            val p2Repo = Wave4OrderRepository(
                initialResult = Result.success(zeroShortage),
                cancelResult = Result.success(sampleDetails(status = OrderStatus.Cancelled))
            )
            val p2Vm = createViewModel(buyerA, sessionFlow, p2Repo)
            try {
                runCurrent()
                supportedVm.onIntent(OrderDetailsIntent.AcceptShortageReview("ord-1"))
                supportedVm.onIntent(OrderDetailsIntent.AcceptShortageReview("ord-1"))
                runCurrent()
                assertTrue(supportedVm.state.value.actionInProgress)
                assertEquals(1, supportedRepo.acceptCalls)

                acceptGate.complete(Result.success(sampleDetails(status = OrderStatus.Picking)))
                runCurrent()
                assertFalse(supportedVm.state.value.actionInProgress)
                assertEquals(OrderStatus.Picking, supportedVm.state.value.loadState.data?.status)
                assertNull(supportedVm.state.value.review)

                val p2Display = buildOrderDetailsDisplay(p2Vm.state.value) as OrderDetailsDisplayState.Content
                assertTrue(p2Display.content.review!!.isCompositionEmpty)
                assertFalse(p2Display.content.review.showAcceptAction)
                assertTrue(p2Display.content.review.showCancelAction)

                p2Vm.onIntent(OrderDetailsIntent.AcceptShortageReview("ord-1"))
                runCurrent()
                assertEquals(OrderActionMessage.SHORTAGE_EMPTY_COMPOSITION, p2Vm.state.value.actionMessage)
                assertEquals(0, p2Repo.acceptCalls)

                p2Vm.onIntent(OrderDetailsIntent.CancelOrder("ord-1"))
                runCurrent()
                assertEquals(1, p2Repo.cancelCalls)
                assertEquals(OrderStatus.Cancelled, p2Vm.state.value.loadState.data?.status)
            } finally {
                supportedVm.viewModelScope.cancel()
                p2Vm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `when pickup order is ready then server code shows for owner and Saleor default stays blocked`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyerA)
        val readyWithCode = sampleDetails(
            status = OrderStatus.Ready,
            pickupReadiness = OrderPickupReadiness.READY_FOR_PICKUP,
            serverIssuedPickupCode = "482910"
        )
        val readySaleor = sampleDetails(
            status = OrderStatus.Ready,
            pickupReadiness = OrderPickupReadiness.READY_FOR_PICKUP,
            serverIssuedPickupCode = null,
            capabilities = OrderServerCapabilities.SALEOR_DEFAULT
        )
        val vmCode = createViewModel(buyerA, sessionFlow, Wave4OrderRepository(Result.success(readyWithCode)))
        val vmSaleor = createViewModel(buyerA, sessionFlow, Wave4OrderRepository(Result.success(readySaleor)))
        try {
            runCurrent()
            val codeDisplay = buildOrderDetailsDisplay(vmCode.state.value) as OrderDetailsDisplayState.Content
            assertEquals("482910", codeDisplay.content.pickupHandoff?.serverIssuedCode)
            assertFalse(codeDisplay.content.pickupHandoff?.showRequestAction == true)

            val saleorDisplay = buildOrderDetailsDisplay(vmSaleor.state.value) as OrderDetailsDisplayState.Content
            assertNull(saleorDisplay.content.pickupHandoff?.serverIssuedCode)
            assertFalse(saleorDisplay.content.pickupHandoff?.showRequestAction == true)
            assertTrue(saleorDisplay.content.pickupHandoff?.showUnsupportedNotice == true)

            vmSaleor.onIntent(OrderDetailsIntent.RequestPickupCode("ord-1"))
            runCurrent()
            assertEquals(OrderActionMessage.PICKUP_CODE_UNSUPPORTED, vmSaleor.state.value.actionMessage)
            assertNull(vmSaleor.state.value.pickupHandoff.serverIssuedCode)
        } finally {
            vmCode.viewModelScope.cancel()
            vmSaleor.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when order is non-ready delivery or accessed by non-owner then pickup code stays strictly hidden`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val readyWithCode = sampleDetails(
            status = OrderStatus.Ready,
            pickupReadiness = OrderPickupReadiness.READY_FOR_PICKUP,
            serverIssuedPickupCode = "482910"
        )
        val blockedStatuses = listOf(
            OrderStatus.Placed,
            OrderStatus.Picking,
            OrderStatus.Issued,
            OrderStatus.Cancelled,
            OrderStatus.Unknown("CUSTOM")
        )
        blockedStatuses.forEach { blockedStatus ->
            val details = sampleDetails(
                status = blockedStatus,
                pickupReadiness = OrderPickupReadiness.NOT_READY,
                serverIssuedPickupCode = "482910"
            )
            val ui = CustomerOrderUiMapper.mapDetailsToUiState(
                details = details,
                origin = buyerA,
                showBackButton = true,
                paymentLabelProvider = OrderPaymentLabelProvider { it.name }
            )
            val display = buildOrderDetailsDisplay(ui) as OrderDetailsDisplayState.Content
            assertNull("Pickup code must be hidden for status $blockedStatus", display.content.pickupHandoff)
        }

        val deliveryReady = sampleDetails(
            fulfillment = FulfillmentType.DELIVERY,
            status = OrderStatus.Ready,
            pickupReadiness = OrderPickupReadiness.NOT_APPLICABLE,
            serverIssuedPickupCode = "482910"
        )
        val deliveryUi = CustomerOrderUiMapper.mapDetailsToUiState(
            details = deliveryReady,
            origin = buyerA,
            showBackButton = true,
            paymentLabelProvider = OrderPaymentLabelProvider { it.name }
        )
        val deliveryDisplay = buildOrderDetailsDisplay(deliveryUi) as OrderDetailsDisplayState.Content
        assertNull(deliveryDisplay.content.pickupHandoff)

        val foreignUi = CustomerOrderUiMapper.mapDetailsToUiState(
            details = readyWithCode,
            origin = buyerB,
            showBackButton = true,
            paymentLabelProvider = OrderPaymentLabelProvider { it.name }
        )
        assertFalse(foreignUi.pickupHandoff.isOwnerVerified)
        assertNull(foreignUi.pickupHandoff.serverIssuedCode)
        assertNull((buildOrderDetailsDisplay(foreignUi) as OrderDetailsDisplayState.Content).content.pickupHandoff)

        val employeeVm = createViewModel(
            employee,
            MutableStateFlow<AccessScope?>(employee),
            Wave4OrderRepository(Result.success(readyWithCode))
        )
        try {
            runCurrent()
            assertEquals(OrderLoadError.ACCESS_DENIED, employeeVm.state.value.loadState.error)
            assertNull(employeeVm.state.value.pickupHandoff.serverIssuedCode)
        } finally {
            employeeVm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when delivery order has confirmed fulfillment vs none then partner panel shows server source only`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyerA)

            val confirmedDelivery = sampleDetails(
                fulfillment = FulfillmentType.DELIVERY,
                status = OrderStatus.Delivered,
                pickupReadiness = OrderPickupReadiness.NOT_APPLICABLE,
                partnerClaim = OrderDeliveryPartnerClaim(
                    claimId = "ful-42",
                    partnerName = "Partner Courier",
                    trackingNumbers = listOf("TRK-42"),
                    confirmedFulfillmentStatuses = listOf("FULFILLED"),
                    statusSource = DeliveryStatusSource.SALEOR_FULFILLMENT
                )
            )
            val vmConfirmed =
                createViewModel(buyerA, sessionFlow, Wave4OrderRepository(Result.success(confirmedDelivery)))
            try {
                runCurrent()
                val display = buildOrderDetailsDisplay(vmConfirmed.state.value) as OrderDetailsDisplayState.Content
                val partner = display.content.deliveryPartner
                assertNotNull(partner)
                assertEquals("ful-42", partner?.claimId)
                assertEquals("Partner Courier", partner?.partnerName)
                assertEquals(listOf("TRK-42"), partner?.trackingNumbers)
                assertEquals(listOf("FULFILLED"), partner?.confirmedStatuses)
                assertEquals(DeliveryStatusSource.SALEOR_FULFILLMENT, partner?.statusSource)
                assertFalse(display.content.partnerIsDemo)
            } finally {
                vmConfirmed.viewModelScope.cancel()
                runCurrent()
            }

            val unfulfilledDelivery = sampleDetails(
                fulfillment = FulfillmentType.DELIVERY,
                status = OrderStatus.Placed,
                pickupReadiness = OrderPickupReadiness.NOT_APPLICABLE,
                partnerClaim = OrderDeliveryPartnerClaim(
                    partnerName = "Partner Courier",
                    statusSource = DeliveryStatusSource.NONE
                )
            )
            val vmNone =
                createViewModel(buyerA, sessionFlow, Wave4OrderRepository(Result.success(unfulfilledDelivery)))
            try {
                runCurrent()
                val display = buildOrderDetailsDisplay(vmNone.state.value) as OrderDetailsDisplayState.Content
                val partner = display.content.deliveryPartner!!
                assertNull(partner.claimId)
                assertTrue(partner.trackingNumbers.isEmpty())
                assertTrue(partner.confirmedStatuses.isEmpty())
                assertEquals(DeliveryStatusSource.NONE, partner.statusSource)
                assertFalse(display.content.partnerIsDemo)
            } finally {
                vmNone.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    private fun createViewModel(
        origin: AccessScope,
        sessionFlow: MutableStateFlow<AccessScope?>,
        repo: OrderRepository
    ): CustomerOrderDetailsViewModel = CustomerOrderDetailsViewModel(
        origin = origin,
        orderId = "ord-1",
        session = object : SessionReader {
            override val access = sessionFlow.asStateFlow()
        },
        repository = repo,
        paymentLabelProvider = OrderPaymentLabelProvider { "Оплачен" },
        analytics = AnalyticsTracker { }
    )

    private fun sampleShortageProposal(availableQty: Int, serverSupported: Boolean): OrderShortageProposal =
        OrderShortageProposal(
            changedLines = listOf(
                OrderShortageLineDiff(
                    lineId = "l-milk",
                    productName = "Молоко",
                    orderedQuantity = 2,
                    availableQuantity = availableQty,
                    originalLineTotal = Money.ofMinor(5078L, rub),
                    recalculatedLineTotal = Money.ofMinor(2539L * availableQty, rub),
                    reason = "Нет на полке"
                )
            ),
            originalTotal = Money.ofMinor(6305L, rub),
            recalculatedTotal = if (availableQty == 0) Money.ofMinor(0L, rub) else Money.ofMinor(3766L, rub),
            canAcceptOnServer = serverSupported,
            canCancelOnServer = serverSupported
        )

    private fun sampleDetails(
        fulfillment: FulfillmentType = FulfillmentType.PICKUP,
        status: OrderStatus = OrderStatus.Placed,
        pickupReadiness: OrderPickupReadiness = OrderPickupReadiness.NOT_READY,
        shortageProposal: OrderShortageProposal? = null,
        serverIssuedPickupCode: String? = null,
        capabilities: OrderServerCapabilities = OrderServerCapabilities.SALEOR_DEFAULT,
        partnerClaim: OrderDeliveryPartnerClaim? = null
    ): CustomerOrderDetails {
        val total = Money.ofMinor(6305L, rub)
        return CustomerOrderDetails(
            summary = OrderSummary("ord-1", buyerA.userId, store, fulfillment, status, total),
            number = "1042",
            createdAtIso = "2027-01-01T10:00:00+00:00",
            subtotal = total,
            total = total,
            currency = rub,
            lines = listOf(
                OrderLineItem(
                    lineId = "l-milk",
                    productName = "Молоко",
                    orderedQuantity = 2,
                    fulfilledQuantity = 1,
                    unitPrice = Money.ofMinor(2539L, rub),
                    totalPrice = Money.ofMinor(5078L, rub)
                )
            ),
            delivery = OrderDeliveryInfo(
                fulfillmentType = fulfillment,
                storeId = store,
                storeName = "1K Central",
                shippingMethodName = if (fulfillment == FulfillmentType.DELIVERY) "Partner Courier" else null,
                shippingAddressSummary = if (fulfillment == FulfillmentType.DELIVERY) "Kazan, Lenina 10" else null,
                trackingNumbers = partnerClaim?.trackingNumbers.orEmpty(),
                partnerClaim = partnerClaim
            ),
            payment = OrderPaymentInfo(state = OrderPaymentState.PAID, isPaid = true),
            assembly = OrderAssemblyInfo(OrderAssemblyState.IN_PROGRESS, 2, 1),
            pickupReadiness = pickupReadiness,
            shortageProposal = shortageProposal,
            serverIssuedPickupCode = serverIssuedPickupCode,
            capabilities = capabilities
        )
    }

    private class Wave4OrderRepository(
        initialResult: Result<CustomerOrderDetails>,
        private val acceptGate: CompletableDeferred<Result<CustomerOrderDetails>>? = null,
        private val cancelResult: Result<CustomerOrderDetails>? = null
    ) : OrderRepository {
        var nextDetailsResult: Result<CustomerOrderDetails> = initialResult
        var nextDetailsGate: CompletableDeferred<Result<CustomerOrderDetails>>? = null
        var acceptCalls: Int = 0
        var cancelCalls: Int = 0

        override suspend fun historyPage(first: Int, afterCursor: String?): Result<OrderHistoryPage> = error("Unused")

        override suspend fun orderDetails(orderId: String): Result<CustomerOrderDetails> =
            nextDetailsGate?.await() ?: nextDetailsResult

        override suspend fun acceptShortageProposal(orderId: String): Result<CustomerOrderDetails> {
            acceptCalls += 1
            return acceptGate?.await() ?: super.acceptShortageProposal(orderId)
        }

        override suspend fun cancelOrder(orderId: String): Result<CustomerOrderDetails> {
            cancelCalls += 1
            return cancelResult ?: super.cancelOrder(orderId)
        }

        override suspend fun clearCache() = Unit

        override suspend fun history(): Result<List<OrderSummary>> = error("Unused")

        override suspend fun order(orderId: String): Result<OrderSummary> = error("Unused")
    }
}
