package com.omkar.dairy.data.backup

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupResult
import org.json.JSONArray
import org.json.JSONObject

data class ExportedDatabaseSnapshot(
    val jsonString: String,
    val schemaVersion: Int,
    val totalRecords: Int,
    val recordCountSummary: String
)

data class ParsedDatabaseSnapshot(
    val schemaVersion: Int,
    val tables: Map<String, List<JSONObject>>,
    val totalRecords: Int,
    val recordCountSummary: String
)

/**
 * Serializes and atomically restores all 18 Omkar Dairy business & configuration tables
 * directly inside a SQLite transaction, preserving exact primary keys, foreign keys,
 * timestamps, customer codes, receipt numbers, and audit trails.
 *
 * Excluded from backup snapshots:
 * - `backups` (device backup history log)
 * - `android_metadata`, `room_master_table`, `sqlite_sequence`
 * - ephemeral caches, temporary PDF files, OAuth/session tokens, Keystore keys
 */
object BackupSnapshotSerializer {

    /**
     * Ordered strictly parent-before-child so insertion respects all FOREIGN KEY RESTRICT constraints.
     */
    val BACKUP_TABLES_PARENT_FIRST = listOf(
        "admin_accounts",
        "owners",
        "owner_sequences",
        "owner_subscriptions",
        "owner_auth_mappings",
        "admin_audit_logs",
        "dairy_profiles",
        "app_settings",
        "milk_producers",
        "customers",
        "customer_sequences",
        "global_mobile_registry",
        "customer_auth_mappings",
        "customer_audit_logs",
        "rate_charts",
        "rate_entries",
        "milk_collections",
        "rate_audits",
        "customer_ledger_transactions",
        "customer_advances",
        "advance_adjustments",
        "ledger_audits",
        "receipts",
        "receipt_sequences",
        "salary_slips",
        "report_audits",
        "application_activities",
        "audit_history",
        "recycle_bin",
        "sync_queue",
        "animal_feed_sales",
        "feed_sequences",
        "feed_products",
        "feed_stock_movements",
        "feed_purchases",
        "feed_purchase_items",
        "feed_orders",
        "feed_order_items",
        "feed_customer_payments",
        "milk_sales",
        "dairy_expenses",
        "finance_sequences",
        "dairy_custom_expense_categories",
        "dairy_incomes"
    )

    private val PRIMARY_KEY_COLUMN_BY_TABLE = mapOf(
        "admin_accounts" to "adminId",
        "owners" to "ownerId",
        "owner_sequences" to "seqId",
        "owner_subscriptions" to "subscriptionId",
        "owner_auth_mappings" to "mappingId",
        "admin_audit_logs" to "auditId",
        "dairy_profiles" to "dairyId",
        "app_settings" to "settingId",
        "milk_producers" to "producerId",
        "customers" to "customerId",
        "customer_sequences" to "seqId",
        "global_mobile_registry" to "normalizedMobile",
        "customer_auth_mappings" to "mappingId",
        "customer_audit_logs" to "auditId",
        "rate_charts" to "rateChartId",
        "rate_entries" to "rateEntryId",
        "milk_collections" to "collectionId",
        "rate_audits" to "auditId",
        "customer_ledger_transactions" to "transactionId",
        "customer_advances" to "advanceId",
        "advance_adjustments" to "adjustmentId",
        "ledger_audits" to "auditId",
        "receipts" to "receiptId",
        "receipt_sequences" to "sequenceKey",
        "salary_slips" to "salarySlipId",
        "report_audits" to "auditId",
        "application_activities" to "activityId",
        "audit_history" to "auditId",
        "recycle_bin" to "recycleId",
        "sync_queue" to "queueId",
        "animal_feed_sales" to "feedSaleId",
        "feed_sequences" to "sequenceKey",
        "feed_products" to "productId",
        "feed_stock_movements" to "movementId",
        "feed_purchases" to "purchaseId",
        "feed_purchase_items" to "itemId",
        "feed_orders" to "orderId",
        "feed_order_items" to "itemId",
        "feed_customer_payments" to "paymentId",
        "milk_sales" to "saleId",
        "dairy_expenses" to "expenseId",
        "finance_sequences" to "sequenceKey",
        "dairy_custom_expense_categories" to "categoryId",
        "dairy_incomes" to "incomeId"
    )

    fun exportSnapshot(database: OmkarDairyDatabase, exportedAtMillis: Long): ExportedDatabaseSnapshot {
        val db = database.openHelper.readableDatabase
        val tablesObj = JSONObject()
        val counts = LinkedHashMap<String, Int>()
        var total = 0

        db.beginTransactionReadOnly()
        try {
            for (tableName in BACKUP_TABLES_PARENT_FIRST) {
                val rowsArray = exportTableRows(db, tableName)
                tablesObj.put(tableName, rowsArray)
                counts[tableName] = rowsArray.length()
                total += rowsArray.length()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        val summary = buildCountSummary(counts)
        val root = JSONObject().apply {
            put("snapshotFormatVersion", BackupEncryptionService.CURRENT_FORMAT_VERSION)
            put("schemaVersion", BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION)
            put("exportedAtMillis", exportedAtMillis)
            put("totalRecords", total)
            put("recordCountSummary", summary)
            put("tables", tablesObj)
        }

        return ExportedDatabaseSnapshot(
            jsonString = root.toString(),
            schemaVersion = BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
            totalRecords = total,
            recordCountSummary = summary
        )
    }

    fun parseAndValidateSnapshot(
        jsonString: String,
        maxSupportedSchemaVersion: Int = BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION
    ): BackupResult<ParsedDatabaseSnapshot> {
        val root = runCatching { JSONObject(jsonString) }.getOrNull()
            ?: return BackupResult.Error(BackupError.CORRUPTED_FILE, "Invalid snapshot JSON")

        val formatVersion = root.optInt("snapshotFormatVersion", -1)
        val schemaVersion = root.optInt("schemaVersion", -1)
        if (formatVersion <= 0 || schemaVersion <= 0) {
            return BackupResult.Error(BackupError.CORRUPTED_FILE, "Missing snapshot versions")
        }
        if (formatVersion > BackupEncryptionService.CURRENT_FORMAT_VERSION || schemaVersion > maxSupportedSchemaVersion) {
            return BackupResult.Error(
                BackupError.UNSUPPORTED_VERSION,
                "Snapshot schema=$schemaVersion format=$formatVersion unsupported"
            )
        }

        val tablesObj = root.optJSONObject("tables")
            ?: return BackupResult.Error(BackupError.CORRUPTED_FILE, "Missing tables object")

        val parsedTables = LinkedHashMap<String, List<JSONObject>>()
        var total = 0
        val counts = LinkedHashMap<String, Int>()

        for (tableName in BACKUP_TABLES_PARENT_FIRST) {
            val arr = tablesObj.optJSONArray(tableName)
            val rows = mutableListOf<JSONObject>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i)
                        ?: return BackupResult.Error(BackupError.CORRUPTED_FILE, "Malformed row in $tableName")
                    rows.add(obj)
                }
            }
            parsedTables[tableName] = rows
            counts[tableName] = rows.size
            total += rows.size
        }

        val integrityError = validateReferentialIntegrity(parsedTables)
        if (integrityError != null) {
            return BackupResult.Error(BackupError.INTEGRITY_FAILED, integrityError)
        }

        val summary = root.optString("recordCountSummary", "").ifBlank { buildCountSummary(counts) }
        return BackupResult.Success(
            ParsedDatabaseSnapshot(
                schemaVersion = schemaVersion,
                tables = parsedTables,
                totalRecords = total,
                recordCountSummary = summary
            )
        )
    }

    fun restoreSnapshotAtomically(
        database: OmkarDairyDatabase,
        snapshot: ParsedDatabaseSnapshot
    ): BackupResult<Int> {
        val db = database.openHelper.writableDatabase
        var insertedCount = 0

        db.beginTransaction()
        try {
            // Delete ephemeral OTP challenges first (FK RESTRICT to owners/customers), then tables in reverse order
            db.execSQL("DELETE FROM `owner_otp_challenges`")
            db.execSQL("DELETE FROM `customer_otp_challenges`")
            for (tableName in BACKUP_TABLES_PARENT_FIRST.asReversed()) {
                db.execSQL("DELETE FROM `$tableName`")
            }

            // Insert strictly in parent-first dependency order preserving all PKs and FKs
            for (tableName in BACKUP_TABLES_PARENT_FIRST) {
                val rows = snapshot.tables[tableName].orEmpty()
                for (rowObj in rows) {
                    val cv = jsonObjectToContentValues(rowObj)
                    val rowId = db.insert(tableName, SQLiteDatabase.CONFLICT_ABORT, cv)
                    if (rowId == -1L) {
                        throw IllegalStateException("Failed inserting row into $tableName")
                    }
                    insertedCount++
                }
            }

            if (insertedCount != snapshot.totalRecords) {
                throw IllegalStateException(
                    "Row count verification mismatch: expected=${snapshot.totalRecords}, actual=$insertedCount"
                )
            }

            db.setTransactionSuccessful()
        } catch (t: Throwable) {
            // Transaction is NOT marked successful -> automatic full rollback in finally
            return BackupResult.Error(BackupError.INTEGRITY_FAILED, t.message ?: "Atomic restore aborted")
        } finally {
            db.endTransaction()
        }

        runCatching { database.invalidationTracker.refreshVersionsAsync() }
        return BackupResult.Success(insertedCount)
    }

    internal fun validateReferentialIntegrity(tables: Map<String, List<JSONObject>>): String? {
        // 1. Duplicate primary key checks per table
        for ((tableName, rows) in tables) {
            val pkCol = PRIMARY_KEY_COLUMN_BY_TABLE[tableName] ?: continue
            val seenPks = HashSet<String>(rows.size)
            for (row in rows) {
                if (!row.has(pkCol) || row.isNull(pkCol)) {
                    return "Missing primary key $pkCol in $tableName"
                }
                val pkVal = row.opt(pkCol)?.toString() ?: return "Null primary key in $tableName"
                if (!seenPks.add(pkVal)) {
                    return "Duplicate primary key $pkCol=$pkVal in $tableName"
                }
            }
        }

        val ownerIds = tables["owners"].orEmpty().mapTo(HashSet()) { it.optLong("ownerId", -1L) }
        val customerIds = tables["customers"].orEmpty().mapTo(HashSet()) { it.optLong("customerId", -1L) }
        val rateChartIds = tables["rate_charts"].orEmpty().mapTo(HashSet()) { it.optLong("rateChartId", -1L) }
        val advanceIds = tables["customer_advances"].orEmpty().mapTo(HashSet()) { it.optLong("advanceId", -1L) }

        for (sub in tables["owner_subscriptions"].orEmpty()) {
            val ownerId = sub.optLong("ownerId", -1L)
            if (ownerId !in ownerIds) return "Orphan owner_subscription ownerId=$ownerId"
        }

        for (mapping in tables["owner_auth_mappings"].orEmpty()) {
            val ownerId = mapping.optLong("ownerId", -1L)
            if (ownerId !in ownerIds) return "Orphan owner_auth_mapping ownerId=$ownerId"
        }

        for (profile in tables["dairy_profiles"].orEmpty()) {
            val ownerId = profile.optLong("ownerId", -1L)
            if (ownerId !in ownerIds) return "Orphan dairy_profile ownerId=$ownerId"
        }

        for (custMapping in tables["customer_auth_mappings"].orEmpty()) {
            val custId = custMapping.optLong("customerId", -1L)
            val ownerId = custMapping.optLong("ownerId", -1L)
            if (custId !in customerIds) return "Orphan customer_auth_mapping customerId=$custId"
            if (ownerId !in ownerIds) return "Orphan customer_auth_mapping ownerId=$ownerId"
        }

        for (collection in tables["milk_collections"].orEmpty()) {
            val custId = collection.optLong("customerId", -1L)
            if (custId !in customerIds) return "Orphan milk_collection customerId=$custId"
        }

        for (entry in tables["rate_entries"].orEmpty()) {
            val chartId = entry.optLong("rateChartId", -1L)
            if (chartId !in rateChartIds) return "Orphan rate_entry rateChartId=$chartId"
        }

        for (tx in tables["customer_ledger_transactions"].orEmpty()) {
            val custId = tx.optLong("customerId", -1L)
            if (custId !in customerIds) return "Orphan customer_ledger_transaction customerId=$custId"
        }

        for (adv in tables["customer_advances"].orEmpty()) {
            val custId = adv.optLong("customerId", -1L)
            if (custId !in customerIds) return "Orphan customer_advance customerId=$custId"
        }

        for (adj in tables["advance_adjustments"].orEmpty()) {
            val advId = adj.optLong("advanceId", -1L)
            val custId = adj.optLong("customerId", -1L)
            if (advId !in advanceIds) return "Orphan advance_adjustment advanceId=$advId"
            if (custId !in customerIds) return "Orphan advance_adjustment customerId=$custId"
        }

        for (receipt in tables["receipts"].orEmpty()) {
            val custId = receipt.optLong("customerId", -1L)
            if (custId !in customerIds) return "Orphan receipt customerId=$custId"
        }

        for (slip in tables["salary_slips"].orEmpty()) {
            val custId = slip.optLong("customerId", -1L)
            if (custId !in customerIds) return "Orphan salary_slip customerId=$custId"
        }

        for (feedSale in tables["animal_feed_sales"].orEmpty()) {
            val custId = feedSale.optLong("customerId", -1L)
            if (custId !in customerIds) return "Orphan animal_feed_sale customerId=$custId"
        }

        val feedProductIds = tables["feed_products"].orEmpty().mapTo(HashSet()) { it.optLong("productId", -1L) }
        val feedPurchaseIds = tables["feed_purchases"].orEmpty().mapTo(HashSet()) { it.optLong("purchaseId", -1L) }
        val feedOrderIds = tables["feed_orders"].orEmpty().mapTo(HashSet()) { it.optLong("orderId", -1L) }

        for (mov in tables["feed_stock_movements"].orEmpty()) {
            val prodId = mov.optLong("productId", -1L)
            if (prodId !in feedProductIds) return "Orphan feed_stock_movement productId=$prodId"
        }

        for (pi in tables["feed_purchase_items"].orEmpty()) {
            val purId = pi.optLong("purchaseId", -1L)
            val prodId = pi.optLong("productId", -1L)
            if (purId !in feedPurchaseIds) return "Orphan feed_purchase_item purchaseId=$purId"
            if (prodId !in feedProductIds) return "Orphan feed_purchase_item productId=$prodId"
        }

        for (ord in tables["feed_orders"].orEmpty()) {
            val custId = ord.optLong("customerId", -1L)
            if (custId !in customerIds) return "Orphan feed_order customerId=$custId"
        }

        for (oi in tables["feed_order_items"].orEmpty()) {
            val ordId = oi.optLong("orderId", -1L)
            val prodId = oi.optLong("productId", -1L)
            if (ordId !in feedOrderIds) return "Orphan feed_order_item orderId=$ordId"
            if (prodId !in feedProductIds) return "Orphan feed_order_item productId=$prodId"
        }

        for (fp in tables["feed_customer_payments"].orEmpty()) {
            val custId = fp.optLong("customerId", -1L)
            if (custId !in customerIds) return "Orphan feed_customer_payment customerId=$custId"
        }

        return null
    }

    private fun exportTableRows(db: SupportSQLiteDatabase, tableName: String): JSONArray {
        val arr = JSONArray()
        val cursor = db.query("SELECT * FROM `$tableName`")
        cursor.use { c ->
            val colCount = c.columnCount
            while (c.moveToNext()) {
                val obj = JSONObject()
                for (colIdx in 0 until colCount) {
                    val colName = c.getColumnName(colIdx)
                    when (c.getType(colIdx)) {
                        Cursor.FIELD_TYPE_NULL -> obj.put(colName, JSONObject.NULL)
                        Cursor.FIELD_TYPE_INTEGER -> obj.put(colName, c.getLong(colIdx))
                        Cursor.FIELD_TYPE_FLOAT -> obj.put(colName, c.getDouble(colIdx))
                        Cursor.FIELD_TYPE_STRING -> obj.put(colName, c.getString(colIdx))
                        Cursor.FIELD_TYPE_BLOB -> {
                            obj.put(colName, BackupEncryptionService.encodeBase64(c.getBlob(colIdx)))
                        }
                    }
                }
                arr.put(obj)
            }
        }
        return arr
    }

    private fun jsonObjectToContentValues(obj: JSONObject): ContentValues {
        val cv = ContentValues()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (obj.isNull(key)) {
                cv.putNull(key)
            } else {
                when (val value = obj.get(key)) {
                    is Long -> cv.put(key, value)
                    is Int -> cv.put(key, value.toLong())
                    is Double -> cv.put(key, value)
                    is Float -> cv.put(key, value.toDouble())
                    is Boolean -> cv.put(key, if (value) 1L else 0L)
                    is Number -> cv.put(key, value.toDouble())
                    else -> cv.put(key, value.toString())
                }
            }
        }
        return cv
    }

    private fun buildCountSummary(counts: Map<String, Int>): String {
        val customers = counts["customers"] ?: 0
        val collections = counts["milk_collections"] ?: 0
        val charts = counts["rate_charts"] ?: 0
        val ledger = counts["customer_ledger_transactions"] ?: 0
        val receipts = counts["receipts"] ?: 0
        return "customers=$customers, collections=$collections, charts=$charts, ledger=$ledger, receipts=$receipts"
    }
}
