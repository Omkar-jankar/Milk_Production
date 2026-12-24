package com.omkar.dairy.data.backup

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.BackupScopeMode
import org.json.JSONArray
import org.json.JSONObject

data class ExportedDatabaseSnapshot(
    val jsonString: String,
    val schemaVersion: Int,
    val totalRecords: Int,
    val recordCountSummary: String,
    val backupScope: String = BackupScopeMode.ADMIN_FULL.name,
    val ownerId: Long? = null,
    val dairyId: Long? = null
)

data class ParsedDatabaseSnapshot(
    val schemaVersion: Int,
    val tables: Map<String, List<JSONObject>>,
    val totalRecords: Int,
    val recordCountSummary: String,
    val backupScope: String = "LEGACY_FULL",
    val ownerId: Long? = null,
    val dairyId: Long? = null
)

/**
 * Serializes and atomically restores DairySphere database snapshots inside a SQLite transaction.
 *
 * Security model:
 * - **Owner Tenant Mode (`OWNER_TENANT`)**: Strictly restricted to `OWNER_TENANT_BACKUP_TABLES_PARENT_FIRST`.
 *   Never exports or modifies `admin_accounts`, `owners`, `owner_sequences`, `owner_subscriptions`,
 *   `owner_auth_mappings`, `admin_audit_logs`, `global_mobile_registry`, `customer_auth_mappings`,
 *   `app_settings`, `milk_producers`, `rate_charts`, `rate_entries`, `rate_audits`, sequence tables,
 *   `recycle_bin`, or `sync_queue`.
 *   All queries use parameterized SQL (`?` placeholders).
 *   On restore, only the authenticated Owner's tenant rows are replaced; all other tenants remain untouched.
 * - **Admin Full Mode (`ADMIN_FULL`)**: Full 44-table export/restore reserved exclusively for
 *   explicitly authorized Admin operations (and preserved for backward-compatible low-level tests).
 */
object BackupSnapshotSerializer {

    /**
     * Full 44-table dependency-ordered list reserved for ADMIN_FULL backup/restore.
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

    /**
     * Explicit allowlist of strictly tenant-owned tables allowed in an Owner backup.
     * Ordered parent-before-child to satisfy all FOREIGN KEY RESTRICT constraints.
     */
    val OWNER_TENANT_BACKUP_TABLES_PARENT_FIRST = listOf(
        "dairy_profiles",
        "customers",
        "customer_audit_logs",
        "milk_collections",
        "customer_ledger_transactions",
        "customer_advances",
        "advance_adjustments",
        "ledger_audits",
        "receipts",
        "salary_slips",
        "report_audits",
        "application_activities",
        "audit_history",
        "animal_feed_sales",
        "feed_products",
        "feed_stock_movements",
        "feed_purchases",
        "feed_purchase_items",
        "feed_orders",
        "feed_order_items",
        "feed_customer_payments",
        "milk_sales",
        "dairy_expenses",
        "dairy_custom_expense_categories",
        "dairy_incomes"
    )

    private val OWNER_TENANT_TABLE_SET: Set<String> = OWNER_TENANT_BACKUP_TABLES_PARENT_FIRST.toSet()

    private val TABLES_WITH_DIRECT_OWNER_AND_DAIRY = setOf(
        "dairy_profiles",
        "customers",
        "customer_audit_logs",
        "salary_slips",
        "feed_products",
        "feed_stock_movements",
        "feed_purchases",
        "feed_orders",
        "feed_customer_payments",
        "milk_sales",
        "dairy_expenses",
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

    /**
     * Full database export reserved exclusively for explicitly authorized ADMIN_FULL operations
     * (and legacy unit tests).
     */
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
            put("backupScope", BackupScopeMode.ADMIN_FULL.name)
            put("exportedAtMillis", exportedAtMillis)
            put("totalRecords", total)
            put("recordCountSummary", summary)
            put("tables", tablesObj)
        }

        return ExportedDatabaseSnapshot(
            jsonString = root.toString(),
            schemaVersion = BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
            totalRecords = total,
            recordCountSummary = summary,
            backupScope = BackupScopeMode.ADMIN_FULL.name
        )
    }

    /**
     * Strictly tenant-scoped export for an authenticated Owner's dairy.
     * Validates that the Owner and Dairy Profile exist and match before reading tenant records.
     */
    fun exportOwnerSnapshot(
        database: OmkarDairyDatabase,
        ownerId: Long,
        dairyId: Long,
        exportedAtMillis: Long
    ): BackupResult<ExportedDatabaseSnapshot> {
        if (ownerId <= 0L || dairyId <= 0L) {
            return BackupResult.Error(BackupError.ACCESS_DENIED, "Invalid ownerId or dairyId for backup export")
        }

        val db = database.openHelper.readableDatabase
        val tablesObj = JSONObject()
        val counts = LinkedHashMap<String, Int>()
        var total = 0

        db.beginTransactionReadOnly()
        try {
            if (!ownerAndDairyExist(db, ownerId, dairyId)) {
                return BackupResult.Error(
                    BackupError.ACCESS_DENIED,
                    "Owner ($ownerId) / Dairy ($dairyId) not found or mismatched"
                )
            }

            val tenantCustomerIds = queryIdSet(
                db,
                "SELECT customerId FROM `customers` WHERE ownerId = ? AND dairyId = ?",
                arrayOf(ownerId, dairyId)
            )
            val tenantCollectionIds = queryIdSetByInClause(
                db,
                tableName = "milk_collections",
                idColumn = "collectionId",
                filterColumn = "customerId",
                ids = tenantCustomerIds
            )
            val tenantProductIds = queryIdSet(
                db,
                "SELECT productId FROM `feed_products` WHERE ownerId = ? AND dairyId = ?",
                arrayOf(ownerId, dairyId)
            )
            val tenantPurchaseIds = queryIdSet(
                db,
                "SELECT purchaseId FROM `feed_purchases` WHERE ownerId = ? AND dairyId = ?",
                arrayOf(ownerId, dairyId)
            )
            val tenantOrderIds = queryIdSet(
                db,
                "SELECT orderId FROM `feed_orders` WHERE ownerId = ? AND dairyId = ?",
                arrayOf(ownerId, dairyId)
            )

            for (tableName in OWNER_TENANT_BACKUP_TABLES_PARENT_FIRST) {
                val rowsArray = when (tableName) {
                    "dairy_profiles",
                    "customers",
                    "customer_audit_logs",
                    "salary_slips",
                    "feed_products",
                    "feed_stock_movements",
                    "feed_purchases",
                    "feed_orders",
                    "feed_customer_payments",
                    "milk_sales",
                    "dairy_expenses",
                    "dairy_custom_expense_categories",
                    "dairy_incomes" -> exportFilteredRows(
                        db,
                        "SELECT * FROM `$tableName` WHERE ownerId = ? AND dairyId = ?",
                        arrayOf(ownerId, dairyId)
                    )

                    "milk_collections",
                    "customer_ledger_transactions",
                    "customer_advances",
                    "advance_adjustments",
                    "ledger_audits",
                    "receipts",
                    "report_audits",
                    "audit_history",
                    "animal_feed_sales" -> exportRowsByInClause(
                        db,
                        tableName = tableName,
                        filterColumn = "customerId",
                        ids = tenantCustomerIds
                    )

                    "application_activities" -> exportApplicationActivitiesForTenant(
                        db,
                        customerIds = tenantCustomerIds,
                        collectionIds = tenantCollectionIds
                    )

                    "feed_purchase_items" -> exportRowsByTwoInClauses(
                        db,
                        tableName = "feed_purchase_items",
                        colA = "purchaseId",
                        idsA = tenantPurchaseIds,
                        colB = "productId",
                        idsB = tenantProductIds
                    )

                    "feed_order_items" -> exportRowsByTwoInClauses(
                        db,
                        tableName = "feed_order_items",
                        colA = "orderId",
                        idsA = tenantOrderIds,
                        colB = "productId",
                        idsB = tenantProductIds
                    )

                    else -> JSONArray()
                }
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
            put("backupScope", BackupScopeMode.OWNER_TENANT.name)
            put("ownerId", ownerId)
            put("dairyId", dairyId)
            put("exportedAtMillis", exportedAtMillis)
            put("totalRecords", total)
            put("recordCountSummary", summary)
            put("tables", tablesObj)
        }

        return BackupResult.Success(
            ExportedDatabaseSnapshot(
                jsonString = root.toString(),
                schemaVersion = BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
                totalRecords = total,
                recordCountSummary = summary,
                backupScope = BackupScopeMode.OWNER_TENANT.name,
                ownerId = ownerId,
                dairyId = dairyId
            )
        )
    }

    fun parseAndValidateSnapshot(
        jsonString: String,
        maxSupportedSchemaVersion: Int = BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
        expectedOwnerId: Long? = null,
        expectedDairyId: Long? = null,
        requireOwnerTenantScope: Boolean = false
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

        val backupScope = root.optString("backupScope", "").ifBlank { "LEGACY_FULL" }
        val snapOwnerId = if (root.has("ownerId") && !root.isNull("ownerId")) root.optLong("ownerId") else null
        val snapDairyId = if (root.has("dairyId") && !root.isNull("dairyId")) root.optLong("dairyId") else null

        if (requireOwnerTenantScope || backupScope == BackupScopeMode.OWNER_TENANT.name) {
            if (backupScope != BackupScopeMode.OWNER_TENANT.name) {
                return BackupResult.Error(
                    BackupError.ACCESS_DENIED,
                    "Owner account cannot restore a full/admin backup"
                )
            }
            if (snapOwnerId == null || snapOwnerId <= 0L || snapDairyId == null || snapDairyId <= 0L) {
                return BackupResult.Error(
                    BackupError.ACCESS_DENIED,
                    "Owner backup is missing valid ownerId/dairyId metadata"
                )
            }
            if (expectedOwnerId != null && snapOwnerId != expectedOwnerId) {
                return BackupResult.Error(
                    BackupError.ACCESS_DENIED,
                    "Backup ownerId=$snapOwnerId does not match authenticated ownerId=$expectedOwnerId"
                )
            }
            if (expectedDairyId != null && snapDairyId != expectedDairyId) {
                return BackupResult.Error(
                    BackupError.ACCESS_DENIED,
                    "Backup dairyId=$snapDairyId does not match authenticated dairyId=$expectedDairyId"
                )
            }
        }

        val tablesObj = root.optJSONObject("tables")
            ?: return BackupResult.Error(BackupError.CORRUPTED_FILE, "Missing tables object")

        val isOwnerScoped = backupScope == BackupScopeMode.OWNER_TENANT.name
        if (isOwnerScoped) {
            // Reject any disallowed table containing data in an Owner backup
            val keys = tablesObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key !in OWNER_TENANT_TABLE_SET) {
                    val arr = tablesObj.optJSONArray(key)
                    if (arr != null && arr.length() > 0) {
                        return BackupResult.Error(
                            BackupError.ACCESS_DENIED,
                            "Disallowed non-tenant table '$key' present in Owner backup"
                        )
                    }
                }
            }
        }

        val allowedTables = if (isOwnerScoped) OWNER_TENANT_BACKUP_TABLES_PARENT_FIRST else BACKUP_TABLES_PARENT_FIRST
        val parsedTables = LinkedHashMap<String, List<JSONObject>>()
        var total = 0
        val counts = LinkedHashMap<String, Int>()

        for (tableName in allowedTables) {
            val arr = tablesObj.optJSONArray(tableName)
            val rows = mutableListOf<JSONObject>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i)
                        ?: return BackupResult.Error(BackupError.CORRUPTED_FILE, "Malformed row in $tableName")
                    if (isOwnerScoped && tableName in TABLES_WITH_DIRECT_OWNER_AND_DAIRY) {
                        val rowOwner = obj.optLong("ownerId", -1L)
                        val rowDairy = obj.optLong("dairyId", -1L)
                        if (rowOwner != snapOwnerId || rowDairy != snapDairyId) {
                            return BackupResult.Error(
                                BackupError.ACCESS_DENIED,
                                "Cross-tenant row detected in $tableName (ownerId=$rowOwner, dairyId=$rowDairy)"
                            )
                        }
                    }
                    rows.add(obj)
                }
            }
            parsedTables[tableName] = rows
            counts[tableName] = rows.size
            total += rows.size
        }

        val integrityError = validateReferentialIntegrity(
            tables = parsedTables,
            isOwnerScoped = isOwnerScoped,
            expectedOwnerId = snapOwnerId,
            expectedDairyId = snapDairyId
        )
        if (integrityError != null) {
            return BackupResult.Error(BackupError.INTEGRITY_FAILED, integrityError)
        }

        val summary = root.optString("recordCountSummary", "").ifBlank { buildCountSummary(counts) }
        return BackupResult.Success(
            ParsedDatabaseSnapshot(
                schemaVersion = schemaVersion,
                tables = parsedTables,
                totalRecords = total,
                recordCountSummary = summary,
                backupScope = backupScope,
                ownerId = snapOwnerId,
                dairyId = snapDairyId
            )
        )
    }

    /**
     * Full-database atomic restore reserved exclusively for explicitly authorized ADMIN_FULL restores
     * (and backward-compatible low-level tests).
     */
    fun restoreSnapshotAtomically(
        database: OmkarDairyDatabase,
        snapshot: ParsedDatabaseSnapshot
    ): BackupResult<Int> {
        if (snapshot.backupScope == BackupScopeMode.OWNER_TENANT.name) {
            val oid = snapshot.ownerId ?: return BackupResult.Error(BackupError.ACCESS_DENIED, "Missing ownerId")
            val did = snapshot.dairyId ?: return BackupResult.Error(BackupError.ACCESS_DENIED, "Missing dairyId")
            return restoreOwnerSnapshotAtomically(database, snapshot, oid, did)
        }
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

            resyncSequencesAfterRestore(db, expectedOwnerId = null, expectedDairyId = null)

            db.setTransactionSuccessful()
        } catch (t: Throwable) {
            return BackupResult.Error(BackupError.INTEGRITY_FAILED, t.message ?: "Atomic restore aborted")
        } finally {
            db.endTransaction()
        }

        runCatching { database.invalidationTracker.refreshVersionsAsync() }
        return BackupResult.Success(insertedCount)
    }

    /**
     * Tenant-scoped atomic transactional restore for an authenticated Owner's dairy.
     * Deletes and re-inserts ONLY rows owned by (expectedOwnerId, expectedDairyId).
     * Preserves all other Owners, Admins, auth mappings, shared rate charts, and global tables.
     */
    fun restoreOwnerSnapshotAtomically(
        database: OmkarDairyDatabase,
        snapshot: ParsedDatabaseSnapshot,
        expectedOwnerId: Long,
        expectedDairyId: Long
    ): BackupResult<Int> {
        if (expectedOwnerId <= 0L || expectedDairyId <= 0L) {
            return BackupResult.Error(BackupError.ACCESS_DENIED, "Invalid owner/dairy restore scope")
        }
        if (snapshot.backupScope != BackupScopeMode.OWNER_TENANT.name ||
            snapshot.ownerId != expectedOwnerId ||
            snapshot.dairyId != expectedDairyId
        ) {
            return BackupResult.Error(
                BackupError.ACCESS_DENIED,
                "Snapshot scope does not match authenticated Owner ($expectedOwnerId) / Dairy ($expectedDairyId)"
            )
        }

        val db = database.openHelper.writableDatabase
        var insertedCount = 0

        db.beginTransaction()
        try {
            if (!ownerExists(db, expectedOwnerId)) {
                return BackupResult.Error(
                    BackupError.ACCESS_DENIED,
                    "Authenticated ownerId=$expectedOwnerId not found in database"
                )
            }

            // Re-verify all rows belong strictly to the expected owner/dairy before deleting anything
            for ((tableName, rows) in snapshot.tables) {
                if (tableName !in OWNER_TENANT_TABLE_SET && rows.isNotEmpty()) {
                    throw SecurityException("Forbidden table '$tableName' in Owner restore")
                }
                if (tableName in TABLES_WITH_DIRECT_OWNER_AND_DAIRY) {
                    for (row in rows) {
                        if (row.optLong("ownerId", -1L) != expectedOwnerId ||
                            row.optLong("dairyId", -1L) != expectedDairyId
                        ) {
                            throw SecurityException("Cross-tenant row blocked in $tableName")
                        }
                    }
                }
            }

            // Snapshot existing tenant IDs strictly belonging to this Owner/Dairy
            val existingCustomerIds = queryIdSet(
                db,
                "SELECT customerId FROM `customers` WHERE ownerId = ? AND dairyId = ?",
                arrayOf(expectedOwnerId, expectedDairyId)
            )
            val existingCollectionIds = queryIdSetByInClause(
                db,
                tableName = "milk_collections",
                idColumn = "collectionId",
                filterColumn = "customerId",
                ids = existingCustomerIds
            )
            val existingProductIds = queryIdSet(
                db,
                "SELECT productId FROM `feed_products` WHERE ownerId = ? AND dairyId = ?",
                arrayOf(expectedOwnerId, expectedDairyId)
            )
            val existingPurchaseIds = queryIdSet(
                db,
                "SELECT purchaseId FROM `feed_purchases` WHERE ownerId = ? AND dairyId = ?",
                arrayOf(expectedOwnerId, expectedDairyId)
            )
            val existingOrderIds = queryIdSet(
                db,
                "SELECT orderId FROM `feed_orders` WHERE ownerId = ? AND dairyId = ?",
                arrayOf(expectedOwnerId, expectedDairyId)
            )

            // Guard against customer_auth_mappings FK RESTRICT pointing to customers being removed:
            // preserve any existing customer_auth_mappings for this owner by removing only orphaned ones?
            // Note: SQLite enforces FK RESTRICT immediately on DELETE FROM customers if customer_auth_mappings
            // or customer_otp_challenges still reference a customerId being deleted.
            // We delete ONLY customer_otp_challenges for this tenant; for customer_auth_mappings, we temporarily
            // stash this tenant's mappings in memory and restore ONLY those whose customerId still exists after restore!
            val stashedCustomerAuthRows = exportRowsByInClause(
                db,
                tableName = "customer_auth_mappings",
                filterColumn = "customerId",
                ids = existingCustomerIds
            )
            deleteByInClause(db, "customer_otp_challenges", "customerId", existingCustomerIds)
            deleteByInClause(db, "customer_auth_mappings", "customerId", existingCustomerIds)

            // Delete ONLY this tenant's rows in reverse child-before-parent order
            for (tableName in OWNER_TENANT_BACKUP_TABLES_PARENT_FIRST.asReversed()) {
                when (tableName) {
                    "dairy_profiles",
                    "customers",
                    "customer_audit_logs",
                    "salary_slips",
                    "feed_products",
                    "feed_stock_movements",
                    "feed_purchases",
                    "feed_orders",
                    "feed_customer_payments",
                    "milk_sales",
                    "dairy_expenses",
                    "dairy_custom_expense_categories",
                    "dairy_incomes" -> {
                        db.execSQL(
                            "DELETE FROM `$tableName` WHERE ownerId = ? AND dairyId = ?",
                            arrayOf<Any>(expectedOwnerId, expectedDairyId)
                        )
                    }

                    "milk_collections",
                    "customer_ledger_transactions",
                    "customer_advances",
                    "advance_adjustments",
                    "ledger_audits",
                    "receipts",
                    "report_audits",
                    "audit_history",
                    "animal_feed_sales" -> deleteByInClause(db, tableName, "customerId", existingCustomerIds)

                    "application_activities" -> deleteApplicationActivitiesForTenant(
                        db,
                        customerIds = existingCustomerIds,
                        collectionIds = existingCollectionIds
                    )

                    "feed_purchase_items" -> deleteByTwoInClauses(
                        db,
                        tableName = "feed_purchase_items",
                        colA = "purchaseId",
                        idsA = existingPurchaseIds,
                        colB = "productId",
                        idsB = existingProductIds
                    )

                    "feed_order_items" -> deleteByTwoInClauses(
                        db,
                        tableName = "feed_order_items",
                        colA = "orderId",
                        idsA = existingOrderIds,
                        colB = "productId",
                        idsB = existingProductIds
                    )
                }
            }

            // Insert ONLY tenant snapshot rows in strict parent-before-child order
            val restoredCustomerIds = HashSet<Long>()
            for (tableName in OWNER_TENANT_BACKUP_TABLES_PARENT_FIRST) {
                val rows = snapshot.tables[tableName].orEmpty()
                for (rowObj in rows) {
                    val cv = jsonObjectToContentValues(rowObj)
                    val rowId = db.insert(tableName, SQLiteDatabase.CONFLICT_ABORT, cv)
                    if (rowId == -1L) {
                        throw IllegalStateException("Failed inserting tenant row into $tableName")
                    }
                    if (tableName == "customers") {
                        restoredCustomerIds.add(rowObj.getLong("customerId"))
                    }
                    insertedCount++
                }
            }

            // Re-insert existing tenant customer_auth_mappings for customers that still exist (never overwritten from backup!)
            for (i in 0 until stashedCustomerAuthRows.length()) {
                val mappingObj = stashedCustomerAuthRows.getJSONObject(i)
                val cid = mappingObj.optLong("customerId", -1L)
                val rowOwner = mappingObj.optLong("ownerId", -1L)
                val rowDairy = mappingObj.optLong("dairyId", -1L)
                if (cid in restoredCustomerIds && rowOwner == expectedOwnerId && rowDairy == expectedDairyId) {
                    val cv = jsonObjectToContentValues(mappingObj)
                    db.insert("customer_auth_mappings", SQLiteDatabase.CONFLICT_ABORT, cv)
                }
            }

            if (insertedCount != snapshot.totalRecords) {
                throw IllegalStateException(
                    "Tenant restore row count mismatch: expected=${snapshot.totalRecords}, actual=$insertedCount"
                )
            }

            resyncSequencesAfterRestore(
                db = db,
                expectedOwnerId = expectedOwnerId,
                expectedDairyId = expectedDairyId
            )

            db.setTransactionSuccessful()
        } catch (se: SecurityException) {
            return BackupResult.Error(BackupError.ACCESS_DENIED, se.message ?: "Cross-tenant restore blocked")
        } catch (t: Throwable) {
            return BackupResult.Error(BackupError.INTEGRITY_FAILED, t.message ?: "Tenant restore rolled back")
        } finally {
            db.endTransaction()
        }

        runCatching { database.invalidationTracker.refreshVersionsAsync() }
        return BackupResult.Success(insertedCount)
    }

    internal fun validateReferentialIntegrity(
        tables: Map<String, List<JSONObject>>,
        isOwnerScoped: Boolean = false,
        expectedOwnerId: Long? = null,
        expectedDairyId: Long? = null
    ): String? {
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

        if (!isOwnerScoped) {
            for (sub in tables["owner_subscriptions"].orEmpty()) {
                val ownerId = sub.optLong("ownerId", -1L)
                if (ownerId !in ownerIds) return "Orphan owner_subscription ownerId=$ownerId"
            }

            for (mapping in tables["owner_auth_mappings"].orEmpty()) {
                val ownerId = mapping.optLong("ownerId", -1L)
                if (ownerId !in ownerIds) return "Orphan owner_auth_mapping ownerId=$ownerId"
            }

            for (custMapping in tables["customer_auth_mappings"].orEmpty()) {
                val custId = custMapping.optLong("customerId", -1L)
                val ownerId = custMapping.optLong("ownerId", -1L)
                if (custId !in customerIds) return "Orphan customer_auth_mapping customerId=$custId"
                if (ownerId !in ownerIds) return "Orphan customer_auth_mapping ownerId=$ownerId"
            }

            for (entry in tables["rate_entries"].orEmpty()) {
                val chartId = entry.optLong("rateChartId", -1L)
                if (chartId !in rateChartIds) return "Orphan rate_entry rateChartId=$chartId"
            }
        }

        for (profile in tables["dairy_profiles"].orEmpty()) {
            val ownerId = profile.optLong("ownerId", -1L)
            val dairyId = profile.optLong("dairyId", -1L)
            if (isOwnerScoped) {
                if (ownerId != expectedOwnerId || dairyId != expectedDairyId) {
                    return "Invalid dairy_profile tenant scope ownerId=$ownerId dairyId=$dairyId"
                }
            } else if (ownerId !in ownerIds) {
                return "Orphan dairy_profile ownerId=$ownerId"
            }
        }

        for (collection in tables["milk_collections"].orEmpty()) {
            val custId = collection.optLong("customerId", -1L)
            if (custId !in customerIds) return "Orphan milk_collection customerId=$custId"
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

    private fun ownerExists(db: SupportSQLiteDatabase, ownerId: Long): Boolean {
        db.query("SELECT 1 FROM `owners` WHERE ownerId = ? LIMIT 1", arrayOf<Any>(ownerId)).use {
            return it.moveToFirst()
        }
    }

    private fun ownerAndDairyExist(db: SupportSQLiteDatabase, ownerId: Long, dairyId: Long): Boolean {
        if (!ownerExists(db, ownerId)) return false
        db.query(
            "SELECT 1 FROM `dairy_profiles` WHERE ownerId = ? AND dairyId = ? LIMIT 1",
            arrayOf<Any>(ownerId, dairyId)
        ).use {
            return it.moveToFirst()
        }
    }

    private fun queryIdSet(db: SupportSQLiteDatabase, sql: String, args: Array<Any>): Set<Long> {
        val result = LinkedHashSet<Long>()
        db.query(sql, args).use { c ->
            while (c.moveToNext()) {
                result.add(c.getLong(0))
            }
        }
        return result
    }

    private fun queryIdSetByInClause(
        db: SupportSQLiteDatabase,
        tableName: String,
        idColumn: String,
        filterColumn: String,
        ids: Set<Long>
    ): Set<Long> {
        if (ids.isEmpty()) return emptySet()
        val result = LinkedHashSet<Long>()
        ids.chunked(SQL_IN_CHUNK_SIZE).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            db.query(
                "SELECT `$idColumn` FROM `$tableName` WHERE `$filterColumn` IN ($placeholders)",
                chunk.map { it as Any }.toTypedArray()
            ).use { c ->
                while (c.moveToNext()) {
                    result.add(c.getLong(0))
                }
            }
        }
        return result
    }

    private fun exportTableRows(db: SupportSQLiteDatabase, tableName: String): JSONArray {
        return exportFilteredRows(db, "SELECT * FROM `$tableName`", emptyArray())
    }

    private fun exportFilteredRows(
        db: SupportSQLiteDatabase,
        sql: String,
        args: Array<Any>
    ): JSONArray {
        val arr = JSONArray()
        val cursor = if (args.isEmpty()) db.query(sql) else db.query(sql, args)
        cursor.use { c ->
            val colCount = c.columnCount
            while (c.moveToNext()) {
                arr.put(cursorRowToJson(c, colCount))
            }
        }
        return arr
    }

    private fun exportRowsByInClause(
        db: SupportSQLiteDatabase,
        tableName: String,
        filterColumn: String,
        ids: Set<Long>
    ): JSONArray {
        val arr = JSONArray()
        if (ids.isEmpty()) return arr
        ids.chunked(SQL_IN_CHUNK_SIZE).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            db.query(
                "SELECT * FROM `$tableName` WHERE `$filterColumn` IN ($placeholders)",
                chunk.map { it as Any }.toTypedArray()
            ).use { c ->
                val colCount = c.columnCount
                while (c.moveToNext()) {
                    arr.put(cursorRowToJson(c, colCount))
                }
            }
        }
        return arr
    }

    private fun exportRowsByTwoInClauses(
        db: SupportSQLiteDatabase,
        tableName: String,
        colA: String,
        idsA: Set<Long>,
        colB: String,
        idsB: Set<Long>
    ): JSONArray {
        val arr = JSONArray()
        if (idsA.isEmpty() || idsB.isEmpty()) return arr
        idsA.chunked(SQL_IN_CHUNK_SIZE / 2).forEach { chunkA ->
            idsB.chunked(SQL_IN_CHUNK_SIZE / 2).forEach { chunkB ->
                val phA = chunkA.joinToString(",") { "?" }
                val phB = chunkB.joinToString(",") { "?" }
                val args = (chunkA + chunkB).map { it as Any }.toTypedArray()
                db.query(
                    "SELECT * FROM `$tableName` WHERE `$colA` IN ($phA) AND `$colB` IN ($phB)",
                    args
                ).use { c ->
                    val colCount = c.columnCount
                    while (c.moveToNext()) {
                        arr.put(cursorRowToJson(c, colCount))
                    }
                }
            }
        }
        return arr
    }

    private fun exportApplicationActivitiesForTenant(
        db: SupportSQLiteDatabase,
        customerIds: Set<Long>,
        collectionIds: Set<Long>
    ): JSONArray {
        val arr = JSONArray()
        if (customerIds.isEmpty() && collectionIds.isEmpty()) return arr
        val seenIds = HashSet<Long>()
        if (customerIds.isNotEmpty()) {
            customerIds.chunked(SQL_IN_CHUNK_SIZE).forEach { chunk ->
                val ph = chunk.joinToString(",") { "?" }
                db.query(
                    "SELECT * FROM `application_activities` WHERE customerId IN ($ph)",
                    chunk.map { it as Any }.toTypedArray()
                ).use { c ->
                    val colCount = c.columnCount
                    val pkIdx = c.getColumnIndex("activityId")
                    while (c.moveToNext()) {
                        if (pkIdx < 0 || seenIds.add(c.getLong(pkIdx))) {
                            arr.put(cursorRowToJson(c, colCount))
                        }
                    }
                }
            }
        }
        if (collectionIds.isNotEmpty()) {
            collectionIds.chunked(SQL_IN_CHUNK_SIZE).forEach { chunk ->
                val ph = chunk.joinToString(",") { "?" }
                db.query(
                    "SELECT * FROM `application_activities` WHERE collectionId IN ($ph)",
                    chunk.map { it as Any }.toTypedArray()
                ).use { c ->
                    val colCount = c.columnCount
                    val pkIdx = c.getColumnIndex("activityId")
                    while (c.moveToNext()) {
                        if (pkIdx < 0 || seenIds.add(c.getLong(pkIdx))) {
                            arr.put(cursorRowToJson(c, colCount))
                        }
                    }
                }
            }
        }
        return arr
    }

    private fun deleteByInClause(
        db: SupportSQLiteDatabase,
        tableName: String,
        filterColumn: String,
        ids: Set<Long>
    ) {
        if (ids.isEmpty()) return
        ids.chunked(SQL_IN_CHUNK_SIZE).forEach { chunk ->
            val ph = chunk.joinToString(",") { "?" }
            db.execSQL(
                "DELETE FROM `$tableName` WHERE `$filterColumn` IN ($ph)",
                chunk.map { it as Any }.toTypedArray()
            )
        }
    }

    private fun deleteByTwoInClauses(
        db: SupportSQLiteDatabase,
        tableName: String,
        colA: String,
        idsA: Set<Long>,
        colB: String,
        idsB: Set<Long>
    ) {
        if (idsA.isEmpty() || idsB.isEmpty()) return
        idsA.chunked(SQL_IN_CHUNK_SIZE / 2).forEach { chunkA ->
            idsB.chunked(SQL_IN_CHUNK_SIZE / 2).forEach { chunkB ->
                val phA = chunkA.joinToString(",") { "?" }
                val phB = chunkB.joinToString(",") { "?" }
                val args = (chunkA + chunkB).map { it as Any }.toTypedArray()
                db.execSQL(
                    "DELETE FROM `$tableName` WHERE `$colA` IN ($phA) AND `$colB` IN ($phB)",
                    args
                )
            }
        }
    }

    private fun deleteApplicationActivitiesForTenant(
        db: SupportSQLiteDatabase,
        customerIds: Set<Long>,
        collectionIds: Set<Long>
    ) {
        deleteByInClause(db, "application_activities", "customerId", customerIds)
        deleteByInClause(db, "application_activities", "collectionId", collectionIds)
    }

    private fun cursorRowToJson(c: Cursor, colCount: Int): JSONObject {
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
        return obj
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

    /**
     * Monotonically advances sequence counters above restored document numbers so subsequent
     * inserts on a fresh device or after restore never collide with restored codes/numbers.
     */
    private fun resyncSequencesAfterRestore(
        db: SupportSQLiteDatabase,
        expectedOwnerId: Long?,
        expectedDairyId: Long?
    ) {
        // 1. customer_sequences (seqId = 1)
        var maxCustomerSeq = 0L
        db.query("SELECT customerId, customerCode FROM `customers`").use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val codeSuffix = c.getString(1)?.substringAfterLast('-')?.toLongOrNull() ?: 0L
                maxCustomerSeq = maxOf(maxCustomerSeq, id, codeSuffix)
            }
        }
        if (maxCustomerSeq > 0L) {
            upsertMaxSequenceLongPk(db, "customer_sequences", "seqId", 1L, maxCustomerSeq)
        }

        // 2. receipt_sequences (key = "<prefix>-<year>")
        val receiptMaxByKey = HashMap<String, Long>()
        db.query("SELECT receiptNumber FROM `receipts`").use { c ->
            while (c.moveToNext()) {
                val num = c.getString(0) ?: continue
                val key = num.substringBeforeLast('-', missingDelimiterValue = "")
                val suffix = num.substringAfterLast('-', missingDelimiterValue = "").toLongOrNull() ?: continue
                if (key.isNotBlank() && suffix > 0L) {
                    receiptMaxByKey[key] = maxOf(receiptMaxByKey[key] ?: 0L, suffix)
                }
            }
        }
        for ((key, maxVal) in receiptMaxByKey) {
            upsertMaxSequenceStringPk(db, "receipt_sequences", key, maxVal)
        }

        // 3. feed_sequences (key = "<ownerId>_FEED-P" or "<ownerId>_<prefix>-<year>")
        val feedMaxByKey = HashMap<String, Long>()
        val ownerFilterSql = if (expectedOwnerId != null) " WHERE ownerId = ?" else ""
        val ownerFilterArgs = if (expectedOwnerId != null) arrayOf<Any>(expectedOwnerId) else emptyArray()

        db.query("SELECT ownerId, productCode FROM `feed_products`$ownerFilterSql", ownerFilterArgs).use { c ->
            while (c.moveToNext()) {
                val oid = c.getLong(0)
                val suffix = c.getString(1)?.substringAfterLast('-')?.toLongOrNull() ?: continue
                val key = "${oid}_FEED-P"
                feedMaxByKey[key] = maxOf(feedMaxByKey[key] ?: 0L, suffix)
            }
        }
        val feedDocTables = listOf(
            "feed_purchases" to "purchaseNumber",
            "feed_orders" to "orderNumber",
            "feed_customer_payments" to "paymentNumber"
        )
        for ((table, col) in feedDocTables) {
            db.query("SELECT ownerId, `$col` FROM `$table`$ownerFilterSql", ownerFilterArgs).use { c ->
                while (c.moveToNext()) {
                    val oid = c.getLong(0)
                    val num = c.getString(1) ?: continue
                    val prefixAndYear = num.substringBeforeLast('-', missingDelimiterValue = "")
                    val suffix = num.substringAfterLast('-', missingDelimiterValue = "").toLongOrNull() ?: continue
                    if (prefixAndYear.isNotBlank() && suffix > 0L) {
                        val key = "${oid}_$prefixAndYear"
                        feedMaxByKey[key] = maxOf(feedMaxByKey[key] ?: 0L, suffix)
                    }
                }
            }
        }
        for ((key, maxVal) in feedMaxByKey) {
            upsertMaxSequenceStringPk(db, "feed_sequences", key, maxVal)
        }

        // 4. finance_sequences (key = "<EXP|INC>_<dairyId>_<year>")
        val financeMaxByKey = HashMap<String, Long>()
        val dairyFilterSql = if (expectedDairyId != null) " WHERE dairyId = ?" else ""
        val dairyFilterArgs = if (expectedDairyId != null) arrayOf<Any>(expectedDairyId) else emptyArray()
        val financeDocTables = listOf(
            "dairy_expenses" to "expenseNumber",
            "dairy_incomes" to "incomeNumber"
        )
        for ((table, col) in financeDocTables) {
            db.query("SELECT dairyId, `$col` FROM `$table`$dairyFilterSql", dairyFilterArgs).use { c ->
                while (c.moveToNext()) {
                    val did = c.getLong(0)
                    val num = c.getString(1) ?: continue
                    val parts = num.split('-')
                    if (parts.size >= 3) {
                        val prefix = parts[0]
                        val year = parts[1]
                        val suffix = parts.last().toLongOrNull() ?: continue
                        if (prefix.isNotBlank() && year.length == 4 && suffix > 0L) {
                            val key = "${prefix}_${did}_$year"
                            financeMaxByKey[key] = maxOf(financeMaxByKey[key] ?: 0L, suffix)
                        }
                    }
                }
            }
        }
        for ((key, maxVal) in financeMaxByKey) {
            upsertMaxSequenceStringPk(db, "finance_sequences", key, maxVal)
        }
    }

    private fun upsertMaxSequenceLongPk(
        db: SupportSQLiteDatabase,
        tableName: String,
        pkColumn: String,
        pkValue: Long,
        minLastNumber: Long
    ) {
        var existing = 0L
        db.query("SELECT lastNumber FROM `$tableName` WHERE `$pkColumn` = ? LIMIT 1", arrayOf<Any>(pkValue)).use { c ->
            if (c.moveToFirst()) existing = c.getLong(0)
        }
        if (minLastNumber > existing) {
            val cv = ContentValues().apply {
                put(pkColumn, pkValue)
                put("lastNumber", minLastNumber)
            }
            db.insert(tableName, SQLiteDatabase.CONFLICT_REPLACE, cv)
        }
    }

    private fun upsertMaxSequenceStringPk(
        db: SupportSQLiteDatabase,
        tableName: String,
        sequenceKey: String,
        minLastNumber: Long
    ) {
        var existing = 0L
        db.query("SELECT lastNumber FROM `$tableName` WHERE sequenceKey = ? LIMIT 1", arrayOf<Any>(sequenceKey)).use { c ->
            if (c.moveToFirst()) existing = c.getLong(0)
        }
        if (minLastNumber > existing) {
            val cv = ContentValues().apply {
                put("sequenceKey", sequenceKey)
                put("lastNumber", minLastNumber)
            }
            db.insert(tableName, SQLiteDatabase.CONFLICT_REPLACE, cv)
        }
    }

    private const val SQL_IN_CHUNK_SIZE = 400
}
