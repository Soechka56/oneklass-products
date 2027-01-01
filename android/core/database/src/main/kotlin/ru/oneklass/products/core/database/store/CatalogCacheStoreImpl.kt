package ru.oneklass.products.core.database.store

import ru.oneklass.products.core.database.dao.CatalogCacheDao
import ru.oneklass.products.core.database.entity.CatalogPageEntryEntity
import ru.oneklass.products.core.database.entity.CatalogScopeMetaEntity
import ru.oneklass.products.core.database.entity.toDomain
import ru.oneklass.products.core.database.entity.toEntity
import ru.oneklass.products.core.database.model.CachedCatalogPage
import ru.oneklass.products.core.database.model.CachedCatalogProduct
import ru.oneklass.products.core.database.model.CachedCatalogSnapshot
import ru.oneklass.products.core.database.model.CatalogCacheAccount
import ru.oneklass.products.core.database.model.CatalogCacheKeyEncoder
import ru.oneklass.products.core.database.model.CatalogCacheScope

internal interface CatalogCacheTransactionRunner {
    suspend fun <T> runInTransaction(block: suspend () -> T): T
}

internal class CatalogCacheStoreImpl(
    private val dao: CatalogCacheDao,
    private val transactionRunner: CatalogCacheTransactionRunner
) : CatalogCacheStore {
    override suspend fun replaceFirstPage(scope: CatalogCacheScope, page: CachedCatalogPage) {
        require(page.pageIndex == FIRST_PAGE_INDEX) {
            "replaceFirstPage requires pageIndex == $FIRST_PAGE_INDEX, got ${page.pageIndex}"
        }
        val scopeKey = CatalogCacheKeyEncoder.encodeScope(scope)
        val meta = buildMeta(scope = scope, scopeKey = scopeKey, page = page, existingMeta = null, isLatestPage = true)
        transactionRunner.runInTransaction {
            dao.deleteScope(scopeKey)
            dao.upsertScopeMeta(meta)
            writePageContent(scopeKey = scopeKey, page = page, removePreviousVariants = false)
        }
    }

    override suspend fun upsertPage(scope: CatalogCacheScope, page: CachedCatalogPage) {
        val scopeKey = CatalogCacheKeyEncoder.encodeScope(scope)
        transactionRunner.runInTransaction {
            val existingMeta = dao.readMeta(scopeKey)
            val existingMaxPageIndex = dao.readPageEntries(scopeKey).lastOrNull()?.pageIndex
            val isLatestPage = existingMaxPageIndex == null || page.pageIndex >= existingMaxPageIndex
            val meta = buildMeta(
                scope = scope,
                scopeKey = scopeKey,
                page = page,
                existingMeta = existingMeta,
                isLatestPage = isLatestPage
            )
            // Сначала обновляем метаданные через @Upsert (без DELETE), чтобы сохранить FK и остальные страницы.
            dao.upsertScopeMeta(meta)
            dao.deletePageEntriesForPage(scopeKey = scopeKey, pageIndex = page.pageIndex)
            writePageContent(scopeKey = scopeKey, page = page, removePreviousVariants = true)
            dao.deleteOrphanProducts(scopeKey)
        }
    }

    override suspend fun readSnapshot(scope: CatalogCacheScope): CachedCatalogSnapshot? {
        val scopeKey = CatalogCacheKeyEncoder.encodeScope(scope)
        return transactionRunner.runInTransaction {
            val meta = dao.readMeta(scopeKey) ?: return@runInTransaction null
            val variantsByProduct = dao.readVariants(scopeKey)
                .groupBy(keySelector = { it.productId }, valueTransform = { it.toDomain() })
            val productsById = dao.readProducts(scopeKey).associate { entity ->
                entity.productId to entity.toDomain(variantsByProduct[entity.productId].orEmpty())
            }
            val entries = dao.readPageEntries(scopeKey)
            val pages = buildPages(entries = entries, productsById = productsById, meta = meta)
            CachedCatalogSnapshot(
                scope = scope,
                pages = pages,
                nextCursor = meta.lastCursor,
                hasNextPage = meta.hasNextPage,
                totalCount = meta.totalCount,
                updatedAtEpochMs = meta.updatedAtEpochMs
            )
        }
    }

    override suspend fun clearAccount(account: CatalogCacheAccount) {
        val accountKey = CatalogCacheKeyEncoder.encodeAccount(account)
        transactionRunner.runInTransaction {
            dao.deleteAccount(accountKey)
        }
    }

    override suspend fun clearScope(scope: CatalogCacheScope) {
        val scopeKey = CatalogCacheKeyEncoder.encodeScope(scope)
        transactionRunner.runInTransaction {
            dao.deleteScope(scopeKey)
        }
    }

    override suspend fun clearAll() {
        transactionRunner.runInTransaction {
            dao.deleteAll()
        }
    }

    private suspend fun writePageContent(scopeKey: String, page: CachedCatalogPage, removePreviousVariants: Boolean) {
        if (page.products.isEmpty()) return

        val uniqueProducts = LinkedHashMap<String, CachedCatalogProduct>(page.products.size)
        for (product in page.products) {
            uniqueProducts[product.productId] = product
        }
        val productList = uniqueProducts.values.toList()
        dao.upsertProducts(
            productList.map { product ->
                product.toEntity(scopeKey = scopeKey, updatedAtEpochMs = page.updatedAtEpochMs)
            }
        )

        if (removePreviousVariants) {
            productList.map { it.productId }.chunked(SQLITE_IN_CHUNK_SIZE).forEach { chunk ->
                dao.deleteVariantsForProducts(scopeKey = scopeKey, productIds = chunk)
            }
        }

        val variantEntities = productList.flatMap { product ->
            product.variants.mapIndexed { index, variant ->
                variant.toEntity(
                    scopeKey = scopeKey,
                    productId = product.productId,
                    positionInProduct = index
                )
            }
        }
        if (variantEntities.isNotEmpty()) {
            dao.upsertVariants(variantEntities)
        }

        val pageEntries = page.products.mapIndexed { position, product ->
            CatalogPageEntryEntity(
                scopeKey = scopeKey,
                pageIndex = page.pageIndex,
                positionInPage = position,
                productId = product.productId,
                pageCursor = page.pageCursor,
                nextCursor = page.nextCursor,
                updatedAtEpochMs = page.updatedAtEpochMs
            )
        }
        dao.upsertPageEntries(pageEntries)
    }

    private fun buildMeta(
        scope: CatalogCacheScope,
        scopeKey: String,
        page: CachedCatalogPage,
        existingMeta: CatalogScopeMetaEntity?,
        isLatestPage: Boolean
    ): CatalogScopeMetaEntity = CatalogScopeMetaEntity(
        scopeKey = scopeKey,
        accountKey = CatalogCacheKeyEncoder.encodeAccount(scope.account),
        storeId = scope.storeId?.value,
        channelSlug = scope.channelSlug,
        query = scope.query,
        sortKey = scope.sortKey,
        totalCount = page.totalCount ?: existingMeta?.totalCount,
        lastCursor = if (isLatestPage) page.nextCursor else existingMeta?.lastCursor,
        hasNextPage = if (isLatestPage) page.hasNextPage else existingMeta?.hasNextPage ?: page.hasNextPage,
        updatedAtEpochMs = maxOf(existingMeta?.updatedAtEpochMs ?: 0L, page.updatedAtEpochMs)
    )

    private fun buildPages(
        entries: List<CatalogPageEntryEntity>,
        productsById: Map<String, CachedCatalogProduct>,
        meta: CatalogScopeMetaEntity
    ): List<CachedCatalogPage> {
        if (entries.isEmpty()) return emptyList()

        val grouped = entries.groupBy { it.pageIndex }
        val maxPageIndex = grouped.keys.max()
        return grouped.entries.map { (pageIndex, pageEntries) ->
            val firstEntry = pageEntries.first()
            val pageProducts = pageEntries.map { entry ->
                checkNotNull(productsById[entry.productId]) {
                    "Missing cached product ${entry.productId} in scope ${meta.scopeKey}"
                }
            }
            CachedCatalogPage(
                pageIndex = pageIndex,
                products = pageProducts,
                pageCursor = firstEntry.pageCursor,
                nextCursor = firstEntry.nextCursor,
                hasNextPage = if (pageIndex == maxPageIndex) meta.hasNextPage else true,
                totalCount = meta.totalCount,
                updatedAtEpochMs = firstEntry.updatedAtEpochMs
            )
        }
    }

    private companion object {
        const val FIRST_PAGE_INDEX = 0
        const val SQLITE_IN_CHUNK_SIZE = 500
    }
}
