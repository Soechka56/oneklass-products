package ru.oneklass.products.feature.cart.impl.presentation.basket

import android.content.Context
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.impl.R

interface CartMessageProvider {
    fun lineErrorMessage(error: Throwable): String

    fun syncErrorMessage(error: Throwable): String

    fun clearCartErrorMessage(error: Throwable): String

    fun changeReasonPrice(): String

    fun changeReasonStock(availableQuantity: Int?): String

    fun changeReasonQuantity(): String

    fun changeReasonUnavailable(): String

    fun changeReasonRemoved(): String
}

object DefaultCartMessageProvider : CartMessageProvider {
    override fun lineErrorMessage(error: Throwable): String {
        val cartError = error as? CartOperationException ?: return GENERIC_ERROR
        return when (cartError.reason) {
            CartErrorReason.NETWORK_UNAVAILABLE -> NETWORK_ERROR
            CartErrorReason.TIMEOUT -> TIMEOUT_ERROR
            CartErrorReason.INSUFFICIENT_STOCK -> cartError.availableQuantity?.let { available ->
                "На складе доступно не более $available шт."
            } ?: INSUFFICIENT_STOCK_ERROR
            CartErrorReason.QUANTITY_LIMIT_EXCEEDED -> QUANTITY_LIMIT_ERROR
            CartErrorReason.VARIANT_UNAVAILABLE -> VARIANT_UNAVAILABLE_ERROR
            CartErrorReason.UNAUTHORIZED,
            CartErrorReason.FORBIDDEN -> UNAUTHORIZED_ERROR
            CartErrorReason.CHECKOUT_NOT_FOUND,
            CartErrorReason.SERVER_ERROR,
            CartErrorReason.RATE_LIMITED,
            CartErrorReason.GRAPHQL_ERROR,
            CartErrorReason.INVALID_RESPONSE -> GENERIC_ERROR
        }
    }

    override fun syncErrorMessage(error: Throwable): String {
        val cartError = error as? CartOperationException ?: return SYNC_ERROR
        return when (cartError.reason) {
            CartErrorReason.NETWORK_UNAVAILABLE -> NETWORK_ERROR
            CartErrorReason.TIMEOUT -> TIMEOUT_ERROR
            CartErrorReason.UNAUTHORIZED,
            CartErrorReason.FORBIDDEN -> UNAUTHORIZED_ERROR
            else -> SYNC_ERROR
        }
    }

    override fun clearCartErrorMessage(error: Throwable): String {
        val cartError = error as? CartOperationException ?: return CLEAR_CART_ERROR
        return when (cartError.reason) {
            CartErrorReason.NETWORK_UNAVAILABLE -> NETWORK_ERROR
            CartErrorReason.TIMEOUT -> TIMEOUT_ERROR
            CartErrorReason.UNAUTHORIZED,
            CartErrorReason.FORBIDDEN -> UNAUTHORIZED_ERROR
            else -> CLEAR_CART_ERROR
        }
    }

    override fun changeReasonPrice(): String = "Изменилась цена товара"

    override fun changeReasonStock(availableQuantity: Int?): String = if (availableQuantity != null) {
        "Доступно не более $availableQuantity шт."
    } else {
        "Изменился доступный остаток"
    }

    override fun changeReasonQuantity(): String = "Количество скорректировано магазином"

    override fun changeReasonUnavailable(): String = "Товар временно недоступен"

    override fun changeReasonRemoved(): String = "Позиция удалена из корзины"

    private const val NETWORK_ERROR = "Нет связи с магазином. Проверьте подключение и повторите."
    private const val TIMEOUT_ERROR = "Магазин не ответил вовремя. Повторите попытку."
    private const val INSUFFICIENT_STOCK_ERROR = "Недостаточно товара на складе. Количество сверено с магазином."
    private const val QUANTITY_LIMIT_ERROR = "Превышен допустимый лимит количества для этой позиции."
    private const val VARIANT_UNAVAILABLE_ERROR = "Этот вариант товара сейчас недоступен."
    private const val UNAUTHORIZED_ERROR = "Сессия покупателя истекла. Войдите снова."
    private const val GENERIC_ERROR = "Не удалось обновить корзину. Повторите попытку."
    private const val CLEAR_CART_ERROR = "Не удалось очистить корзину. Повторите попытку."
    private const val SYNC_ERROR = "Не удалось синхронизировать корзину с магазином."
}

fun createAndroidCartMessageProvider(context: Context): CartMessageProvider {
    val appContext = context.applicationContext
    return object : CartMessageProvider {
        override fun lineErrorMessage(error: Throwable): String {
            val cartError = error as? CartOperationException
                ?: return appContext.getString(R.string.basket_error_generic)
            return when (cartError.reason) {
                CartErrorReason.NETWORK_UNAVAILABLE -> appContext.getString(R.string.basket_error_network)
                CartErrorReason.TIMEOUT -> appContext.getString(R.string.basket_error_timeout)
                CartErrorReason.INSUFFICIENT_STOCK -> cartError.availableQuantity?.let { available ->
                    appContext.getString(R.string.basket_error_insufficient_stock_limit, available)
                } ?: appContext.getString(R.string.basket_error_insufficient_stock)
                CartErrorReason.QUANTITY_LIMIT_EXCEEDED -> appContext.getString(R.string.basket_error_quantity_limit)
                CartErrorReason.VARIANT_UNAVAILABLE -> appContext.getString(R.string.basket_error_variant_unavailable)
                CartErrorReason.UNAUTHORIZED,
                CartErrorReason.FORBIDDEN -> appContext.getString(R.string.basket_error_unauthorized)
                CartErrorReason.CHECKOUT_NOT_FOUND,
                CartErrorReason.SERVER_ERROR,
                CartErrorReason.RATE_LIMITED,
                CartErrorReason.GRAPHQL_ERROR,
                CartErrorReason.INVALID_RESPONSE -> appContext.getString(R.string.basket_error_generic)
            }
        }

        override fun syncErrorMessage(error: Throwable): String {
            val cartError = error as? CartOperationException
                ?: return appContext.getString(R.string.basket_error_sync)
            return when (cartError.reason) {
                CartErrorReason.NETWORK_UNAVAILABLE -> appContext.getString(R.string.basket_error_network)
                CartErrorReason.TIMEOUT -> appContext.getString(R.string.basket_error_timeout)
                CartErrorReason.UNAUTHORIZED,
                CartErrorReason.FORBIDDEN -> appContext.getString(R.string.basket_error_unauthorized)
                else -> appContext.getString(R.string.basket_error_sync)
            }
        }

        override fun clearCartErrorMessage(error: Throwable): String {
            val cartError = error as? CartOperationException
                ?: return appContext.getString(R.string.basket_error_clear_cart)
            return when (cartError.reason) {
                CartErrorReason.NETWORK_UNAVAILABLE -> appContext.getString(R.string.basket_error_network)
                CartErrorReason.TIMEOUT -> appContext.getString(R.string.basket_error_timeout)
                CartErrorReason.UNAUTHORIZED,
                CartErrorReason.FORBIDDEN -> appContext.getString(R.string.basket_error_unauthorized)
                else -> appContext.getString(R.string.basket_error_clear_cart)
            }
        }

        override fun changeReasonPrice(): String = appContext.getString(R.string.basket_change_reason_price)

        override fun changeReasonStock(availableQuantity: Int?): String = if (availableQuantity != null) {
            appContext.getString(R.string.basket_change_reason_stock_limit, availableQuantity)
        } else {
            appContext.getString(R.string.basket_change_reason_stock)
        }

        override fun changeReasonQuantity(): String = appContext.getString(R.string.basket_change_reason_quantity)

        override fun changeReasonUnavailable(): String = appContext.getString(R.string.basket_change_reason_unavailable)

        override fun changeReasonRemoved(): String = appContext.getString(R.string.basket_change_reason_removed)
    }
}
