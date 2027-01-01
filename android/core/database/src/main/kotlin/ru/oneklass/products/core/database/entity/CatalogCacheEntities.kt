package ru.oneklass.products.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import ru.oneklass.products.core.database.model.CachedCatalogProduct
import ru.oneklass.products.core.database.model.CachedCatalogVariant
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money

@Entity(
    tableName = "catalog_scope_meta",
    indices = [
        Index(value = ["account_key"])
    ]
)
internal data class CatalogScopeMetaEntity(
    @PrimaryKey
    @ColumnInfo(name = "scope_key")
    val scopeKey: String,
    @ColumnInfo(name = "account_key")
    val accountKey: String,
    @ColumnInfo(name = "store_id")
    val storeId: String?,
    @ColumnInfo(name = "channel_slug")
    val channelSlug: String,
    @ColumnInfo(name = "query")
    val query: String,
    @ColumnInfo(name = "sort_key")
    val sortKey: String,
    @ColumnInfo(name = "total_count")
    val totalCount: Int?,
    @ColumnInfo(name = "last_cursor")
    val lastCursor: String?,
    @ColumnInfo(name = "has_next_page")
    val hasNextPage: Boolean,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "catalog_products",
    primaryKeys = ["scope_key", "product_id"],
    foreignKeys = [
        ForeignKey(
            entity = CatalogScopeMetaEntity::class,
            parentColumns = ["scope_key"],
            childColumns = ["scope_key"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
internal data class CatalogProductEntity(
    @ColumnInfo(name = "scope_key")
    val scopeKey: String,
    @ColumnInfo(name = "product_id")
    val productId: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "is_available")
    val isAvailable: Boolean?,
    @ColumnInfo(name = "thumbnail_url")
    val thumbnailUrl: String?,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "catalog_variants",
    primaryKeys = ["scope_key", "variant_id"],
    foreignKeys = [
        ForeignKey(
            entity = CatalogProductEntity::class,
            parentColumns = ["scope_key", "product_id"],
            childColumns = ["scope_key", "product_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["scope_key", "product_id"])
    ]
)
internal data class CatalogVariantEntity(
    @ColumnInfo(name = "scope_key")
    val scopeKey: String,
    @ColumnInfo(name = "variant_id")
    val variantId: String,
    @ColumnInfo(name = "product_id")
    val productId: String,
    @ColumnInfo(name = "variant_name")
    val variantName: String,
    @ColumnInfo(name = "quantity_available")
    val quantityAvailable: Int?,
    @ColumnInfo(name = "price_minor_units")
    val priceMinorUnits: Long?,
    @ColumnInfo(name = "price_currency_code")
    val priceCurrencyCode: String?,
    @ColumnInfo(name = "price_scale")
    val priceScale: Int?,
    @ColumnInfo(name = "position_in_product")
    val positionInProduct: Int
) {
    init {
        val hasAllPriceFields = priceMinorUnits != null && priceCurrencyCode != null && priceScale != null
        val hasNoPriceFields = priceMinorUnits == null && priceCurrencyCode == null && priceScale == null
        require(hasAllPriceFields || hasNoPriceFields) {
            "CatalogVariantEntity($variantId) must have all price fields non-null or all null"
        }
        if (priceMinorUnits != null && priceCurrencyCode != null && priceScale != null) {
            Money(minorUnits = priceMinorUnits, currency = CurrencyCode(priceCurrencyCode), scale = priceScale)
        }
        require(positionInProduct >= 0) {
            "CatalogVariantEntity($variantId).positionInProduct must be non-negative: $positionInProduct"
        }
    }
}

@Entity(
    tableName = "catalog_page_entries",
    primaryKeys = ["scope_key", "page_index", "position_in_page"],
    foreignKeys = [
        ForeignKey(
            entity = CatalogProductEntity::class,
            parentColumns = ["scope_key", "product_id"],
            childColumns = ["scope_key", "product_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["scope_key", "product_id"])
    ]
)
internal data class CatalogPageEntryEntity(
    @ColumnInfo(name = "scope_key")
    val scopeKey: String,
    @ColumnInfo(name = "page_index")
    val pageIndex: Int,
    @ColumnInfo(name = "position_in_page")
    val positionInPage: Int,
    @ColumnInfo(name = "product_id")
    val productId: String,
    @ColumnInfo(name = "page_cursor")
    val pageCursor: String?,
    @ColumnInfo(name = "next_cursor")
    val nextCursor: String?,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long
)

internal fun CachedCatalogProduct.toEntity(scopeKey: String, updatedAtEpochMs: Long): CatalogProductEntity =
    CatalogProductEntity(
        scopeKey = scopeKey,
        productId = productId,
        name = name,
        isAvailable = isAvailable,
        thumbnailUrl = thumbnailUrl,
        updatedAtEpochMs = updatedAtEpochMs
    )

internal fun CachedCatalogVariant.toEntity(
    scopeKey: String,
    productId: String,
    positionInProduct: Int
): CatalogVariantEntity = CatalogVariantEntity(
    scopeKey = scopeKey,
    variantId = variantId,
    productId = productId,
    variantName = name,
    quantityAvailable = quantityAvailable,
    priceMinorUnits = price?.minorUnits,
    priceCurrencyCode = price?.currency?.code,
    priceScale = price?.scale,
    positionInProduct = positionInProduct
)

internal fun CatalogVariantEntity.toDomain(): CachedCatalogVariant {
    val price = if (priceMinorUnits != null && priceCurrencyCode != null && priceScale != null) {
        Money(
            minorUnits = priceMinorUnits,
            currency = CurrencyCode(priceCurrencyCode),
            scale = priceScale
        )
    } else {
        null
    }
    return CachedCatalogVariant(
        variantId = variantId,
        name = variantName,
        price = price,
        quantityAvailable = quantityAvailable
    )
}

internal fun CatalogProductEntity.toDomain(variants: List<CachedCatalogVariant>): CachedCatalogProduct =
    CachedCatalogProduct(
        productId = productId,
        name = name,
        isAvailable = isAvailable,
        thumbnailUrl = thumbnailUrl,
        variants = variants
    )
