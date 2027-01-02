package ru.oneklass.products.feature.stock.api.domain.model

import java.io.IOException
import ru.oneklass.products.core.model.StoreId

/** Складское количество, строго различающее подтверждённый ноль ([Exact]) и отсутствие данных ([Unknown]). */
sealed interface StockAmount {
    /** Подтверждённое сервером неотрицательное количество. */
    data class Exact(val value: Int) : StockAmount {
        init {
            require(value >= 0) { "StockAmount.Exact must be non-negative: $value" }
        }
    }

    /** Значение не передано сервером и не подменяется нулём. */
    data object Unknown : StockAmount
}

/** Источник партий и сроков годности для складской позиции. */
sealed interface StockBatchSource {
    /** Сервер Saleor не предоставляет партии и сроки годности в модели `Stock`. */
    data class Unsupported(val reason: String) : StockBatchSource {
        init {
            require(reason.isNotBlank()) { "Unsupported reason must not be blank" }
        }
    }

    companion object {
        const val SALEOR_UNSUPPORTED_REASON: String =
            "Saleor GraphQL API не предоставляет партионный учёт и сроки годности."
    }
}

/** Сведения о складе Saleor, возвращённые в рамках канального доступа сотрудника. */
data class StockWarehouseInfo(val warehouseId: String, val name: String, val slug: String? = null) {
    init {
        require(warehouseId.isNotBlank()) { "warehouseId must not be blank" }
        require(name.isNotBlank()) { "Warehouse name must not be blank" }
    }
}

/** Складская позиция варианта товара без выдуманных партий и сроков годности. */
data class StockPosition(
    val stockId: String,
    val variantId: String,
    val productId: String,
    val productName: String,
    val variantName: String? = null,
    val sku: String? = null,
    val thumbnailUrl: String? = null,
    val warehouse: StockWarehouseInfo? = null,
    val onHand: StockAmount = StockAmount.Unknown,
    val allocated: StockAmount = StockAmount.Unknown,
    val reserved: StockAmount = StockAmount.Unknown,
    val totalReserved: StockAmount = StockAmount.Unknown,
    val available: StockAmount = StockAmount.Unknown,
    val channelQuantityAvailable: StockAmount? = null,
    val isChannelQuantityCapped: Boolean = false,
    val batchSource: StockBatchSource = StockBatchSource.Unsupported(StockBatchSource.SALEOR_UNSUPPORTED_REASON)
) {
    init {
        require(stockId.isNotBlank()) { "stockId must not be blank" }
        require(variantId.isNotBlank()) { "variantId must not be blank" }
        require(productId.isNotBlank()) { "productId must not be blank" }
        require(productName.isNotBlank()) { "productName must not be blank" }
    }
}

/** Страница складских остатков с явным флагом отсутствия серверной изоляции по складу. */
data class StockInventoryPage(
    val storeId: StoreId,
    val items: List<StockPosition>,
    val warehouses: List<StockWarehouseInfo> = emptyList(),
    val nextCursor: String?,
    val hasNextPage: Boolean,
    val totalCount: Int? = null,
    val isServerWarehouseIsolationEnforced: Boolean = false
) {
    init {
        require(totalCount == null || totalCount >= 0) { "totalCount must be non-negative" }
        require(!hasNextPage || !nextCursor.isNullOrBlank()) {
            "nextCursor is required when hasNextPage is true"
        }
    }
}

/** Отказ доступа к складским остаткам (роль, неразрешённая точка или серверный `PermissionDenied`). */
class StockAccessDeniedException(message: String, val errorCode: String? = null) : SecurityException(message)

/** Временная сетевая ошибка чтения складских остатков. */
class StockNetworkException(message: String, val statusCode: Int? = null, val retryAfterSeconds: Long? = null) :
    IOException(message)

/** Ошибка недоступности позиции или некорректного ответа внешнего сервера. */
class StockUnavailableException(message: String, val errorCode: String? = null, cause: Throwable? = null) :
    IllegalStateException(message, cause)
