package ru.oneklass.products.core.database.dao

import ru.oneklass.products.core.database.entity.CatalogPageEntryEntity
import ru.oneklass.products.core.database.entity.CatalogProductEntity
import ru.oneklass.products.core.database.entity.CatalogScopeMetaEntity
import ru.oneklass.products.core.database.entity.CatalogVariantEntity
import ru.oneklass.products.core.database.store.InMemoryCatalogState

internal class InMemoryCatalogCacheDao(private val state: InMemoryCatalogState) : CatalogCacheDao {
    override suspend fun readMeta(scopeKey: String): CatalogScopeMetaEntity? = state.metas[scopeKey]

    override suspend fun readProducts(scopeKey: String): List<CatalogProductEntity> =
        state.products.values.filter { it.scopeKey == scopeKey }

    override suspend fun readVariants(scopeKey: String): List<CatalogVariantEntity> = state.variants.values
        .filter { it.scopeKey == scopeKey }
        .sortedWith(compareBy<CatalogVariantEntity> { it.productId }.thenBy { it.positionInProduct })

    override suspend fun readPageEntries(scopeKey: String): List<CatalogPageEntryEntity> = state.pageEntries.values
        .filter { it.scopeKey == scopeKey }
        .sortedWith(compareBy<CatalogPageEntryEntity> { it.pageIndex }.thenBy { it.positionInPage })

    override suspend fun upsertScopeMeta(meta: CatalogScopeMetaEntity) {
        state.metas[meta.scopeKey] = meta
    }

    override suspend fun upsertProducts(products: List<CatalogProductEntity>) {
        for (product in products) {
            check(product.scopeKey in state.metas) {
                "FK violation: missing catalog_scope_meta for ${product.scopeKey}"
            }
            state.products[product.scopeKey to product.productId] = product
        }
    }

    override suspend fun upsertVariants(variants: List<CatalogVariantEntity>) {
        state.failOnUpsertVariants?.invoke()?.let { throw it }
        for (variant in variants) {
            check((variant.scopeKey to variant.productId) in state.products) {
                "FK violation: missing catalog_products for (${variant.scopeKey}, ${variant.productId})"
            }
            state.variants[variant.scopeKey to variant.variantId] = variant
        }
    }

    override suspend fun upsertPageEntries(entries: List<CatalogPageEntryEntity>) {
        state.failOnUpsertPageEntries?.invoke()?.let { throw it }
        for (entry in entries) {
            check((entry.scopeKey to entry.productId) in state.products) {
                "FK violation: missing catalog_products for (${entry.scopeKey}, ${entry.productId})"
            }
            state.pageEntries[Triple(entry.scopeKey, entry.pageIndex, entry.positionInPage)] = entry
        }
    }

    override suspend fun deletePageEntriesForPage(scopeKey: String, pageIndex: Int) {
        state.pageEntries.keys.removeAll { it.first == scopeKey && it.second == pageIndex }
    }

    override suspend fun deleteVariantsForProducts(scopeKey: String, productIds: List<String>) {
        val ids = productIds.toSet()
        state.variants.values.removeAll { it.scopeKey == scopeKey && it.productId in ids }
    }

    override suspend fun deleteOrphanProducts(scopeKey: String) {
        val referencedIds = state.pageEntries.values
            .filter { it.scopeKey == scopeKey }
            .mapTo(HashSet()) { it.productId }
        val orphans = state.products.values
            .filter { it.scopeKey == scopeKey && it.productId !in referencedIds }
            .map { it.productId }
        orphans.forEach { state.cascadeDeleteProduct(scopeKey, it) }
    }

    override suspend fun deleteScope(scopeKey: String) {
        state.cascadeDeleteScope(scopeKey)
    }

    override suspend fun deleteAccount(accountKey: String) {
        val matchingScopes = state.metas.values
            .filter { it.accountKey == accountKey }
            .map { it.scopeKey }
        matchingScopes.forEach { state.cascadeDeleteScope(it) }
    }

    override suspend fun deleteAll() {
        state.metas.clear()
        state.products.clear()
        state.variants.clear()
        state.pageEntries.clear()
    }
}
