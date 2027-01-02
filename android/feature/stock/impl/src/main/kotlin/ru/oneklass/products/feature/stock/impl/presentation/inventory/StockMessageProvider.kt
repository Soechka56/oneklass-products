package ru.oneklass.products.feature.stock.impl.presentation.inventory

import android.content.Context
import ru.oneklass.products.feature.stock.api.domain.model.StockBatchSource
import ru.oneklass.products.feature.stock.impl.R

internal interface StockMessageProvider {
    fun filterInStockLabel(): String

    fun filterOutOfStockLabel(): String

    fun filterUnknownLabel(): String

    fun accessDeniedReason(): String

    fun networkStaleReason(): String

    fun batchesUnsupportedReason(): String
}

internal object DefaultStockMessageProvider : StockMessageProvider {
    override fun filterInStockLabel(): String = "В наличии"

    override fun filterOutOfStockLabel(): String = "Нет в наличии"

    override fun filterUnknownLabel(): String = "Нет данных"

    override fun accessDeniedReason(): String = "Права сотрудника для просмотра остатков не подтверждены."

    override fun networkStaleReason(): String = "Не удалось обновить остатки. Показан последний снимок точки."

    override fun batchesUnsupportedReason(): String = StockBatchSource.SALEOR_UNSUPPORTED_REASON
}

internal fun createAndroidStockMessageProvider(context: Context): StockMessageProvider {
    val appContext = context.applicationContext
    return object : StockMessageProvider {
        override fun filterInStockLabel(): String = appContext.getString(R.string.inventory_filter_in_stock)

        override fun filterOutOfStockLabel(): String = appContext.getString(R.string.inventory_filter_out_of_stock)

        override fun filterUnknownLabel(): String = appContext.getString(R.string.inventory_filter_unknown)

        override fun accessDeniedReason(): String = appContext.getString(R.string.inventory_access_denied_reason)

        override fun networkStaleReason(): String = appContext.getString(R.string.inventory_network_stale_reason)

        override fun batchesUnsupportedReason(): String =
            appContext.getString(R.string.inventory_batches_saleor_unsupported_reason)
    }
}
