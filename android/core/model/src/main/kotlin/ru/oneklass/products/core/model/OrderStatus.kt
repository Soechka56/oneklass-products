package ru.oneklass.products.core.model

import java.util.Locale

/**
 * Каноничное доменное состояние заказа.
 * Неизвестные внешние значения представлены через [Unknown] с безопасным отказом от действий.
 */
sealed interface OrderStatus {
    /** Признак известного приложению доменного статуса. */
    val isKnown: Boolean
        get() = this !is Unknown

    /** Разрешена ли выдача самовывоза сотрудником; допускается только в [Ready]. */
    val allowsPickupIssue: Boolean
        get() = this == Ready

    /** Разрешён ли показ одноразового кода самовывоза покупателю; допускается только в [Ready]. */
    val allowsPickupCodeDisplay: Boolean
        get() = this == Ready

    /** Требуется ли ответ покупателя по недобору перед завершением сборки. */
    val requiresCustomerReview: Boolean
        get() = this == NeedsReview

    /** Является ли состояние конечным для жизненного цикла заказа. */
    val isTerminal: Boolean
        get() = this == Issued || this == Delivered || this == Cancelled

    /**
     * Допускает ли заказ применение события от партнёра доставки.
     * Поздние события не откатывают [Delivered] и игнорируются для [Unknown] и прочих этапов.
     */
    val acceptsDeliveryStatusUpdate: Boolean
        get() = this == Ready || this == InDelivery

    /** Заказ оформлен покупателем и ожидает взятия в сборку. */
    data object Placed : OrderStatus

    /** Сотрудник собирает заказ в магазине. */
    data object Picking : OrderStatus

    /** Зафиксирован недобор; ожидается решение покупателя. */
    data object NeedsReview : OrderStatus

    /** Заказ собран и готов к выдаче самовывозом либо передаче партнёру доставки. */
    data object Ready : OrderStatus

    /** Самовывоз подтверждён по коду, заказ выдан покупателю. */
    data object Issued : OrderStatus

    /** Партнёр доставки подтвердил забор заказа из магазина. */
    data object InDelivery : OrderStatus

    /** Партнёр доставки подтвердил вручение заказа покупателю. */
    data object Delivered : OrderStatus

    /** Заказ отменён, резерв освобождён. */
    data object Cancelled : OrderStatus

    /**
     * Неизвестный статус от внешнего источника.
     * Сохраняет исходное обрезанное значение [rawValue] для диагностики без падения клиента.
     */
    data class Unknown(val rawValue: String) : OrderStatus

    companion object {
        /** Все восемь известных доменных состояний заказа. */
        val knownStatuses: List<OrderStatus> by lazy {
            listOf(
                Placed,
                Picking,
                NeedsReview,
                Ready,
                Issued,
                InDelivery,
                Delivered,
                Cancelled
            )
        }

        /**
         * Безопасно разбирает каноничный код статуса без учёта регистра и крайних пробелов.
         * Неизвестные, пустые и `null` значения преобразуются в [Unknown] без исключений.
         */
        fun fromCanonicalCode(raw: String?): OrderStatus {
            val normalized = raw?.trim().orEmpty()
            return when (normalized.uppercase(Locale.ROOT)) {
                "PLACED" -> Placed
                "PICKING" -> Picking
                "NEEDS_REVIEW" -> NeedsReview
                "READY" -> Ready
                "ISSUED" -> Issued
                "IN_DELIVERY" -> InDelivery
                "DELIVERED" -> Delivered
                "CANCELLED" -> Cancelled
                else -> Unknown(normalized)
            }
        }
    }
}
