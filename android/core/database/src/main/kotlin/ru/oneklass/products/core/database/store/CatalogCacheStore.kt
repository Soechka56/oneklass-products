package ru.oneklass.products.core.database.store

import android.content.Context
import androidx.room.withTransaction
import ru.oneklass.products.core.database.StoreDatabase
import ru.oneklass.products.core.database.model.CachedCatalogPage
import ru.oneklass.products.core.database.model.CachedCatalogSnapshot
import ru.oneklass.products.core.database.model.CatalogCacheAccount
import ru.oneklass.products.core.database.model.CatalogCacheScope

/** Изолированное локальное хранилище кэшированных страниц каталога. */
interface CatalogCacheStore {
    /** Атомарно заменяет метаданные, товары, варианты и первую страницу (индекс 0) для [scope]. */
    suspend fun replaceFirstPage(scope: CatalogCacheScope, page: CachedCatalogPage)

    /** Атомарно добавляет или обновляет страницу [page] в [scope], сохраняя остальные страницы. */
    suspend fun upsertPage(scope: CatalogCacheScope, page: CachedCatalogPage)

    /** Возвращает упорядоченный снимок кэша для [scope] либо `null`, если область ещё не кэшировалась. */
    suspend fun readSnapshot(scope: CatalogCacheScope): CachedCatalogSnapshot?

    /** Удаляет весь кэш каталога, принадлежащий аккаунту [account]. */
    suspend fun clearAccount(account: CatalogCacheAccount)

    /** Удаляет кэш конкретной области [scope]. */
    suspend fun clearScope(scope: CatalogCacheScope)

    /** Полностью очищает кэш каталога для всех аккаунтов и областей. */
    suspend fun clearAll()
}

/** Создаёт реализацию [CatalogCacheStore] поверх локальной БД Room. */
fun createCatalogCacheStore(context: Context): CatalogCacheStore {
    val database = StoreDatabase.create(context.applicationContext)
    return CatalogCacheStoreImpl(
        dao = database.catalogCacheDao(),
        transactionRunner = object : CatalogCacheTransactionRunner {
            override suspend fun <T> runInTransaction(block: suspend () -> T): T = database.withTransaction { block() }
        }
    )
}
