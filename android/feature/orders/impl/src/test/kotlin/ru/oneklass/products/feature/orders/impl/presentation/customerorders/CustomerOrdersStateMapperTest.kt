package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.feature.orders.api.domain.model.DeliveryStatusSource
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadState

class CustomerOrdersStateMapperTest {
    private val owner = UserId("buyer-1")
    private val store = StoreId("store-central")

    private fun summary(
        orderId: String = "ord-1",
        fulfillment: FulfillmentType = FulfillmentType.PICKUP,
        status: OrderStatus = OrderStatus.Placed,
        minorUnits: Long = 6305L,
        currency: CurrencyCode = CurrencyCode.RUB,
        scale: Int = Money.DEFAULT_SCALE
    ): OrderSummary = OrderSummary(
        orderId = orderId,
        ownerId = owner,
        storeId = store,
        fulfillment = fulfillment,
        status = status,
        total = Money(minorUnits = minorUnits, currency = currency, scale = scale)
    )

    @Test
    fun `when formatting money then original currency scale and sign are preserved`() {
        val cases = listOf(
            Triple(Money(6305L, CurrencyCode.RUB), false, "63,05\u00A0₽"),
            Triple(Money(3766L, CurrencyCode.RUB), false, "37,66\u00A0₽"),
            Triple(Money(-2539L, CurrencyCode.RUB), true, "−25,39\u00A0₽"),
            Triple(Money(2539L, CurrencyCode.RUB), true, "+25,39\u00A0₽"),
            Triple(Money(0L, CurrencyCode.RUB), true, "0,00\u00A0₽"),
            Triple(Money(1234567L, CurrencyCode("USD")), false, "12\u00A0345,67\u00A0USD"),
            Triple(Money(599L, CurrencyCode("PLN")), false, "5,99\u00A0PLN"),
            Triple(Money(1000L, CurrencyCode("JPY"), scale = 0), false, "1\u00A0000\u00A0JPY"),
            Triple(Money(12345L, CurrencyCode("BHD"), scale = 3), false, "12,345\u00A0BHD")
        )

        cases.forEach { (money, signed, expected) ->
            assertEquals(expected, formatOrderMoney(money, signed = signed))
        }
    }

    @Test
    fun `when money is Long MIN_VALUE then formatting does not overflow`() {
        val formatted = formatOrderMoney(Money(Long.MIN_VALUE, CurrencyCode.RUB))

        assertTrue(formatted.startsWith("−"))
        assertTrue(formatted.endsWith("\u00A0₽"))
    }

    @Test
    fun `when computing delta for matching or mismatched units then result matches exact rules`() {
        assertEquals(
            Money(-2539L, CurrencyCode.RUB),
            computeMoneyDelta(Money(6305L, CurrencyCode.RUB), Money(3766L, CurrencyCode.RUB))
        )
        assertNull(computeMoneyDelta(Money(6305L, CurrencyCode.RUB), Money(3766L, CurrencyCode("USD"))))
        assertNull(computeMoneyDelta(Money(6305L, CurrencyCode.RUB, scale = 2), Money(3766L, CurrencyCode.RUB, 3)))
    }

    @Test
    fun `when resolving statuses then ready distinguishes pickup and delivery and unknown is neutral`() {
        val cases = listOf(
            Triple(OrderStatus.Placed, FulfillmentType.PICKUP, CustomerOrderStatusKey.PLACED to CustomerOrderTone.INFO),
            Triple(
                OrderStatus.Picking,
                FulfillmentType.DELIVERY,
                CustomerOrderStatusKey.PICKING to CustomerOrderTone.INFO
            ),
            Triple(
                OrderStatus.NeedsReview,
                FulfillmentType.PICKUP,
                CustomerOrderStatusKey.NEEDS_REVIEW to CustomerOrderTone.WARNING
            ),
            Triple(
                OrderStatus.Ready,
                FulfillmentType.PICKUP,
                CustomerOrderStatusKey.READY_PICKUP to CustomerOrderTone.SUCCESS
            ),
            Triple(
                OrderStatus.Ready,
                FulfillmentType.DELIVERY,
                CustomerOrderStatusKey.READY_DELIVERY to CustomerOrderTone.SUCCESS
            ),
            Triple(
                OrderStatus.Issued,
                FulfillmentType.PICKUP,
                CustomerOrderStatusKey.ISSUED to CustomerOrderTone.SUCCESS
            ),
            Triple(
                OrderStatus.InDelivery,
                FulfillmentType.DELIVERY,
                CustomerOrderStatusKey.IN_DELIVERY to CustomerOrderTone.INFO
            ),
            Triple(
                OrderStatus.Delivered,
                FulfillmentType.DELIVERY,
                CustomerOrderStatusKey.DELIVERED to CustomerOrderTone.SUCCESS
            ),
            Triple(
                OrderStatus.Cancelled,
                FulfillmentType.PICKUP,
                CustomerOrderStatusKey.CANCELLED to CustomerOrderTone.DANGER
            ),
            Triple(
                OrderStatus.Unknown("FUTURE"),
                FulfillmentType.PICKUP,
                CustomerOrderStatusKey.UNKNOWN to CustomerOrderTone.NEUTRAL
            ),
            Triple(
                OrderStatus.Unknown(""),
                FulfillmentType.DELIVERY,
                CustomerOrderStatusKey.UNKNOWN to CustomerOrderTone.NEUTRAL
            )
        )

        cases.forEach { (status, fulfillment, expected) ->
            assertEquals(expected, resolveStatusPresentation(status, fulfillment))
        }
    }

    @Test
    fun `when building stages then pickup delivery terminal unknown and mismatched states behave safely`() {
        val pickupNeedsReview = buildOrderStages(OrderStatus.NeedsReview, FulfillmentType.PICKUP)
        assertEquals(4, pickupNeedsReview.size)
        assertTrue(pickupNeedsReview[0].passed)
        assertTrue(pickupNeedsReview[1].current)
        assertEquals(OrderStageKey.ISSUED, pickupNeedsReview.last().key)

        val deliveryReady = buildOrderStages(OrderStatus.Ready, FulfillmentType.DELIVERY)
        assertEquals(5, deliveryReady.size)
        assertTrue(deliveryReady[0].passed && deliveryReady[1].passed)
        assertTrue(deliveryReady[2].current)
        assertEquals(OrderStageKey.DELIVERED, deliveryReady.last().key)

        assertTrue(buildOrderStages(OrderStatus.Cancelled, FulfillmentType.PICKUP).isEmpty())
        assertTrue(buildOrderStages(OrderStatus.Unknown("NEW"), FulfillmentType.DELIVERY).isEmpty())
        assertTrue(buildOrderStages(OrderStatus.Issued, FulfillmentType.DELIVERY).isEmpty())
        assertTrue(buildOrderStages(OrderStatus.InDelivery, FulfillmentType.PICKUP).isEmpty())
        assertTrue(buildOrderStages(OrderStatus.Delivered, FulfillmentType.PICKUP).isEmpty())
    }

    @Test
    fun `when history has urgent and optional metadata then urgent orders float first without fake fields`() {
        val state = OrderHistoryUiState(
            loadState = OrderLoadState(
                data = listOf(
                    summary(orderId = "ord-a", status = OrderStatus.Ready),
                    summary(orderId = "ord-b", status = OrderStatus.NeedsReview),
                    summary(orderId = "ord-c", status = OrderStatus.Placed),
                    summary(orderId = "ord-d", status = OrderStatus.NeedsReview)
                )
            ),
            metadataByOrderId = mapOf(
                "ord-b" to OrderListMetadata(displayNumber = " 1042 ", createdAtLabel = "01.01.2027", lineCount = 2),
                "ord-a" to OrderListMetadata(displayNumber = "   ", createdAtLabel = "", lineCount = -1)
            ),
            selectedOrderId = "ord-b"
        )

        val display = buildOrderHistoryDisplay(state)

        assertEquals(listOf("ord-b", "ord-d", "ord-a", "ord-c"), display.rows.map { it.orderId })
        assertTrue(display.rows[0].isUrgent)
        assertTrue(display.rows[0].isSelected)
        assertEquals("1042", display.rows[0].displayNumber)
        assertEquals("01.01.2027", display.rows[0].createdAtLabel)
        assertEquals(2, display.rows[0].lineCount)
        assertEquals("ord-a", display.rows[2].displayNumber)
        assertNull(display.rows[2].createdAtLabel)
        assertNull(display.rows[2].lineCount)
    }

    @Test
    fun `when history refreshes or encounters errors then retention follows contract`() {
        val list = listOf(summary(orderId = "ord-1"))

        val refreshing = buildOrderHistoryDisplay(
            OrderHistoryUiState(OrderLoadState(data = list, loading = true))
        )
        assertTrue(refreshing.isRefreshing)
        assertFalse(refreshing.isInitialLoading)
        assertEquals(1, refreshing.rows.size)

        val networkWithHistory = buildOrderHistoryDisplay(
            OrderHistoryUiState(OrderLoadState(data = list, error = OrderLoadError.NETWORK))
        )
        assertEquals(OrderLoadError.NETWORK, networkWithHistory.bannerError)
        assertNull(networkWithHistory.blockingError)
        assertEquals(1, networkWithHistory.rows.size)

        val networkEmpty = buildOrderHistoryDisplay(
            OrderHistoryUiState(OrderLoadState(data = emptyList(), error = OrderLoadError.NETWORK))
        )
        assertNull(networkEmpty.bannerError)
        assertEquals(OrderLoadError.NETWORK, networkEmpty.blockingError)
        assertFalse(networkEmpty.isEmpty)

        for (fatal in listOf(OrderLoadError.ACCESS_DENIED, OrderLoadError.UNAVAILABLE)) {
            val cleared = buildOrderHistoryDisplay(
                OrderHistoryUiState(OrderLoadState(data = list, error = fatal))
            )
            assertTrue(cleared.rows.isEmpty())
            assertEquals(fatal, cleared.blockingError)
        }

        val initial = buildOrderHistoryDisplay(OrderHistoryUiState(OrderLoadState(loading = true)))
        assertTrue(initial.isInitialLoading)
        assertFalse(initial.isEmpty)

        val empty = buildOrderHistoryDisplay(OrderHistoryUiState(OrderLoadState(data = emptyList())))
        assertTrue(empty.isEmpty)

        val idleWithoutData = buildOrderHistoryDisplay(OrderHistoryUiState(OrderLoadState()))
        assertEquals(OrderLoadError.UNAVAILABLE, idleWithoutData.blockingError)
    }

    @Test
    fun `when review has canonical shortage then totals delta and permissions map accurately`() {
        val review = OrderShortageReviewUi(
            changedLines = listOf(
                OrderReviewLineUi(
                    lineId = "milk",
                    title = "Молоко",
                    originalQuantity = 2,
                    newQuantity = 1,
                    originalLineTotal = Money(5078L, CurrencyCode.RUB),
                    newLineTotal = Money(2539L, CurrencyCode.RUB),
                    unitLabel = "шт.",
                    reason = "Нет на полке"
                )
            ),
            originalTotal = Money(6305L, CurrencyCode.RUB),
            newTotal = Money(3766L, CurrencyCode.RUB),
            canAcceptPermission = true,
            canCancelPermission = true
        )

        val normal = buildOrderReviewDisplay(review, OrderStatus.NeedsReview, emptyList(), actionInProgress = false)
        assertEquals("63,05\u00A0₽", normal.originalTotalFormatted)
        assertEquals("37,66\u00A0₽", normal.newTotalFormatted)
        assertEquals("−25,39\u00A0₽", normal.deltaFormatted)
        assertTrue(normal.showAcceptAction && normal.acceptEnabled)
        assertTrue(normal.showCancelAction && normal.cancelEnabled)

        val busy = buildOrderReviewDisplay(review, OrderStatus.NeedsReview, emptyList(), actionInProgress = true)
        assertTrue(busy.showAcceptAction && !busy.acceptEnabled)
        assertTrue(busy.showCancelAction && !busy.cancelEnabled)

        val noPerm = buildOrderReviewDisplay(
            review.copy(canAcceptPermission = false, canCancelPermission = false),
            OrderStatus.NeedsReview,
            emptyList(),
            actionInProgress = false
        )
        assertFalse(noPerm.showAcceptAction)
        assertFalse(noPerm.showCancelAction)

        val wrongStatus = buildOrderReviewDisplay(review, OrderStatus.Ready, emptyList(), actionInProgress = false)
        assertFalse(wrongStatus.showAcceptAction)
        assertFalse(wrongStatus.showCancelAction)

        val mismatched = buildOrderReviewDisplay(
            review.copy(newTotal = Money(3766L, CurrencyCode("USD"))),
            OrderStatus.NeedsReview,
            emptyList(),
            actionInProgress = false
        )
        assertNull(mismatched.deltaFormatted)
    }

    @Test
    fun `when review composition is completely empty then accept is hidden even with permission`() {
        val zeroChanged = OrderShortageReviewUi(
            changedLines = listOf(OrderReviewLineUi("milk", "Молоко", 2, 0)),
            originalTotal = Money(6305L, CurrencyCode.RUB),
            newTotal = Money(0L, CurrencyCode.RUB),
            canAcceptPermission = true,
            canCancelPermission = true
        )
        val hiddenWhenOnlyZeroLines = buildOrderReviewDisplay(
            zeroChanged,
            OrderStatus.NeedsReview,
            lines = emptyList(),
            actionInProgress = false
        )
        assertTrue(hiddenWhenOnlyZeroLines.isCompositionEmpty)
        assertFalse(hiddenWhenOnlyZeroLines.showAcceptAction)
        assertTrue(hiddenWhenOnlyZeroLines.showCancelAction)

        val linesWithRemainingItem = listOf(
            OrderLineUi("milk", "Молоко", orderedQuantity = 2, pickedQuantity = 0),
            OrderLineUi("bread", "Батон", orderedQuantity = 1, pickedQuantity = 1)
        )
        val partialAllowed = buildOrderReviewDisplay(
            zeroChanged.copy(newTotal = Money(1227L, CurrencyCode.RUB)),
            OrderStatus.NeedsReview,
            lines = linesWithRemainingItem,
            actionInProgress = false
        )
        assertFalse(partialAllowed.isCompositionEmpty)
        assertTrue(partialAllowed.showAcceptAction)

        val explicitEmptyFlag = buildOrderReviewDisplay(
            zeroChanged.copy(isCompositionEmpty = true),
            OrderStatus.NeedsReview,
            lines = linesWithRemainingItem,
            actionInProgress = false
        )
        assertTrue(explicitEmptyFlag.isCompositionEmpty)
        assertFalse(explicitEmptyFlag.showAcceptAction)
    }

    @Test
    fun `when resolving pickup handoff then only verified ready pickup shows action or server code`() {
        val readyPickup = summary(orderId = "p1", fulfillment = FulfillmentType.PICKUP, status = OrderStatus.Ready)
        val allowed = PickupHandoffPermission(isOwnerVerified = true, canRequestCode = true)

        val actionDisplay = buildOrderDetailsDisplay(
            OrderDetailsUiState(loadState = OrderLoadState(data = readyPickup), pickupHandoff = allowed)
        ) as OrderDetailsDisplayState.Content
        assertNotNull(actionDisplay.content.pickupHandoff)
        assertNull(actionDisplay.content.pickupHandoff?.serverIssuedCode)
        assertTrue(actionDisplay.content.pickupHandoff?.showRequestAction == true)

        val codeDisplay = buildOrderDetailsDisplay(
            OrderDetailsUiState(
                loadState = OrderLoadState(data = readyPickup),
                pickupHandoff = PickupHandoffPermission(isOwnerVerified = true, serverIssuedCode = "482910")
            )
        ) as OrderDetailsDisplayState.Content
        assertEquals("482910", codeDisplay.content.pickupHandoff?.serverIssuedCode)
        assertFalse(codeDisplay.content.pickupHandoff?.showRequestAction == true)

        val unverified = buildOrderDetailsDisplay(
            OrderDetailsUiState(
                loadState = OrderLoadState(data = readyPickup),
                pickupHandoff = PickupHandoffPermission(
                    isOwnerVerified = false,
                    canRequestCode = true,
                    serverIssuedCode = "482910"
                )
            )
        ) as OrderDetailsDisplayState.Content
        assertNull(unverified.content.pickupHandoff)

        val defaultPermission = buildOrderDetailsDisplay(
            OrderDetailsUiState(loadState = OrderLoadState(data = readyPickup))
        ) as OrderDetailsDisplayState.Content
        assertNull(defaultPermission.content.pickupHandoff)

        val delivery = readyPickup.copy(fulfillment = FulfillmentType.DELIVERY)
        val deliveryDisplay = buildOrderDetailsDisplay(
            OrderDetailsUiState(
                loadState = OrderLoadState(data = delivery),
                pickupHandoff = allowed.copy(serverIssuedCode = "482910")
            )
        ) as OrderDetailsDisplayState.Content
        assertNull(deliveryDisplay.content.pickupHandoff)

        val blockedStatuses = OrderStatus.knownStatuses.filterNot { it == OrderStatus.Ready } +
            OrderStatus.Unknown("FUTURE_READY")
        blockedStatuses.forEach { blockedStatus ->
            val result = buildOrderDetailsDisplay(
                OrderDetailsUiState(
                    loadState = OrderLoadState(data = readyPickup.copy(status = blockedStatus)),
                    pickupHandoff = allowed.copy(serverIssuedCode = "482910")
                )
            ) as OrderDetailsDisplayState.Content
            assertNull(result.content.pickupHandoff)
        }
    }

    @Test
    fun `when details are loading errored or mismatched then stale summary and private actions are cleared`() {
        val readyPickup = summary(orderId = "ord-1", fulfillment = FulfillmentType.PICKUP, status = OrderStatus.Ready)
        val populatedBase = OrderDetailsUiState(
            loadState = OrderLoadState(data = readyPickup),
            expectedOrderId = "ord-1",
            lines = listOf(OrderLineUi("l1", "Молоко", 2)),
            pickupHandoff = PickupHandoffPermission(
                isOwnerVerified = true,
                canRequestCode = true,
                serverIssuedCode = "482910"
            )
        )

        val loading = buildOrderDetailsDisplay(
            populatedBase.copy(loadState = OrderLoadState(data = readyPickup, loading = true))
        )
        assertEquals(OrderDetailsDisplayState.Loading, loading)

        for (error in OrderLoadError.entries) {
            val errored = buildOrderDetailsDisplay(
                populatedBase.copy(loadState = OrderLoadState(data = readyPickup, error = error))
            )
            assertEquals(OrderDetailsDisplayState.Error(error), errored)
        }

        val mismatched = buildOrderDetailsDisplay(populatedBase.copy(expectedOrderId = "other-order"))
        assertEquals(OrderDetailsDisplayState.Error(OrderLoadError.ACCESS_DENIED), mismatched)
    }

    @Test
    fun `when order is paid but not ready then payment stays separate and readiness is unchanged`() {
        val placed = summary(fulfillment = FulfillmentType.PICKUP, status = OrderStatus.Placed)
        val result = buildOrderDetailsDisplay(
            OrderDetailsUiState(
                loadState = OrderLoadState(data = placed),
                paymentStatusLabel = "Оплачен",
                pickupHandoff = PickupHandoffPermission(isOwnerVerified = true, canRequestCode = true)
            )
        ) as OrderDetailsDisplayState.Content

        assertEquals(CustomerOrderStatusKey.PLACED, result.content.statusKey)
        assertEquals("Оплачен", result.content.paymentStatusLabel)
        assertNull(result.content.pickupHandoff)
    }

    @Test
    fun `when status is unknown then neutral flag is set without stages review or pickup handoff`() {
        val unknown = summary(fulfillment = FulfillmentType.PICKUP, status = OrderStatus.Unknown("SECRET_RAW"))
        val review = OrderShortageReviewUi(
            changedLines = emptyList(),
            originalTotal = Money(6305L, CurrencyCode.RUB),
            newTotal = Money(3766L, CurrencyCode.RUB),
            canAcceptPermission = true,
            canCancelPermission = true
        )
        val result = buildOrderDetailsDisplay(
            OrderDetailsUiState(
                loadState = OrderLoadState(data = unknown),
                review = review,
                pickupHandoff = PickupHandoffPermission(isOwnerVerified = true, canRequestCode = true)
            )
        ) as OrderDetailsDisplayState.Content

        assertTrue(result.content.isUnknownStatus)
        assertEquals(CustomerOrderStatusKey.UNKNOWN, result.content.statusKey)
        assertEquals(CustomerOrderTone.NEUTRAL, result.content.tone)
        assertTrue(result.content.stages.isEmpty())
        assertNull(result.content.review)
        assertNull(result.content.pickupHandoff)
        assertFalse(result.content.showPickedProgress)
        assertFalse(result.content.toString().contains("SECRET_RAW"))
    }

    @Test
    fun `when history has next page or is loading more then pagination display flags stay mutually exclusive`() {
        val list = listOf(summary(orderId = "ord-1"))
        val readyForMore = buildOrderHistoryDisplay(
            OrderHistoryUiState(
                loadState = OrderLoadState(data = list),
                metadataByOrderId = mapOf("ord-1" to OrderListMetadata(storeName = " 1K Central ")),
                hasNextPage = true,
                isLoadingMore = false
            )
        )
        assertTrue(readyForMore.canLoadMore)
        assertFalse(readyForMore.isLoadingMore)
        assertFalse(readyForMore.isRefreshing)
        assertEquals("1K Central", readyForMore.rows.single().storeName)

        val loadingMore = buildOrderHistoryDisplay(
            OrderHistoryUiState(
                loadState = OrderLoadState(data = list),
                hasNextPage = true,
                isLoadingMore = true
            )
        )
        assertFalse(loadingMore.canLoadMore)
        assertTrue(loadingMore.isLoadingMore)
        assertFalse(loadingMore.isRefreshing)
    }

    @Test
    fun `when details carry totals tracking and assembly then delivery and pickup format accurately`() {
        val pickupSummary = summary(fulfillment = FulfillmentType.PICKUP, status = OrderStatus.Placed)
        val pickupDisplay = buildOrderDetailsDisplay(
            OrderDetailsUiState(
                loadState = OrderLoadState(data = pickupSummary),
                subtotal = Money(6305L, CurrencyCode.RUB),
                shippingPrice = Money(0L, CurrencyCode.RUB),
                discount = Money(500L, CurrencyCode.RUB),
                assemblyStatusLabel = "Не начата",
                trackingNumbers = listOf("TRK-IGNORED-FOR-PICKUP")
            )
        ) as OrderDetailsDisplayState.Content

        assertEquals("63,05\u00A0₽", pickupDisplay.content.subtotalFormatted)
        assertNull(pickupDisplay.content.shippingPriceFormatted)
        assertEquals("−5,00\u00A0₽", pickupDisplay.content.discountFormatted)
        assertEquals("Не начата", pickupDisplay.content.assemblyStatusLabel)
        assertTrue(pickupDisplay.content.trackingNumbers.isEmpty())

        val deliverySummary = summary(fulfillment = FulfillmentType.DELIVERY, status = OrderStatus.InDelivery)
        val deliveryDisplay = buildOrderDetailsDisplay(
            OrderDetailsUiState(
                loadState = OrderLoadState(data = deliverySummary),
                subtotal = Money(6305L, CurrencyCode.RUB),
                shippingPrice = Money(0L, CurrencyCode.RUB),
                assemblyStatusLabel = "Завершена",
                trackingNumbers = listOf(" TRK-1 ", "TRK-1", " ")
            )
        ) as OrderDetailsDisplayState.Content

        assertEquals("0,00\u00A0₽", deliveryDisplay.content.shippingPriceFormatted)
        assertEquals(listOf("TRK-1"), deliveryDisplay.content.trackingNumbers)
    }

    @Test
    fun `when details carry refresh overlay unsupported pickup notice or delivery partner then display maps safely`() {
        val readyPickup = summary(fulfillment = FulfillmentType.PICKUP, status = OrderStatus.Ready)
        val unsupportedPickupDisplay = buildOrderDetailsDisplay(
            OrderDetailsUiState(
                loadState = OrderLoadState(data = readyPickup),
                pickupHandoff = PickupHandoffPermission(
                    isOwnerVerified = true,
                    canRequestCode = false,
                    serverIssuedCode = null,
                    isCodeIssuanceUnsupported = true
                ),
                isRefreshing = true,
                refreshError = OrderLoadError.NETWORK,
                actionMessage = OrderActionMessage.PICKUP_CODE_UNSUPPORTED
            )
        ) as OrderDetailsDisplayState.Content

        assertTrue(unsupportedPickupDisplay.content.isRefreshing)
        assertEquals(OrderLoadError.NETWORK, unsupportedPickupDisplay.content.refreshBannerError)
        assertEquals(OrderActionMessage.PICKUP_CODE_UNSUPPORTED, unsupportedPickupDisplay.content.actionMessage)
        assertNull(unsupportedPickupDisplay.content.deliveryPartner)
        assertTrue(unsupportedPickupDisplay.content.pickupHandoff?.showUnsupportedNotice == true)
        assertFalse(unsupportedPickupDisplay.content.pickupHandoff?.showRequestAction == true)
        assertNull(unsupportedPickupDisplay.content.pickupHandoff?.serverIssuedCode)

        val fatalRefresh = buildOrderDetailsDisplay(
            OrderDetailsUiState(
                loadState = OrderLoadState(data = readyPickup),
                refreshError = OrderLoadError.ACCESS_DENIED
            )
        )
        assertEquals(OrderDetailsDisplayState.Error(OrderLoadError.ACCESS_DENIED), fatalRefresh)

        val delivery = summary(fulfillment = FulfillmentType.DELIVERY, status = OrderStatus.InDelivery)
        val deliveryDisplay = buildOrderDetailsDisplay(
            OrderDetailsUiState(
                loadState = OrderLoadState(data = delivery),
                deliveryPartner = OrderDeliveryPartnerUi(
                    claimId = "ful-9",
                    partnerName = "Partner Courier",
                    trackingNumbers = listOf("TRK-9"),
                    confirmedStatuses = listOf("FULFILLED"),
                    statusSource = DeliveryStatusSource.SALEOR_FULFILLMENT
                )
            )
        ) as OrderDetailsDisplayState.Content
        assertEquals("ful-9", deliveryDisplay.content.deliveryPartner?.claimId)
        assertEquals(
            DeliveryStatusSource.SALEOR_FULFILLMENT,
            deliveryDisplay.content.deliveryPartner?.statusSource
        )
    }
}
