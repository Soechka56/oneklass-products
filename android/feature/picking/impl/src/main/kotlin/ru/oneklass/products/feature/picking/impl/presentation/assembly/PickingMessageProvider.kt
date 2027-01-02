package ru.oneklass.products.feature.picking.impl.presentation.assembly

import android.content.Context
import ru.oneklass.products.feature.picking.impl.R

interface PickingMessageProvider {
    fun claimUnsupportedReason(): String

    fun scanUnsupportedReason(): String

    fun shortageUnsupportedReason(): String

    fun finishUnsupportedReason(): String

    fun pickupCodeUnsupportedReason(): String

    fun partnerHandoverUnsupportedReason(): String

    fun fulfillNoAllocationReason(): String = DefaultPickingMessageProvider.fulfillNoAllocationReason()

    fun fulfillNothingLeftReason(): String = DefaultPickingMessageProvider.fulfillNothingLeftReason()

    fun fulfillSuccessMessage(): String = DefaultPickingMessageProvider.fulfillSuccessMessage()

    fun approveSuccessMessage(): String = DefaultPickingMessageProvider.approveSuccessMessage()

    fun cancelSuccessMessage(): String = DefaultPickingMessageProvider.cancelSuccessMessage()

    fun trackingUpdatedSuccessMessage(): String = DefaultPickingMessageProvider.trackingUpdatedSuccessMessage()

    fun trackingBlankErrorReason(): String = DefaultPickingMessageProvider.trackingBlankErrorReason()

    fun mutationFailedReason(): String = DefaultPickingMessageProvider.mutationFailedReason()
}

object DefaultPickingMessageProvider : PickingMessageProvider {
    override fun claimUnsupportedReason(): String =
        "Атомарный захват задания сборщиком не поддерживается сервером Saleor."

    override fun scanUnsupportedReason(): String =
        "Поштучное сканирование упаковок и проверка партий не поддерживаются сервером Saleor."

    override fun shortageUnsupportedReason(): String =
        "Серверный сценарий недобора и согласования с покупателем не поддерживается сервером Saleor."

    override fun finishUnsupportedReason(): String =
        "Завершение сборки заблокировано: сервер не поддерживает захват задания и поштучную сверку."

    override fun pickupCodeUnsupportedReason(): String =
        "Проверка одноразового шестизначного кода самовывоза не поддерживается сервером Saleor."

    override fun partnerHandoverUnsupportedReason(): String =
        "Серверная интеграция с B2B-партнёром доставки не подключена; доступен только трек-номер отгрузки."

    override fun fulfillNoAllocationReason(): String = "Нет подтверждённой складской аллокации для серверной отгрузки."

    override fun fulfillNothingLeftReason(): String = "Все позиции заказа уже отгружены на сервере."

    override fun fulfillSuccessMessage(): String = "Отгрузка подтверждена сервером Saleor."

    override fun approveSuccessMessage(): String = "Отгрузка одобрена сервером Saleor."

    override fun cancelSuccessMessage(): String = "Отгрузка отменена сервером Saleor."

    override fun trackingUpdatedSuccessMessage(): String = "Трек-номер сохранён на сервере Saleor."

    override fun trackingBlankErrorReason(): String = "Укажите непустой трек-номер перед сохранением."

    override fun mutationFailedReason(): String = "Сервер Saleor отклонил операцию. Повторите попытку позже."
}

internal fun createAndroidPickingMessageProvider(context: Context): PickingMessageProvider {
    val appContext = context.applicationContext
    return object : PickingMessageProvider {
        override fun claimUnsupportedReason(): String =
            appContext.getString(R.string.assembly_blocked_claim_unsupported)

        override fun scanUnsupportedReason(): String = appContext.getString(R.string.assembly_blocked_scan_unsupported)

        override fun shortageUnsupportedReason(): String =
            appContext.getString(R.string.assembly_blocked_shortage_unsupported)

        override fun finishUnsupportedReason(): String =
            appContext.getString(R.string.assembly_blocked_finish_unsupported)

        override fun pickupCodeUnsupportedReason(): String =
            appContext.getString(R.string.assembly_blocked_pickup_code_unsupported)

        override fun partnerHandoverUnsupportedReason(): String =
            appContext.getString(R.string.assembly_blocked_partner_handover_unsupported)

        override fun fulfillNoAllocationReason(): String =
            appContext.getString(R.string.assembly_server_fulfill_no_allocation)

        override fun fulfillNothingLeftReason(): String =
            appContext.getString(R.string.assembly_server_fulfill_nothing_left)

        override fun fulfillSuccessMessage(): String = appContext.getString(R.string.assembly_server_fulfill_success)

        override fun approveSuccessMessage(): String = appContext.getString(R.string.assembly_server_approve_success)

        override fun cancelSuccessMessage(): String = appContext.getString(R.string.assembly_server_cancel_success)

        override fun trackingUpdatedSuccessMessage(): String =
            appContext.getString(R.string.assembly_server_tracking_success)

        override fun trackingBlankErrorReason(): String =
            appContext.getString(R.string.assembly_server_tracking_blank_error)

        override fun mutationFailedReason(): String = appContext.getString(R.string.assembly_server_mutation_failed)
    }
}
