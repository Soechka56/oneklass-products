package ru.oneklass.products.feature.cart.api.domain.model

import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId

/** Ключ изоляции удалённой корзины по пользователю, магазину и каналу Saleor. */
data class CartScopeKey(val userId: UserId, val storeId: StoreId, val channelSlug: String) {
    init {
        require(channelSlug.isNotBlank()) { "Channel slug must not be blank" }
    }
}

/** Предупреждение или расхождение, обнаруженное сервером для строки корзины. */
sealed interface CartLineIssue {
    /** Цена варианта изменилась относительно предыдущего подтверждённого значения. */
    data class PriceChanged(val previousUnitPrice: Money, val currentUnitPrice: Money) : CartLineIssue

    /** На складе недостаточно остатка для запрошенного количества. */
    data class InsufficientStock(val availableQuantity: Int?) : CartLineIssue {
        init {
            require(availableQuantity == null || availableQuantity >= 0) {
                "Available quantity must be non-negative"
            }
        }
    }

    /** Товар или вариант снят с продажи либо недоступен в выбранном канале. */
    data object VariantUnavailable : CartLineIssue

    /** Сервер подтвердил количество, отличающееся от запрошенного. */
    data class QuantityAdjusted(val requestedQuantity: Int, val confirmedQuantity: Int) : CartLineIssue
}

/**
 * Подтверждённая сервером строка корзины с явным разделением [lineId], [productId] и [variantId].
 * Не раскрывает приватный `checkoutId`.
 */
data class CartLine(
    val lineId: String,
    val productId: String,
    val variantId: String,
    val productName: String,
    val variantName: String,
    val thumbnailUrl: String? = null,
    val quantity: Int,
    val unitPrice: Money,
    val priorUnitPrice: Money? = null,
    val totalPrice: Money,
    val priorTotalPrice: Money? = null,
    val quantityAvailable: Int? = null,
    val issues: List<CartLineIssue> = emptyList()
) {
    init {
        require(lineId.isNotBlank()) { "Line ID must not be blank" }
        require(productId.isNotBlank()) { "Product ID must not be blank" }
        require(variantId.isNotBlank()) { "Variant ID must not be blank" }
        require(lineId != variantId && lineId != productId && variantId != productId) {
            "lineId, variantId and productId must remain distinct"
        }
        require(productName.isNotBlank()) { "Product name must not be blank" }
        require(quantity > 0) { "Cart line quantity must be positive" }
        require(quantityAvailable == null || quantityAvailable >= 0) {
            "Available quantity must be non-negative"
        }
    }

    val hasPriceChange: Boolean
        get() = issues.any { it is CartLineIssue.PriceChanged } ||
            (priorUnitPrice != null && priorUnitPrice != unitPrice)

    val isUnavailable: Boolean
        get() = issues.any { it is CartLineIssue.VariantUnavailable }
}

/**
 * Единый снимок подтверждённого сервером состояния корзины для каталога и экрана корзины.
 * Приватный `checkoutId` намеренно исключён из публичной модели и строкового представления.
 */
data class CartSnapshot(
    val scope: CartScopeKey? = null,
    val lines: List<CartLine> = emptyList(),
    val totalQuantity: Int = 0,
    val subtotalPrice: Money? = null,
    val shippingPrice: Money? = null,
    val totalPrice: Money? = null,
    val hasActiveCheckout: Boolean = false,
    val updatedAtEpochMs: Long? = null
) {
    init {
        require(totalQuantity >= 0) { "Total quantity must be non-negative" }
    }

    /** Подтверждённые количества по `variantId` для быстрого отображения счётчиков в каталоге. */
    val quantitiesByVariantId: Map<String, Int>
        get() = lines.associate { it.variantId to it.quantity }

    /** Возвращает подтверждённое количество для [variantId] либо 0, если позиции нет в корзине. */
    fun quantityOf(variantId: String): Int = lines.firstOrNull { it.variantId == variantId }?.quantity ?: 0

    /** Возвращает строку корзины по [variantId] либо `null`. */
    fun lineForVariant(variantId: String): CartLine? = lines.firstOrNull { it.variantId == variantId }

    companion object {
        val EMPTY: CartSnapshot = CartSnapshot()
    }
}

/** Причина отказа операции с удалённой корзиной Saleor. */
enum class CartErrorReason {
    NETWORK_UNAVAILABLE,
    TIMEOUT,
    UNAUTHORIZED,
    FORBIDDEN,
    INSUFFICIENT_STOCK,
    QUANTITY_LIMIT_EXCEEDED,
    VARIANT_UNAVAILABLE,
    CHECKOUT_NOT_FOUND,
    SERVER_ERROR,
    RATE_LIMITED,
    GRAPHQL_ERROR,
    INVALID_RESPONSE
}

/**
 * Типизированная ошибка операции корзины без раскрытия секретов, токенов и `checkoutId`.
 */
class CartOperationException(
    val reason: CartErrorReason,
    message: String,
    val errorCode: String? = null,
    val availableQuantity: Int? = null,
    cause: Throwable? = null
) : RuntimeException(message, cause)
