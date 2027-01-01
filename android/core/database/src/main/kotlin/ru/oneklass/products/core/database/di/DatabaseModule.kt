package ru.oneklass.products.core.database.di

import androidx.room.withTransaction
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import ru.oneklass.products.core.database.StoreDatabase
import ru.oneklass.products.core.database.store.CatalogCacheStore
import ru.oneklass.products.core.database.store.CatalogCacheStoreImpl
import ru.oneklass.products.core.database.store.CatalogCacheTransactionRunner

/** Регистрирует базу данных Room, DAO и хранилище кэша каталога. */
val databaseModule = module {
    single { StoreDatabase.create(androidContext()) }
    single { get<StoreDatabase>().catalogCacheDao() }
    single<CatalogCacheTransactionRunner> {
        val database = get<StoreDatabase>()
        object : CatalogCacheTransactionRunner {
            override suspend fun <T> runInTransaction(block: suspend () -> T): T = database.withTransaction(block)
        }
    }
    single<CatalogCacheStore> {
        CatalogCacheStoreImpl(
            dao = get(),
            transactionRunner = get()
        )
    }
}
