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
    val paymentReadiness: CheckoutPaymentReadiness = CheckoutPaymentReadiness.Unavailable
) {
    val hasClickAndCollect: Boolean
        get() = collectionPoints.isNotEmpty()

    val hasBlockingLineIssues: Boolean
        get() = snapshot.lines.any { it.isUnavailable }

    val requiresPriceReview: Boolean
        get() = snapshot.lines.any { it.hasPriceChange }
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
