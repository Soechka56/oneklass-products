package ru.oneklass.products.core.database

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.database.store.CatalogCacheStore

class StoreDatabaseSchemaTest {
    @Test
    fun `when room exports version 1 schema then all four catalog tables have scoped primary keys`() {
        val database = loadSchemaDatabase()

        assertEquals(1, database.getValue("version").jsonPrimitive.int)
        val entitiesByTable = entitiesByTable(database)
        assertEquals(
            setOf(
                "catalog_scope_meta",
                "catalog_products",
                "catalog_variants",
                "catalog_page_entries"
            ),
            entitiesByTable.keys
        )

        assertEquals(listOf("scope_key"), primaryKeyColumns(entitiesByTable.getValue("catalog_scope_meta")))
        assertEquals(
            listOf("scope_key", "product_id"),
            primaryKeyColumns(entitiesByTable.getValue("catalog_products"))
        )
        assertEquals(
            listOf("scope_key", "variant_id"),
            primaryKeyColumns(entitiesByTable.getValue("catalog_variants"))
        )
        assertEquals(
            listOf("scope_key", "page_index", "position_in_page"),
            primaryKeyColumns(entitiesByTable.getValue("catalog_page_entries"))
        )
    }

    @Test
    fun `when room exports schema then foreign keys enforce cascade deletion and indexes cover lookups`() {
        val entitiesByTable = entitiesByTable(loadSchemaDatabase())

        val productsFks = foreignKeys(entitiesByTable.getValue("catalog_products"))
        assertTrue(
            productsFks.any {
                it.table == "catalog_scope_meta" &&
                    it.onDelete == "CASCADE" &&
                    it.columns == listOf("scope_key") &&
                    it.referencedColumns == listOf("scope_key")
            }
        )

        val variantsEntity = entitiesByTable.getValue("catalog_variants")
        val variantsFks = foreignKeys(variantsEntity)
        assertTrue(
            variantsFks.any {
                it.table == "catalog_products" &&
                    it.onDelete == "CASCADE" &&
                    it.columns == listOf("scope_key", "product_id") &&
                    it.referencedColumns == listOf("scope_key", "product_id")
            }
        )
        assertTrue(indexColumnLists(variantsEntity).contains(listOf("scope_key", "product_id")))

        val pageEntriesEntity = entitiesByTable.getValue("catalog_page_entries")
        val pageEntriesFks = foreignKeys(pageEntriesEntity)
        assertTrue(
            pageEntriesFks.any {
                it.table == "catalog_products" &&
                    it.onDelete == "CASCADE" &&
                    it.columns == listOf("scope_key", "product_id") &&
                    it.referencedColumns == listOf("scope_key", "product_id")
            }
        )
        assertTrue(indexColumnLists(pageEntriesEntity).contains(listOf("scope_key", "product_id")))

        val metaEntity = entitiesByTable.getValue("catalog_scope_meta")
        assertTrue(indexColumnLists(metaEntity).contains(listOf("account_key")))
    }

    @Test
    fun `when room exports schema then money uses integer minor units and no real columns exist`() {
        val entitiesByTable = entitiesByTable(loadSchemaDatabase())
        val variantFields = fieldsByColumn(entitiesByTable.getValue("catalog_variants"))

        val minorUnitsField = variantFields.getValue("price_minor_units")
        assertEquals("INTEGER", minorUnitsField.getValue("affinity").jsonPrimitive.content)
        assertFalse(minorUnitsField["notNull"]?.jsonPrimitive?.booleanOrNull == true)

        val currencyField = variantFields.getValue("price_currency_code")
        assertEquals("TEXT", currencyField.getValue("affinity").jsonPrimitive.content)
        assertFalse(currencyField["notNull"]?.jsonPrimitive?.booleanOrNull == true)

        val scaleField = variantFields.getValue("price_scale")
        assertEquals("INTEGER", scaleField.getValue("affinity").jsonPrimitive.content)
        assertFalse(scaleField["notNull"]?.jsonPrimitive?.booleanOrNull == true)

        val realColumns = entitiesByTable.values.flatMap { entity ->
            entity.getValue("fields").jsonArray.map { it.jsonObject }
                .filter { it.getValue("affinity").jsonPrimitive.content == "REAL" }
                .map { it.getValue("columnName").jsonPrimitive.content }
        }
        assertTrue("Unexpected REAL columns in schema: $realColumns", realColumns.isEmpty())
    }

    @Test
    fun `when room exports schema then nullable catalog fields stay nullable in sqlite`() {
        val entitiesByTable = entitiesByTable(loadSchemaDatabase())

        val productFields = fieldsByColumn(entitiesByTable.getValue("catalog_products"))
        assertFalse(productFields.getValue("is_available")["notNull"]?.jsonPrimitive?.booleanOrNull == true)
        assertFalse(productFields.getValue("thumbnail_url")["notNull"]?.jsonPrimitive?.booleanOrNull == true)

        val variantFields = fieldsByColumn(entitiesByTable.getValue("catalog_variants"))
        assertFalse(variantFields.getValue("quantity_available")["notNull"]?.jsonPrimitive?.booleanOrNull == true)

        val metaFields = fieldsByColumn(entitiesByTable.getValue("catalog_scope_meta"))
        assertFalse(metaFields.getValue("store_id")["notNull"]?.jsonPrimitive?.booleanOrNull == true)
        assertFalse(metaFields.getValue("total_count")["notNull"]?.jsonPrimitive?.booleanOrNull == true)
        assertFalse(metaFields.getValue("last_cursor")["notNull"]?.jsonPrimitive?.booleanOrNull == true)

        val pageFields = fieldsByColumn(entitiesByTable.getValue("catalog_page_entries"))
        assertFalse(pageFields.getValue("page_cursor")["notNull"]?.jsonPrimitive?.booleanOrNull == true)
        assertFalse(pageFields.getValue("next_cursor")["notNull"]?.jsonPrimitive?.booleanOrNull == true)
    }

    @Test
    fun `when inspecting catalog cache store public contract then no room types leak out`() {
        val publicMethods = CatalogCacheStore::class.java.declaredMethods
        assertTrue(publicMethods.isNotEmpty())
        for (method in publicMethods) {
            val exposedTypes = listOf(method.returnType) + method.parameterTypes.toList()
            for (type in exposedTypes) {
                assertFalse(
                    "Room type leaked in ${method.name}: ${type.name}",
                    type.name.startsWith("androidx.room.")
                )
            }
        }
    }

    private fun loadSchemaDatabase(): JsonObject {
        val schemaPath = "schemas/ru.oneklass.products.core.database.StoreDatabase/1.json"
        val candidates = listOf(
            File(schemaPath),
            File("android/core/database/$schemaPath")
        )
        val schemaFile = candidates.firstOrNull { it.isFile }
        assertNotNull("Expected exported Room schema at $schemaPath", schemaFile)
        val root = Json.parseToJsonElement(schemaFile!!.readText()).jsonObject
        return root.getValue("database").jsonObject
    }

    private fun entitiesByTable(database: JsonObject): Map<String, JsonObject> = database
        .getValue("entities")
        .jsonArray
        .map { it.jsonObject }
        .associateBy { it.getValue("tableName").jsonPrimitive.content }

    private fun primaryKeyColumns(entity: JsonObject): List<String> = entity
        .getValue("primaryKey")
        .jsonObject
        .getValue("columnNames")
        .jsonArray
        .map { it.jsonPrimitive.content }

    private fun fieldsByColumn(entity: JsonObject): Map<String, JsonObject> = entity
        .getValue("fields")
        .jsonArray
        .map { it.jsonObject }
        .associateBy { it.getValue("columnName").jsonPrimitive.content }

    private fun indexColumnLists(entity: JsonObject): List<List<String>> = entity["indices"]
        ?.jsonArray
        ?.map { index ->
            index.jsonObject.getValue("columnNames").jsonArray.map { it.jsonPrimitive.content }
        }
        .orEmpty()

    private fun foreignKeys(entity: JsonObject): List<ForeignKeySpec> = entity["foreignKeys"]
        ?.jsonArray
        ?.map { fk ->
            val obj = fk.jsonObject
            ForeignKeySpec(
                table = obj.getValue("table").jsonPrimitive.content,
                onDelete = obj.getValue("onDelete").jsonPrimitive.content,
                columns = obj.getValue("columns").jsonArray.map { it.jsonPrimitive.content },
                referencedColumns = obj.getValue("referencedColumns").jsonArray.map { it.jsonPrimitive.content }
            )
        }
        .orEmpty()

    private data class ForeignKeySpec(
        val table: String,
        val onDelete: String,
        val columns: List<String>,
        val referencedColumns: List<String>
    )
}
