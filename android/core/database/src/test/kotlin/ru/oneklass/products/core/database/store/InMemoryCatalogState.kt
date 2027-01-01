package ru.oneklass.products.core.database.store

import ru.oneklass.products.core.database.entity.CatalogPageEntryEntity
import ru.oneklass.products.core.database.entity.CatalogProductEntity
import ru.oneklass.products.core.database.entity.CatalogScopeMetaEntity
import ru.oneklass.products.core.database.entity.CatalogVariantEntity

internal class InMemoryCatalogState : CatalogCacheTransactionRunner {
    val metas: MutableMap<String, CatalogScopeMetaEntity> = linkedMapOf()
    val products: MutableMap<Pair<String, String>, CatalogProductEntity> = linkedMapOf()
    val variants: MutableMap<Pair<String, String>, CatalogVariantEntity> = linkedMapOf()
    val pageEntries: MutableMap<Triple<String, Int, Int>, CatalogPageEntryEntity> = linkedMapOf()

    var failOnUpsertVariants: (() -> Throwable?)? = null
    var failOnUpsertPageEntries: (() -> Throwable?)? = null

    override suspend fun <T> runInTransaction(block: suspend () -> T): T {
        val metasBackup = LinkedHashMap(metas)
        val productsBackup = LinkedHashMap(products)
        val variantsBackup = LinkedHashMap(variants)
        val pageEntriesBackup = LinkedHashMap(pageEntries)
        return try {
            block()
        } catch (error: Throwable) {
            metas.clear()
            metas.putAll(metasBackup)
            products.clear()
            products.putAll(productsBackup)
            variants.clear()
            variants.putAll(variantsBackup)
            pageEntries.clear()
            pageEntries.putAll(pageEntriesBackup)
            throw error
        }
    }

    fun cascadeDeleteScope(scopeKey: String) {
        metas.remove(scopeKey)
        products.keys.removeAll { it.first == scopeKey }
        variants.keys.removeAll { it.first == scopeKey }
        pageEntries.keys.removeAll { it.first == scopeKey }
    }

    fun cascadeDeleteProduct(scopeKey: String, productId: String) {
        products.remove(scopeKey to productId)
        variants.values.removeAll { it.scopeKey == scopeKey && it.productId == productId }
        pageEntries.values.removeAll { it.scopeKey == scopeKey && it.productId == productId }
    }
}
