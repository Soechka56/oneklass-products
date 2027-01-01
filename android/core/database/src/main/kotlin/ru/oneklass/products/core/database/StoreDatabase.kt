package ru.oneklass.products.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CatalogScopeMetaEntity::class,
        CatalogProductEntity::class,
        CatalogVariantEntity::class,
        CatalogPageEntryEntity::class
    ],
    version = 1,
    exportSchema = true
)
internal abstract class StoreDatabase : RoomDatabase() {
    abstract fun catalogCacheDao(): CatalogCacheDao

    companion object {
        private const val DATABASE_NAME = "oneklass_store.db"

        fun create(context: Context): StoreDatabase = Room.databaseBuilder(
            context.applicationContext,
            StoreDatabase::class.java,
            DATABASE_NAME
        ).build()
    }
}
