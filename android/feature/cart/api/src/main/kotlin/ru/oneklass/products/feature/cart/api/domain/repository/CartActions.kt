package ru.oneklass.products.feature.cart.api.domain.repository

/** Абсолютное количество одного варианта товара. Ноль означает удаление из корзины. */
data class CartQuantity(val variantId: String, val quantity: Int) {
    init {
        require(variantId.isNotBlank()) { "Variant ID must not be blank" }
        require(quantity >= 0) { "Quantity must be non-negative" }
    }
}

/** Запись в корзину текущего покупателя и точки. Реализация проверяет сессию до и после записи. */
fun interface CartActions {
    /** Устанавливает [target] и возвращает подтверждённое магазином количество того же варианта. */
    suspend fun setQuantity(target: CartQuantity): Result<CartQuantity>
}
