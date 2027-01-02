package ru.oneklass.products.feature.cart.api.domain.model

import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money

/** Адрес доставки, передаваемый в `checkoutShippingAddressUpdate` для расчёта тарифов на сервере. */
data class CheckoutAddressInput(
    val streetAddress1: String,
    val streetAddress2: String = "",
    val city: String,
    val postalCode: String,
    val countryCode: String,
    val countryArea: String = "",
    val firstName: String = "",
    val lastName: String = ""
) {
    init {
        require(streetAddress1.isNotBlank()) { "Street address must not be blank" }
        require(city.isNotBlank()) { "City must not be blank" }
        require(countryCode.length == COUNTRY_CODE_LENGTH && countryCode.all { it in 'A'..'Z' }) {
            "Country code must be 2 uppercase ASCII letters"
        }
    }

    companion object {
        private const val COUNTRY_CODE_LENGTH: Int = 2
    }
}

/** Доступная серверная точка самовывоза (Saleor Click and Collect Warehouse). */
data class CheckoutCollectionPoint(
    val id: String,
    val name: String,
    val addressSummary: String? = null,
    val isPrivate: Boolean = false,
    val clickAndCollectOption: String? = null
) {
    init {
        require(id.isNotBlank()) { "Collection point ID must not be blank" }
        require(name.isNotBlank()) { "Collection point name must not be blank" }
    }
}

/** Подтверждённый сервером тариф доставки для текущего адреса черновика. */
data class CheckoutShippingRate(
    val id: String,
    val name: String,
    val price: Money,
    val minimumDeliveryDays: Int? = null,
    val maximumDeliveryDays: Int? = null
) {
    init {
        require(id.isNotBlank()) { "Shipping rate ID must not be blank" }
        require(name.isNotBlank()) { "Shipping rate name must not be blank" }
    }
}

/** Платёжный шлюз, доступный на витрине Saleor (`shop.availablePaymentGateways`). */
data class CheckoutPaymentGateway(val id: String, val name: String) {
    init {
        require(id.isNotBlank()) { "Payment gateway ID must not be blank" }
    }
}

/** Готовность контура оплаты на стенде без имитации успешного списания. */
sealed interface CheckoutPaymentReadiness {
    /** На стенде отсутствуют подключённые платёжные шлюзы — оформление с оплатой заблокировано. */
    data object Unavailable : CheckoutPaymentReadiness

    /** Витрина вернула хотя бы один доступный платёжный шлюз. */
    data class Available(val gateways: List<CheckoutPaymentGateway>) : CheckoutPaymentReadiness {
        init {
            require(gateways.isNotEmpty()) { "Available payment readiness requires non-empty gateways" }
        }
    }
}

/** Проверяет наличие проблем с доступностью, остатком или корректировкой количества в строке корзины. */
fun CartLine.hasStockOrAvailabilityIssue(): Boolean = isUnavailable ||
    issues.any { issue ->
        when (issue) {
            CartLineIssue.VariantUnavailable -> true
            is CartLineIssue.InsufficientStock ->
                issue.availableQuantity == null || quantity > issue.availableQuantity
            is CartLineIssue.QuantityAdjusted -> true
            is CartLineIssue.PriceChanged -> false
        }
    } ||
    (quantityAvailable != null && quantity > quantityAvailable)

/**
 * Полное состояние доступной части оформления заказа (C3) без раскрытия приватного `checkoutId`.
 */
data class CheckoutFlowState(
    val scope: CartScopeKey,
    val snapshot: CartSnapshot,
    val isShippingRequired: Boolean,
    val activeFulfillment: FulfillmentType,
    val selectedDeliveryMethodId: String? = null,
    val collectionPoints: List<CheckoutCollectionPoint> = emptyList(),
    val shippingRates: List<CheckoutShippingRate> = emptyList(),
    val shippingAddressSummary: String? = null,
    val customerNote: String? = null,
    val discountAmount: Money? = null,
    val totalBalance: Money? = null,
    val authorizeStatus: String? = null,
    val chargeStatus: String? = null,
    val paymentReadiness: CheckoutPaymentReadiness = CheckoutPaymentReadiness.Unavailable,
    val defaultCountryCode: String? = null
) {
    val hasClickAndCollect: Boolean
        get() = collectionPoints.isNotEmpty()

    val hasStockOrAvailabilityIssues: Boolean
        get() = snapshot.lines.any(CartLine::hasStockOrAvailabilityIssue)

    val hasBlockingLineIssues: Boolean
        get() = hasStockOrAvailabilityIssues

    val requiresPriceReview: Boolean
        get() = snapshot.lines.any { it.hasPriceChange }

    val requiresCartReview: Boolean
        get() = requiresPriceReview || hasBlockingLineIssues
}

/** Результат сверки `UC-02` после потери ответа при подтверждении заказа. */
sealed interface CheckoutOrderRecoveryResult {
    /** Заказ с совпавшим `checkoutId` уже создан на сервере — повторное оформление запрещено. */
    data class OrderConfirmed(val orderId: String, val orderNumber: String) : CheckoutOrderRecoveryResult

    /** Заказ не найден, но черновик ещё активен на сервере с актуальным состоянием. */
    data class DraftStillActive(val flowState: CheckoutFlowState) : CheckoutOrderRecoveryResult

    /** Ни заказ, ни активный черновик не найдены. */
    data object NotFound : CheckoutOrderRecoveryResult
}

/** Параметры попытки подтверждения заказа для проверки перед финализацией. */
data class CheckoutConfirmationRequest(
    val flowState: CheckoutFlowState?,
    val fulfillment: FulfillmentType,
    val recipientName: String,
    val selectedPickupPointId: String? = null,
    val deliveryAddress: String = "",
    val selectedShippingRateId: String? = null,
    val customerNote: String = ""
)

/** Провалидированный пакет подтверждения заказа для обработчика финализации (без приватного `checkoutId`). */
data class PreparedCheckoutConfirmation(
    val scope: CartScopeKey,
    val fulfillment: FulfillmentType,
    val deliveryMethodId: String,
    val recipientName: String,
    val deliveryAddress: String? = null,
    val customerNote: String? = null,
    val totalPrice: Money? = null,
    val paymentGatewayId: String
)

/** Причина блокировки подтверждения заказа до вызова `checkoutComplete`. */
sealed interface CheckoutConfirmationBlocker {
    /** Отсутствует активная покупательская сессия или выбранный магазин. */
    data object SessionUnavailable : CheckoutConfirmationBlocker

    /** Актуальный серверный черновик не загружен либо не совпадает с текущей сессией. */
    data object DraftUnavailable : CheckoutConfirmationBlocker

    /** В корзине нет позиций. */
    data object EmptyCart : CheckoutConfirmationBlocker

    /** Цены изменились — требуется пересмотр корзины до подтверждения. */
    data object PriceChanged : CheckoutConfirmationBlocker

    /** Есть недоступные товары, нехватка остатка или скорректированное количество. */
    data object AvailabilityIssue : CheckoutConfirmationBlocker

    /** Не указано имя получателя. */
    data object RecipientNameRequired : CheckoutConfirmationBlocker

    /** На сервере нет доступных точек самовывоза. */
    data object PickupPointsUnavailable : CheckoutConfirmationBlocker

    /** Не выбрана подтверждённая сервером точка самовывоза. */
    data object PickupPointRequired : CheckoutConfirmationBlocker

    /** Не заполнен адрес доставки. */
    data object DeliveryAddressRequired : CheckoutConfirmationBlocker

    /** Для указанного адреса нет подтверждённых тарифов доставки. */
    data object DeliveryUnavailable : CheckoutConfirmationBlocker

    /** Не выбран подтверждённый сервером тариф доставки. */
    data object ShippingRateRequired : CheckoutConfirmationBlocker

    /** На витрине нет доступного платёжного шлюза — оформление заблокировано. */
    data object PaymentUnavailable : CheckoutConfirmationBlocker
}

/** Результат валидации подготовки подтверждения заказа до передачи в [CheckoutConfirmationHandler]. */
sealed interface CheckoutConfirmationPreparation {
    /** Все проверки пройдены — заказ готов к передаче в обработчик финализации. */
    data class Ready(val confirmation: PreparedCheckoutConfirmation) : CheckoutConfirmationPreparation

    /** Подтверждение заблокировано одной или несколькими проверками. */
    data class Blocked(val blockers: List<CheckoutConfirmationBlocker>) : CheckoutConfirmationPreparation {
        init {
            require(blockers.isNotEmpty()) { "Blocked preparation requires at least one blocker" }
        }
    }
}

/** Результат выполнения обработчика подтверждения заказа. */
sealed interface CheckoutConfirmationResult {
    /** На стенде отсутствует доступная оплата — `checkoutComplete` не вызывался. */
    data class BlockedPaymentUnavailable(val reason: String? = null) : CheckoutConfirmationResult

    /** Подготовка пройдена, но финализация (`checkoutComplete`) отложена до волны 3 без создания заказа. */
    data class DeferredForWave3(val reason: String? = null) : CheckoutConfirmationResult

    /** Заказ создан на сервере (используется при подключении `checkoutComplete` в волне 3). */
    data class Confirmed(val orderId: String, val orderNumber: String) : CheckoutConfirmationResult

    /** Потеря ответа при финализации — требуется `UC-02` сверка через `Order.checkoutId`. */
    data class VerificationRequired(val message: String? = null) : CheckoutConfirmationResult

    /** Ошибка при попытке финализации заказа. */
    data class Failed(val message: String? = null) : CheckoutConfirmationResult
}
