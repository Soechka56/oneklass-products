package ru.oneklass.products.feature.orders.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails

/** Решение покупателя при недоборе на сборке заказа (P2). */
enum class OrderShortageDecision {
    ACCEPT,
    CANCEL
}

/**
 * Отправляет решение покупателя по недобору (принять пересчитанный состав или отменить заказ).
 * Не имитирует локальный успех при отсутствии поддержки операции на сервере.
 */
interface RespondToOrderShortageUseCase {
    /**
     * Применяет [decision] к заказу [orderId] от имени текущего покупателя [origin].
     * При передаче [currentDetails] проверяет владение, правило пустого состава P2 и возможности сервера.
     */
    suspend operator fun invoke(
        origin: AccessScope,
        orderId: String,
        decision: OrderShortageDecision,
        currentDetails: CustomerOrderDetails? = null
    ): Result<CustomerOrderDetails>
}
