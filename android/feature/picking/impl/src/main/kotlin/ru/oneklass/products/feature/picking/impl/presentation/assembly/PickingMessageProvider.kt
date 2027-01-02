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
    }
}
