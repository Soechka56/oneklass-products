package ru.oneklass.products.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import ru.oneklass.products.core.database.entity.CatalogPageEntryEntity
import ru.oneklass.products.core.database.entity.CatalogProductEntity
import ru.oneklass.products.core.database.entity.CatalogScopeMetaEntity
import ru.oneklass.products.core.database.entity.CatalogVariantEntity

@Dao
internal interface CatalogCacheDao {
    @Query("SELECT * FROM catalog_scope_meta WHERE scope_key = :scopeKey")
    suspend fun readMeta(scopeKey: String): CatalogScopeMetaEntity?

    @Query("SELECT * FROM catalog_products WHERE scope_key = :scopeKey")
    suspend fun readProducts(scopeKey: String): List<CatalogProductEntity>

    @Query(
        "SELECT * FROM catalog_variants " +
            "WHERE scope_key = :scopeKey " +
            "ORDER BY product_id ASC, position_in_product ASC"
    )
    suspend fun readVariants(scopeKey: String): List<CatalogVariantEntity>

    @Query(
        "SELECT * FROM catalog_page_entries " +
            "WHERE scope_key = :scopeKey " +
            "ORDER BY page_index ASC, position_in_page ASC"
    )
    suspend fun readPageEntries(scopeKey: String): List<CatalogPageEntryEntity>

    @Upsert
    suspend fun upsertScopeMeta(meta: CatalogScopeMetaEntity)

    @Upsert
    suspend fun upsertProducts(products: List<CatalogProductEntity>)

    @Upsert
    suspend fun upsertVariants(variants: List<CatalogVariantEntity>)

    @Upsert
    suspend fun upsertPageEntries(entries: List<CatalogPageEntryEntity>)

    @Query("DELETE FROM catalog_page_entries WHERE scope_key = :scopeKey AND page_index = :pageIndex")
    suspend fun deletePageEntriesForPage(scopeKey: String, pageIndex: Int)

    @Query("DELETE FROM catalog_variants WHERE scope_key = :scopeKey AND product_id IN (:productIds)")
    suspend fun deleteVariantsForProducts(scopeKey: String, productIds: List<String>)

    @Query(
        "DELETE FROM catalog_products " +
            "WHERE scope_key = :scopeKey " +
            "AND product_id NOT IN (" +
            "SELECT product_id FROM catalog_page_entries WHERE scope_key = :scopeKey" +
            ")"
    )
    suspend fun deleteOrphanProducts(scopeKey: String)

    @Query("DELETE FROM catalog_scope_meta WHERE scope_key = :scopeKey")
    suspend fun deleteScope(scopeKey: String)

    @Query("DELETE FROM catalog_scope_meta WHERE account_key = :accountKey")
    suspend fun deleteAccount(accountKey: String)

    @Query("DELETE FROM catalog_scope_meta")
    suspend fun deleteAll()
}
