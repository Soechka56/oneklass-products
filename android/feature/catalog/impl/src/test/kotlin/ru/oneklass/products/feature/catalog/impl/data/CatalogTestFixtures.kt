package ru.oneklass.products.feature.catalog.impl.data

import kotlinx.serialization.json.Json
import ru.oneklass.products.core.database.model.CachedCatalogPage
import ru.oneklass.products.core.database.model.CachedCatalogSnapshot
import ru.oneklass.products.core.database.model.CatalogCacheAccount
import ru.oneklass.products.core.database.model.CatalogCacheScope
import ru.oneklass.products.core.database.store.CatalogCacheStore
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorCatalogDataDto

internal val testCatalogJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = false
    explicitNulls = false
    encodeDefaults = true
}

internal fun decodeCatalogDto(rawDataJson: String): SaleorCatalogDataDto =
    testCatalogJson.decodeFromString(SaleorCatalogDataDto.serializer(), rawDataJson)

internal sealed interface FakeSaleorReply {
    data class JsonData(val rawDataJson: String) : FakeSaleorReply

    data class Failure(val error: SaleorNetworkError) : FakeSaleorReply
}

internal class FakeSaleorGraphQlClient(private val responder: suspend (SaleorOperation<*>) -> FakeSaleorReply) :
    SaleorGraphQlClient {
    val executedOperations: MutableList<SaleorOperation<*>> = mutableListOf()

    override suspend fun <T> execute(operation: SaleorOperation<T>): SaleorResult<T> {
        executedOperations += operation
        return when (val reply = responder(operation)) {
            is FakeSaleorReply.JsonData -> {
                val decoded = testCatalogJson.decodeFromString(operation.dataDeserializer, reply.rawDataJson)
                SaleorResult.Success(decoded)
            }
            is FakeSaleorReply.Failure -> SaleorResult.Failure(reply.error)
        }
    }

    override fun close() = Unit
}

internal class InMemoryCatalogCacheStore : CatalogCacheStore {
    private data class StoredScope(
        val scope: CatalogCacheScope,
        val pages: MutableMap<Int, CachedCatalogPage>,
        var nextCursor: String?,
        var hasNextPage: Boolean,
        var totalCount: Int?,
        var updatedAtEpochMs: Long
    )

    private val storage = LinkedHashMap<CatalogCacheScope, StoredScope>()

    override suspend fun replaceFirstPage(scope: CatalogCacheScope, page: CachedCatalogPage) {
        require(page.pageIndex == 0) { "replaceFirstPage requires pageIndex == 0, got ${page.pageIndex}" }
        val pages = LinkedHashMap<Int, CachedCatalogPage>()
        if (page.products.isNotEmpty()) {
            pages[0] = page
        }
        storage[scope] = StoredScope(
            scope = scope,
            pages = pages,
            nextCursor = page.nextCursor,
            hasNextPage = page.hasNextPage,
            totalCount = page.totalCount,
            updatedAtEpochMs = page.updatedAtEpochMs
        )
    }

    override suspend fun upsertPage(scope: CatalogCacheScope, page: CachedCatalogPage) {
        val existing = storage[scope]
        if (existing == null) {
            val pages = LinkedHashMap<Int, CachedCatalogPage>()
            if (page.products.isNotEmpty()) {
                pages[page.pageIndex] = page
            }
            storage[scope] = StoredScope(
                scope = scope,
                pages = pages,
                nextCursor = page.nextCursor,
                hasNextPage = page.hasNextPage,
                totalCount = page.totalCount,
                updatedAtEpochMs = page.updatedAtEpochMs
            )
            return
        }
        val existingMaxPage = existing.pages.keys.maxOrNull()
        val isLatest = existingMaxPage == null || page.pageIndex >= existingMaxPage
        if (page.products.isEmpty()) {
            existing.pages.remove(page.pageIndex)
        } else {
            existing.pages[page.pageIndex] = page
        }
        if (isLatest) {
            existing.nextCursor = page.nextCursor
            existing.hasNextPage = page.hasNextPage
        }
        existing.totalCount = page.totalCount ?: existing.totalCount
        existing.updatedAtEpochMs = maxOf(existing.updatedAtEpochMs, page.updatedAtEpochMs)
    }

    override suspend fun readSnapshot(scope: CatalogCacheScope): CachedCatalogSnapshot? {
        val stored = storage[scope] ?: return null
        val orderedPages = stored.pages.entries.sortedBy { it.key }.map { it.value }
        return CachedCatalogSnapshot(
            scope = scope,
            pages = orderedPages,
            nextCursor = stored.nextCursor,
            hasNextPage = stored.hasNextPage,
            totalCount = stored.totalCount,
            updatedAtEpochMs = stored.updatedAtEpochMs
        )
    }

    override suspend fun clearAccount(account: CatalogCacheAccount) {
        storage.keys.removeAll { it.account == account }
    }

    override suspend fun clearScope(scope: CatalogCacheScope) {
        storage.remove(scope)
    }

    override suspend fun clearAll() {
        storage.clear()
    }
}
