package com.omkar.dairy.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.FeedCustomerPaymentEntity
import com.omkar.dairy.data.entity.FeedOrderEntity
import com.omkar.dairy.data.entity.FeedOrderItemEntity
import com.omkar.dairy.data.entity.FeedProductEntity
import com.omkar.dairy.data.entity.FeedPurchaseEntity
import com.omkar.dairy.data.entity.FeedPurchaseItemEntity
import com.omkar.dairy.data.entity.FeedSequenceEntity
import com.omkar.dairy.data.entity.FeedStockMovementEntity
import com.omkar.dairy.data.entity.LedgerAuditEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.local.SessionState
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.data.receipt.FeedPdfGenerator
import com.omkar.dairy.data.receipt.ReportPdfGenerator
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditHistoryRecord
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.FeedCategory
import com.omkar.dairy.domain.model.FeedCustomerLedgerDetail
import com.omkar.dairy.domain.model.FeedCustomerPayment
import com.omkar.dairy.domain.model.FeedCustomerSummary
import com.omkar.dairy.domain.model.FeedDashboardStats
import com.omkar.dairy.domain.model.FeedError
import com.omkar.dairy.domain.model.FeedMovementType
import com.omkar.dairy.domain.model.FeedOrder
import com.omkar.dairy.domain.model.FeedOrderStatus
import com.omkar.dairy.domain.model.FeedPaymentStatus
import com.omkar.dairy.domain.model.FeedProduct
import com.omkar.dairy.domain.model.FeedPurchase
import com.omkar.dairy.domain.model.FeedPurchaseLineInput
import com.omkar.dairy.domain.model.FeedPurchasePaymentStatus
import com.omkar.dairy.domain.model.FeedPurchaseStatus
import com.omkar.dairy.domain.model.FeedSupplierSummary
import com.omkar.dairy.domain.model.FeedReportData
import com.omkar.dairy.domain.model.FeedReportFilter
import com.omkar.dairy.domain.model.FeedReportType
import com.omkar.dairy.domain.model.FeedResult
import com.omkar.dairy.domain.model.FeedSaleLineInput
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedStockMovement
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.ReceiptError
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.domain.model.ReceiptResult
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.repository.AnimalFeedRepository
import com.omkar.dairy.domain.repository.ReceiptRepository
import com.omkar.dairy.domain.usecase.AnimalFeedValidation
import com.omkar.dairy.domain.usecase.LedgerValidation
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.math.BigDecimal
import java.util.Calendar
import java.util.Locale

private const val SOURCE_TYPE_FEED_ORDER_DUES = "FEED_ORDER_DUES"
private const val SOURCE_TYPE_FEED_ORDER_ADJUSTMENT = "FEED_ORDER_ADJUSTMENT"

@OptIn(ExperimentalCoroutinesApi::class)
class AnimalFeedRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val sessionPreferences: SessionPreferences? = null,
    private val receiptRepository: ReceiptRepository? = null,
    private val context: Context? = null
) : AnimalFeedRepository {

    private val feedDao = database.animalFeedDao()
    private val ownerDao = database.ownerDao()
    private val dairyProfileDao = database.dairyProfileDao()
    private val customerDao = database.customerDao()
    private val ledgerDao = database.customerLedgerDao()
    private val ledgerAuditDao = database.ledgerAuditDao()
    private val activityDao = database.applicationActivityDao()
    private val auditHistoryDao = database.auditHistoryDao()
    private val legacyFeedDao = database.animalFeedSaleDao()

    private val resolvedReceiptRepository: ReceiptRepository? by lazy {
        receiptRepository ?: context?.applicationContext?.let { ReceiptRepositoryImpl(it, database) }
    }

    private data class TenantScope(
        val ownerId: Long,
        val dairyId: Long,
        val actorName: String
    )

    private fun normalizeName(raw: String): String =
        raw.trim().lowercase(Locale.US).replace(Regex("\\s+"), " ")

    private suspend fun resolveOwnerTenantForRead(session: SessionState?): Pair<Long, Long>? {
        if (sessionPreferences != null) {
            val s = session ?: sessionPreferences.getSessionState()
            if (s.isLoggedIn && s.role == SessionRole.OWNER && s.ownerId != null) {
                val oid = s.ownerId
                val did = s.dairyId ?: dairyProfileDao.getDairyProfileByOwnerId(oid)?.dairyId ?: oid
                return oid to did
            }
            if (s.isLoggedIn && (s.role == SessionRole.ADMIN || s.role == SessionRole.CUSTOMER)) {
                return null
            }
            return null
        }
        val owner = ownerDao.getOwner() ?: return null
        val dairyId = dairyProfileDao.getDairyProfileByOwnerId(owner.ownerId)?.dairyId ?: owner.ownerId
        return owner.ownerId to dairyId
    }

    private fun observeTenantScope(): Flow<Pair<Long, Long>?> {
        if (sessionPreferences == null) {
            return ownerDao.observeOwner().flatMapLatest { owner ->
                if (owner == null) {
                    flowOf(null)
                } else {
                    dairyProfileDao.observeDairyProfileByOwnerId(owner.ownerId).map { dp ->
                        owner.ownerId to (dp?.dairyId ?: owner.ownerId)
                    }
                }
            }
        }
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            if (session.isLoggedIn && session.role == SessionRole.OWNER && session.ownerId != null) {
                val oid = session.ownerId
                if (session.dairyId != null) {
                    flowOf(oid to session.dairyId)
                } else {
                    dairyProfileDao.observeDairyProfileByOwnerId(oid).map { dp ->
                        oid to (dp?.dairyId ?: oid)
                    }
                }
            } else {
                flowOf(null)
            }
        }
    }

    private suspend fun requireActiveOwnerTenantForWrite(): TenantScope? {
        val ownerEntity = if (sessionPreferences != null) {
            val check = SecurityCoordinator.validateCurrentOwnerSession(
                database = database,
                sessionPreferences = sessionPreferences,
                featureName = "animal_feed_write",
                recordAuditOnFailure = true
            )
            if (check !is SecurityCoordinator.LocalSessionValidationResult.Valid) {
                return null
            }
            check.owner
        } else {
            ownerDao.getOwner() ?: return null
        }
        val dairyId = dairyProfileDao.getDairyProfileByOwnerId(ownerEntity.ownerId)?.dairyId
            ?: ownerEntity.ownerId
        return TenantScope(
            ownerId = ownerEntity.ownerId,
            dairyId = dairyId,
            actorName = ownerEntity.ownerName.ifBlank { "Dairy Owner" }
        )
    }

    // --- Reactive Observations ---

    override fun observeProducts(): Flow<List<FeedProduct>> {
        return observeTenantScope().flatMapLatest { scope ->
            if (scope == null) flowOf(emptyList())
            else feedDao.observeProducts(scope.first, scope.second).map { rows -> rows.map { it.toDomain() } }
        }
    }

    override fun observeDashboardStats(todayIso: String, monthPrefix: String): Flow<FeedDashboardStats> {
        return observeTenantScope().flatMapLatest { scope ->
            if (scope == null) {
                flowOf(FeedDashboardStats())
            } else {
                combine(
                    observeProducts(),
                    observePurchases(),
                    observeOrders(),
                    observeCustomerSummaries()
                ) { products, purchases, orders, customerSummaries ->
                    val completedOrders = orders.filter { it.status == FeedOrderStatus.COMPLETED }
                    val completedPurchases = purchases.filter { it.status == FeedPurchaseStatus.COMPLETED }
                    val todaySales = completedOrders
                        .filter { it.saleDate == todayIso }
                        .fold(AnimalFeedValidation.ZERO) { acc, o -> acc.add(o.totalAmount) }
                    val monthlySales = completedOrders
                        .filter { it.saleDate.startsWith(monthPrefix) }
                        .fold(AnimalFeedValidation.ZERO) { acc, o -> acc.add(o.totalAmount) }
                    val totalPurchasedQty = AnimalFeedValidation.roundStock3(
                        completedPurchases.sumOf { p -> p.items.sumOf { it.quantity } }
                    )
                    val totalSoldQty = AnimalFeedValidation.roundStock3(
                        completedOrders.sumOf { o -> o.items.sumOf { it.quantity } }
                    )
                    val totalAvailableStockQty = AnimalFeedValidation.roundStock3(
                        products.filter { it.isActive }.sumOf { it.stockQuantity.coerceAtLeast(0.0) }
                    )
                    val supplierSummaries = completedPurchases
                        .groupBy { it.supplierName.trim().lowercase() }
                        .values
                        .map { group ->
                            val latest = group.maxByOrNull { it.purchaseDate + "|" + it.createdAt }
                            FeedSupplierSummary(
                                supplierName = latest?.supplierName ?: group.first().supplierName,
                                supplierMobile = group.firstNotNullOfOrNull { it.supplierMobile?.takeIf { m -> m.isNotBlank() } },
                                purchaseCount = group.size,
                                totalPurchasedAmount = AnimalFeedValidation.scale2(
                                    group.fold(AnimalFeedValidation.ZERO) { acc, p -> acc.add(p.totalAmount) }
                                ),
                                totalPaidAmount = AnimalFeedValidation.scale2(
                                    group.fold(AnimalFeedValidation.ZERO) { acc, p -> acc.add(p.paidAmount) }
                                ),
                                outstandingAmount = AnimalFeedValidation.scale2(
                                    group.fold(AnimalFeedValidation.ZERO) { acc, p -> acc.add(p.pendingAmount) }
                                ),
                                lastPurchaseDate = latest?.purchaseDate
                            )
                        }
                        .sortedByDescending { it.outstandingAmount }
                    FeedDashboardStats(
                        totalProducts = products.size,
                        activeProducts = products.count { it.isActive },
                        lowStockCount = products.count { it.isLowStock },
                        totalInventoryValue = AnimalFeedValidation.computeInventoryValue(products),
                        totalCustomerOutstanding = AnimalFeedValidation.scale2(
                            customerSummaries.fold(AnimalFeedValidation.ZERO) { acc, c ->
                                acc.add(c.outstandingDueAmount)
                            }
                        ),
                        totalSupplierPayable = AnimalFeedValidation.computeSupplierPayable(purchases),
                        todayFeedSales = AnimalFeedValidation.scale2(todaySales),
                        monthlyFeedSales = AnimalFeedValidation.scale2(monthlySales),
                        totalPurchasedQty = totalPurchasedQty,
                        totalSoldQty = totalSoldQty,
                        totalAvailableStockQty = totalAvailableStockQty,
                        supplierSummaries = supplierSummaries
                    )
                }
            }
        }
    }

    override fun observeStockMovements(productId: Long?, limit: Int): Flow<List<FeedStockMovement>> {
        return observeTenantScope().flatMapLatest { scope ->
            if (scope == null) flowOf(emptyList())
            else feedDao.observeStockMovements(scope.first, scope.second, productId, limit)
                .map { rows -> rows.map { it.toDomain() } }
        }
    }

    override fun observePurchases(): Flow<List<FeedPurchase>> {
        return observeTenantScope().flatMapLatest { scope ->
            if (scope == null) {
                flowOf(emptyList())
            } else {
                combine(
                    feedDao.observePurchases(scope.first, scope.second),
                    feedDao.observeAllPurchaseItems(scope.first, scope.second)
                ) { purchases, items ->
                    val grouped = items.groupBy { it.purchaseId }
                    purchases.map { p ->
                        p.toDomain(grouped[p.purchaseId].orEmpty().map { it.toDomain() })
                    }
                }
            }
        }
    }

    override fun observeOrders(): Flow<List<FeedOrder>> {
        return observeTenantScope().flatMapLatest { scope ->
            if (scope == null) {
                flowOf(emptyList())
            } else {
                combine(
                    feedDao.observeOrders(scope.first, scope.second),
                    feedDao.observeAllOrderItems(scope.first, scope.second)
                ) { orders, items ->
                    val grouped = items.groupBy { it.orderId }
                    orders.map { o ->
                        o.toDomain(grouped[o.orderId].orEmpty().map { it.toDomain() })
                    }
                }
            }
        }
    }

    override fun observeCustomerFeedPayments(customerId: Long?): Flow<List<FeedCustomerPayment>> {
        return observeTenantScope().flatMapLatest { scope ->
            if (scope == null) flowOf(emptyList())
            else feedDao.observePayments(scope.first, scope.second, customerId)
                .map { rows -> rows.map { it.toDomain() } }
        }
    }

    override fun observeCustomerSummaries(): Flow<List<FeedCustomerSummary>> {
        return observeTenantScope().flatMapLatest { scope ->
            if (scope == null) {
                flowOf(emptyList())
            } else {
                combine(
                    customerDao.observeAllCustomers(),
                    observeOrders(),
                    observeCustomerFeedPayments(null),
                    legacyFeedDao.observeAllActive()
                ) { custEntities, orders, payments, legacyEntities ->
                    val ownerCusts = custEntities
                        .filter { it.ownerId == scope.first && !it.isDeleted }
                        .map { it.toLedgerCustomerDomain() }
                    val ownerCustIds = ownerCusts.map { it.customerId }.toSet()
                    val legacy = legacyEntities
                        .filter { it.customerId in ownerCustIds }
                        .map { it.toLegacyFeedDomain() }
                    AnimalFeedValidation.computeCustomerSummaries(ownerCusts, orders, payments, legacy)
                }
            }
        }
    }

    override fun observeCustomerLedgerDetail(customerId: Long): Flow<FeedCustomerLedgerDetail?> {
        return observeTenantScope().flatMapLatest { scope ->
            if (scope == null) {
                flowOf(null)
            } else {
                combine(
                    customerDao.observeCustomerById(customerId),
                    observeOrders(),
                    observeCustomerFeedPayments(customerId),
                    legacyFeedDao.observeAllActive()
                ) { custEntity, allOrders, payments, legacyEntities ->
                    if (custEntity == null || custEntity.isDeleted || custEntity.ownerId != scope.first) {
                        return@combine null
                    }
                    buildCustomerDetail(custEntity, allOrders, payments, legacyEntities)
                }
            }
        }
    }

    override fun observeMyCustomerFeedLedgerDetail(): Flow<FeedCustomerLedgerDetail?> {
        val sp = sessionPreferences ?: return flowOf(null)
        return sp.sessionStateFlow.flatMapLatest { session ->
            val cid = if (session.isLoggedIn && session.role == SessionRole.CUSTOMER) session.customerId else null
            if (cid == null) {
                flowOf(null)
            } else {
                combine(
                    customerDao.observeCustomerById(cid),
                    feedDao.observeOrdersForCustomer(cid),
                    feedDao.observeOrderItemsForCustomer(cid),
                    feedDao.observePaymentsForCustomer(cid),
                    legacyFeedDao.observeAllActive()
                ) { custEntity, orderEntities, orderItems, paymentEntities, legacyEntities ->
                    if (custEntity == null || custEntity.isDeleted) return@combine null
                    val itemsByOrder = orderItems.groupBy { it.orderId }
                    val orders = orderEntities.map { o ->
                        o.toDomain(itemsByOrder[o.orderId].orEmpty().map { it.toDomain() })
                    }
                    val payments = paymentEntities.map { it.toDomain() }
                    buildCustomerDetail(custEntity, orders, payments, legacyEntities)
                }
            }
        }
    }

    override fun observeFeedAuditHistory(limit: Int): Flow<List<AuditHistoryRecord>> {
        return auditHistoryDao.observeFilteredAudits(
            startDate = "",
            endDate = "",
            moduleFilter = AuditModule.ANIMAL_FEED.name,
            actionFilter = "ALL",
            recordIdFilter = "",
            query = "",
            limit = limit
        ).map { rows -> rows.map { it.toFeedAuditRecord() } }
    }

    private fun buildCustomerDetail(
        custEntity: CustomerEntity,
        orders: List<FeedOrder>,
        payments: List<FeedCustomerPayment>,
        legacyEntities: List<com.omkar.dairy.data.entity.AnimalFeedSaleEntity>
    ): FeedCustomerLedgerDetail {
        val customer = custEntity.toLedgerCustomerDomain()
        val custOrders = orders.filter { it.customerId == customer.customerId }
        val custPayments = payments.filter { it.customerId == customer.customerId }
        val custLegacy = legacyEntities
            .filter { it.customerId == customer.customerId && it.isDeleted == 0 }
            .map { it.toLegacyFeedDomain() }
        val summary = AnimalFeedValidation.computeCustomerSummaries(
            customers = listOf(customer),
            orders = custOrders,
            payments = custPayments,
            legacySales = custLegacy
        ).first()
        val entries = AnimalFeedValidation.buildCustomerLedgerEntries(
            orders = custOrders,
            payments = custPayments,
            legacySales = custLegacy
        )
        return FeedCustomerLedgerDetail(
            summary = summary,
            orders = custOrders,
            payments = custPayments,
            legacySales = custLegacy,
            entries = entries
        )
    }

    // --- Sequence Allocator ---

    private suspend fun nextSequenceNumberLocked(
        ownerId: Long,
        prefix: String,
        padLength: Int,
        includeYear: Boolean,
        nowMillis: Long
    ): String {
        val yearPart = if (includeYear) {
            val cal = Calendar.getInstance(Locale.US).apply { timeInMillis = nowMillis }
            "-${cal.get(Calendar.YEAR)}"
        } else ""
        val key = "${ownerId}_${prefix}${yearPart}"
        val next = (feedDao.getSequence(key)?.lastNumber ?: 0L) + 1L
        feedDao.upsertSequence(FeedSequenceEntity(sequenceKey = key, lastNumber = next))
        return if (includeYear) {
            "${prefix}${yearPart}-${next.toString().padStart(padLength, '0')}"
        } else {
            "${prefix}-${next.toString().padStart(padLength, '0')}"
        }
    }

    // --- Product CRUD ---

    override suspend fun saveProduct(
        productId: Long?,
        productName: String,
        category: FeedCategory,
        unit: FeedUnit,
        purchasePrice: BigDecimal,
        sellingPrice: BigDecimal,
        openingStock: Double,
        lowStockThreshold: Double,
        isActive: Boolean,
        supplierName: String?,
        remarks: String?
    ): FeedResult<FeedProduct> = withContext(Dispatchers.IO) {
        val tenant = requireActiveOwnerTenantForWrite()
            ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)

        val cleanName = productName.trim().replace(Regex("\\s+"), " ")
        val err = AnimalFeedValidation.validateProductInput(
            productName = cleanName,
            purchasePrice = purchasePrice,
            sellingPrice = sellingPrice,
            stockQuantity = openingStock,
            lowStockThreshold = lowStockThreshold
        )
        if (err != null) return@withContext FeedResult.Failure(err)

        val normalized = normalizeName(cleanName)
        val pPriceStr = AnimalFeedValidation.scale2(purchasePrice).toPlainString()
        val sPriceStr = AnimalFeedValidation.scale2(sellingPrice).toPlainString()
        val cleanSupplier = supplierName?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

        try {
            val now = System.currentTimeMillis()
            val today = DateTimeFormatterUtil.todayIsoDate(now)
            database.withTransaction {
                val duplicate = feedDao.findProductByNormalizedName(tenant.ownerId, normalized)
                if (duplicate != null && duplicate.productId != productId) {
                    return@withTransaction FeedResult.Failure(FeedError.DUPLICATE_PRODUCT_NAME)
                }

                if (productId == null) {
                    val code = nextSequenceNumberLocked(tenant.ownerId, "FEED-P", 4, false, now)
                    val roundedStock = AnimalFeedValidation.roundStock3(openingStock)
                    val entity = FeedProductEntity(
                        ownerId = tenant.ownerId,
                        dairyId = tenant.dairyId,
                        productCode = code,
                        productName = cleanName,
                        normalizedName = normalized,
                        category = category.name,
                        unit = unit.name,
                        purchasePrice = pPriceStr,
                        sellingPrice = sPriceStr,
                        stockQuantity = roundedStock,
                        lowStockThreshold = AnimalFeedValidation.roundStock3(lowStockThreshold),
                        isActive = isActive,
                        supplierName = cleanSupplier,
                        remarks = cleanRemarks,
                        isDeleted = false,
                        createdAt = now,
                        updatedAt = now,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("FPROD")
                    )
                    val newId = feedDao.insertProduct(entity)
                    val saved = entity.copy(productId = newId)
                    SyncQueueEnqueuer.enqueueFeedProduct(database, saved, "CREATE", now)

                    if (roundedStock > 0.0) {
                        val mov = FeedStockMovementEntity(
                            ownerId = tenant.ownerId,
                            dairyId = tenant.dairyId,
                            productId = newId,
                            productNameSnapshot = cleanName,
                            unitSnapshot = unit.name,
                            movementType = FeedMovementType.ADJUSTMENT_IN.name,
                            quantityDelta = roundedStock,
                            stockAfter = roundedStock,
                            unitCost = pPriceStr,
                            referenceType = "OPENING_STOCK",
                            referenceId = newId,
                            remarks = cleanRemarks ?: "Opening stock",
                            actorName = tenant.actorName,
                            movementDate = today,
                            createdAt = now,
                            recordVersion = 1,
                            syncStatus = SyncRecordStatus.PENDING.name,
                            syncUuid = SyncQueueEnqueuer.newSyncUuid("FMOV")
                        )
                        val movId = feedDao.insertStockMovement(mov)
                        SyncQueueEnqueuer.enqueueFeedStockMovement(database, mov.copy(movementId = movId), saved.productCode, saved.syncUuid, "CREATE", now)
                    }

                    recordFeedAuditLocked(
                        action = AuditActionType.ANIMAL_FEED_PRODUCT_SAVED,
                        recordId = "FEED_PROD_$newId",
                        recordTitle = "$code - $cleanName",
                        previousValue = null,
                        newValue = "$cleanName | ${unit.name} | ₹$sPriceStr | Stock $roundedStock",
                        diffSummary = "Created feed product $code ($cleanName)",
                        remarks = cleanRemarks,
                        actorName = tenant.actorName,
                        now = now
                    )
                    FeedResult.Success(saved.toDomain())
                } else {
                    val existing = feedDao.getProductById(productId)
                        ?: return@withTransaction FeedResult.Failure(FeedError.PRODUCT_NOT_FOUND)
                    if (existing.ownerId != tenant.ownerId || existing.dairyId != tenant.dairyId) {
                        return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                    }
                    val updated = existing.copy(
                        productName = cleanName,
                        normalizedName = normalized,
                        category = category.name,
                        unit = unit.name,
                        purchasePrice = pPriceStr,
                        sellingPrice = sPriceStr,
                        lowStockThreshold = AnimalFeedValidation.roundStock3(lowStockThreshold),
                        isActive = isActive,
                        supplierName = cleanSupplier,
                        remarks = cleanRemarks,
                        updatedAt = now,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FPROD") }
                    )
                    feedDao.updateProduct(updated)
                    SyncQueueEnqueuer.enqueueFeedProduct(database, updated, "UPDATE", now)
                    recordFeedAuditLocked(
                        action = AuditActionType.ANIMAL_FEED_PRODUCT_SAVED,
                        recordId = "FEED_PROD_${updated.productId}",
                        recordTitle = "${updated.productCode} - $cleanName",
                        previousValue = "${existing.productName} | ₹${existing.sellingPrice}",
                        newValue = "$cleanName | ₹$sPriceStr | Active=$isActive",
                        diffSummary = "Updated feed product ${updated.productCode}",
                        remarks = cleanRemarks,
                        actorName = tenant.actorName,
                        now = now
                    )
                    FeedResult.Success(updated.toDomain())
                }
            }.also { if (it is FeedResult.Success) SyncScheduler.enqueueImmediateSync(context) }
        } catch (_: Throwable) {
            FeedResult.Failure(FeedError.DATABASE_ERROR)
        }
    }

    override suspend fun toggleProductActive(productId: Long, active: Boolean): FeedResult<Unit> =
        withContext(Dispatchers.IO) {
            val tenant = requireActiveOwnerTenantForWrite()
                ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
            try {
                val now = System.currentTimeMillis()
                database.withTransaction {
                    val existing = feedDao.getProductById(productId)
                        ?: return@withTransaction FeedResult.Failure(FeedError.PRODUCT_NOT_FOUND)
                    if (existing.ownerId != tenant.ownerId || existing.dairyId != tenant.dairyId) {
                        return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                    }
                    val updated = existing.copy(
                        isActive = active,
                        updatedAt = now,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FPROD") }
                    )
                    feedDao.updateProduct(updated)
                    SyncQueueEnqueuer.enqueueFeedProduct(database, updated, "UPDATE", now)
                    recordFeedAuditLocked(
                        action = AuditActionType.ANIMAL_FEED_PRODUCT_SAVED,
                        recordId = "FEED_PROD_$productId",
                        recordTitle = "${existing.productCode} - ${existing.productName}",
                        previousValue = "isActive=${existing.isActive}",
                        newValue = "isActive=$active",
                        diffSummary = "Toggled product active=$active for ${existing.productName}",
                        remarks = null,
                        actorName = tenant.actorName,
                        now = now
                    )
                    FeedResult.Success(Unit)
                }.also { if (it is FeedResult.Success) SyncScheduler.enqueueImmediateSync(context) }
            } catch (_: Throwable) {
                FeedResult.Failure(FeedError.DATABASE_ERROR)
            }
        }

    override suspend fun deleteProductIfUnused(productId: Long): FeedResult<Unit> =
        withContext(Dispatchers.IO) {
            val tenant = requireActiveOwnerTenantForWrite()
                ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
            try {
                database.withTransaction {
                    val existing = feedDao.getProductById(productId)
                        ?: return@withTransaction FeedResult.Failure(FeedError.PRODUCT_NOT_FOUND)
                    if (existing.ownerId != tenant.ownerId || existing.dairyId != tenant.dairyId) {
                        return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                    }
                    val refs = feedDao.countPurchaseItemsForProduct(productId) +
                        feedDao.countOrderItemsForProduct(productId) +
                        feedDao.countMovementsForProduct(productId)
                    if (refs > 0) {
                        return@withTransaction FeedResult.Failure(FeedError.PRODUCT_HAS_DEPENDENCIES)
                    }
                    feedDao.deleteProductPermanently(productId)
                    FeedResult.Success(Unit)
                }
            } catch (_: Throwable) {
                FeedResult.Failure(FeedError.DATABASE_ERROR)
            }
        }

    // --- Stock Management ---

    override suspend fun adjustStock(
        productId: Long,
        movementType: FeedMovementType,
        quantity: Double,
        unitCost: BigDecimal?,
        movementDate: String,
        remarks: String?
    ): FeedResult<FeedProduct> = withContext(Dispatchers.IO) {
        val tenant = requireActiveOwnerTenantForWrite()
            ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)

        if (!DateTimeFormatterUtil.isValidIsoDate(movementDate)) {
            return@withContext FeedResult.Failure(FeedError.INVALID_DATE)
        }
        if (quantity <= 0.0 || (unitCost != null && unitCost < BigDecimal.ZERO)) {
            return@withContext FeedResult.Failure(FeedError.INVALID_STOCK_ADJUSTMENT)
        }
        if (movementType != FeedMovementType.ADJUSTMENT_IN &&
            movementType != FeedMovementType.ADJUSTMENT_OUT &&
            movementType != FeedMovementType.RETURN_IN
        ) {
            return@withContext FeedResult.Failure(FeedError.INVALID_STOCK_ADJUSTMENT)
        }

        val delta = when (movementType) {
            FeedMovementType.ADJUSTMENT_OUT -> -AnimalFeedValidation.roundStock3(quantity)
            FeedMovementType.ADJUSTMENT_IN, FeedMovementType.RETURN_IN -> AnimalFeedValidation.roundStock3(quantity)
            else -> return@withContext FeedResult.Failure(FeedError.INVALID_STOCK_ADJUSTMENT)
        }
        val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

        try {
            val now = System.currentTimeMillis()
            database.withTransaction {
                val product = feedDao.getProductById(productId)
                    ?: return@withTransaction FeedResult.Failure(FeedError.PRODUCT_NOT_FOUND)
                if (product.ownerId != tenant.ownerId || product.dairyId != tenant.dairyId) {
                    return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                }
                val nextStock = AnimalFeedValidation.roundStock3(product.stockQuantity + delta)
                if (nextStock < 0.0) {
                    return@withTransaction FeedResult.Failure(FeedError.INSUFFICIENT_STOCK)
                }

                val prodUuid = product.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FPROD") }
                val updatedProduct = product.copy(
                    stockQuantity = nextStock,
                    updatedAt = now,
                    recordVersion = product.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = prodUuid
                )
                feedDao.updateProduct(updatedProduct)
                SyncQueueEnqueuer.enqueueFeedProduct(database, updatedProduct, "UPDATE", now)
                val mov = FeedStockMovementEntity(
                    ownerId = tenant.ownerId,
                    dairyId = tenant.dairyId,
                    productId = product.productId,
                    productNameSnapshot = product.productName,
                    unitSnapshot = product.unit,
                    movementType = movementType.name,
                    quantityDelta = delta,
                    stockAfter = nextStock,
                    unitCost = unitCost?.let { AnimalFeedValidation.scale2(it).toPlainString() },
                    referenceType = "MANUAL_STOCK_ADJUSTMENT",
                    referenceId = product.productId,
                    remarks = cleanRemarks,
                    actorName = tenant.actorName,
                    movementDate = movementDate,
                    createdAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("FMOV")
                )
                val movId = feedDao.insertStockMovement(mov)
                SyncQueueEnqueuer.enqueueFeedStockMovement(database, mov.copy(movementId = movId), updatedProduct.productCode, prodUuid, "CREATE", now)
                recordFeedAuditLocked(
                    action = AuditActionType.ANIMAL_FEED_STOCK_ADJUSTED,
                    recordId = "FEED_PROD_${product.productId}",
                    recordTitle = "${product.productCode} - ${product.productName}",
                    previousValue = "stock=${product.stockQuantity}",
                    newValue = "stock=$nextStock (${movementType.name}, delta=$delta)",
                    diffSummary = "Adjusted stock for ${product.productName}: ${product.stockQuantity} -> $nextStock",
                    remarks = cleanRemarks,
                    actorName = tenant.actorName,
                    now = now
                )
                FeedResult.Success(updatedProduct.toDomain())
            }.also { if (it is FeedResult.Success) SyncScheduler.enqueueImmediateSync(context) }
        } catch (_: Throwable) {
            FeedResult.Failure(FeedError.DATABASE_ERROR)
        }
    }

    // --- Purchases (Stock Inward) ---

    override suspend fun createPurchase(
        purchaseDate: String,
        supplierName: String,
        supplierMobile: String?,
        invoiceNumber: String?,
        items: List<FeedPurchaseLineInput>,
        paidAmount: BigDecimal,
        paymentMode: PaymentMode,
        remarks: String?
    ): FeedResult<FeedPurchase> = withContext(Dispatchers.IO) {
        val tenant = requireActiveOwnerTenantForWrite()
            ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)

        val err = AnimalFeedValidation.validatePurchaseInput(purchaseDate, supplierName, items, paidAmount)
        if (err != null) return@withContext FeedResult.Failure(err)

        val cleanSupplier = supplierName.trim()
        val cleanMobile = supplierMobile?.trim()?.takeIf { it.isNotEmpty() }
        val cleanInvoice = invoiceNumber?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

        try {
            val now = System.currentTimeMillis()
            database.withTransaction {
                val resolvedLines = mutableListOf<Pair<FeedProductEntity, FeedPurchaseLineInput>>()
                var totalAmt = AnimalFeedValidation.ZERO

                for (line in items) {
                    val prod = feedDao.getProductById(line.productId)
                        ?: return@withTransaction FeedResult.Failure(FeedError.PRODUCT_NOT_FOUND)
                    if (prod.ownerId != tenant.ownerId || prod.dairyId != tenant.dairyId) {
                        return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                    }
                    if (!prod.isActive) {
                        return@withTransaction FeedResult.Failure(FeedError.PRODUCT_INACTIVE)
                    }
                    val scaledCost = AnimalFeedValidation.scale2(line.unitCost)
                    val lineTotal = AnimalFeedValidation.scale2(
                        BigDecimal.valueOf(line.quantity).multiply(scaledCost)
                    )
                    totalAmt = AnimalFeedValidation.scale2(totalAmt.add(lineTotal))
                    resolvedLines.add(prod to line.copy(unitCost = scaledCost))
                }

                val scaledPaid = AnimalFeedValidation.scale2(paidAmount)
                if (scaledPaid > totalAmt) {
                    return@withTransaction FeedResult.Failure(FeedError.PAID_EXCEEDS_TOTAL)
                }
                val pendingAmt = AnimalFeedValidation.scale2(totalAmt.subtract(scaledPaid))
                val purchaseNo = nextSequenceNumberLocked(tenant.ownerId, "FPUR", 5, true, now)

                val purchaseEntity = FeedPurchaseEntity(
                    ownerId = tenant.ownerId,
                    dairyId = tenant.dairyId,
                    purchaseNumber = purchaseNo,
                    purchaseDate = purchaseDate,
                    supplierName = cleanSupplier,
                    supplierMobile = cleanMobile,
                    invoiceNumber = cleanInvoice,
                    totalAmount = totalAmt.toPlainString(),
                    paidAmount = scaledPaid.toPlainString(),
                    pendingAmount = pendingAmt.toPlainString(),
                    paymentMode = paymentMode.name,
                    paymentStatus = FeedPurchasePaymentStatus.compute(totalAmt, scaledPaid).name,
                    status = FeedPurchaseStatus.COMPLETED.name,
                    remarks = cleanRemarks,
                    isDeleted = false,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("FPUR")
                )
                val purchaseId = feedDao.insertPurchase(purchaseEntity)
                val savedPurchase = purchaseEntity.copy(purchaseId = purchaseId)

                val itemEntities = mutableListOf<FeedPurchaseItemEntity>()
                resolvedLines.forEachIndexed { index, (prodLatestRef, line) ->
                    // Re-read inside loop in case the same product appears in multiple lines
                    val latestProd = feedDao.getProductById(prodLatestRef.productId) ?: prodLatestRef
                    val addQty = AnimalFeedValidation.roundStock3(line.quantity)
                    val lineTotal = AnimalFeedValidation.scale2(
                        BigDecimal.valueOf(addQty).multiply(line.unitCost)
                    )
                    val newStock = AnimalFeedValidation.roundStock3(latestProd.stockQuantity + addQty)
                    val newAvgCost = AnimalFeedValidation.computeWeightedPurchaseCost(
                        existingStock = latestProd.stockQuantity,
                        existingCost = LedgerValidation.parseExactScale2(latestProd.purchasePrice),
                        addedStock = addQty,
                        addedUnitCost = line.unitCost
                    )
                    val prodUuid = latestProd.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FPROD") }
                    val updatedProd = latestProd.copy(
                        stockQuantity = newStock,
                        purchasePrice = newAvgCost.toPlainString(),
                        updatedAt = now,
                        recordVersion = latestProd.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = prodUuid
                    )
                    feedDao.updateProduct(updatedProd)
                    SyncQueueEnqueuer.enqueueFeedProduct(database, updatedProd, "UPDATE", now)
                    val mov = FeedStockMovementEntity(
                        ownerId = tenant.ownerId,
                        dairyId = tenant.dairyId,
                        productId = latestProd.productId,
                        productNameSnapshot = latestProd.productName,
                        unitSnapshot = latestProd.unit,
                        movementType = FeedMovementType.PURCHASE_IN.name,
                        quantityDelta = addQty,
                        stockAfter = newStock,
                        unitCost = line.unitCost.toPlainString(),
                        referenceType = "FEED_PURCHASE",
                        referenceId = purchaseId,
                        remarks = "$purchaseNo • $cleanSupplier",
                        actorName = tenant.actorName,
                        movementDate = purchaseDate,
                        createdAt = now + index,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("FMOV")
                    )
                    val movId = feedDao.insertStockMovement(mov)
                    SyncQueueEnqueuer.enqueueFeedStockMovement(database, mov.copy(movementId = movId), updatedProd.productCode, prodUuid, "CREATE", now)
                    itemEntities.add(
                        FeedPurchaseItemEntity(
                            purchaseId = purchaseId,
                            productId = latestProd.productId,
                            productNameSnapshot = latestProd.productName,
                            unitSnapshot = latestProd.unit,
                            quantity = addQty,
                            unitCost = line.unitCost.toPlainString(),
                            lineTotal = lineTotal.toPlainString(),
                            weightPerBagKg = line.weightPerBagKg.coerceAtLeast(0.0)
                        )
                    )
                }
                feedDao.insertPurchaseItems(itemEntities)
                val savedItemEntities = feedDao.getPurchaseItems(purchaseId)
                val savedItems = savedItemEntities.map { it.toDomain() }
                SyncQueueEnqueuer.enqueueFeedPurchase(database, savedPurchase, savedItemEntities, "CREATE", now)

                recordFeedAuditLocked(
                    action = AuditActionType.ANIMAL_FEED_PURCHASE_CREATED,
                    recordId = "FEED_PUR_$purchaseId",
                    recordTitle = "$purchaseNo • $cleanSupplier",
                    previousValue = null,
                    newValue = "Total ₹${totalAmt.toPlainString()} | Paid ₹${scaledPaid.toPlainString()} | Pending ₹${pendingAmt.toPlainString()}",
                    diffSummary = "Purchased ${savedItems.size} item(s) from $cleanSupplier ($purchaseNo)",
                    remarks = cleanRemarks,
                    actorName = tenant.actorName,
                    now = now
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "FEED_PURCHASE_CREATED",
                        description = "$purchaseNo • $cleanSupplier • ₹${totalAmt.toPlainString()}",
                        createdAt = now
                    )
                )
                FeedResult.Success(savedPurchase.toDomain(savedItems))
            }.also { if (it is FeedResult.Success) SyncScheduler.enqueueImmediateSync(context) }
        } catch (_: Throwable) {
            FeedResult.Failure(FeedError.DATABASE_ERROR)
        }
    }

    override suspend fun recordPurchasePayment(
        purchaseId: Long,
        paymentAmount: BigDecimal,
        paymentMode: PaymentMode,
        paymentDate: String,
        remarks: String?
    ): FeedResult<FeedPurchase> = withContext(Dispatchers.IO) {
        val tenant = requireActiveOwnerTenantForWrite()
            ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)

        if (!DateTimeFormatterUtil.isValidIsoDate(paymentDate)) {
            return@withContext FeedResult.Failure(FeedError.INVALID_DATE)
        }
        val scaledPay = AnimalFeedValidation.scale2(paymentAmount)
        if (scaledPay <= BigDecimal.ZERO) {
            return@withContext FeedResult.Failure(FeedError.INVALID_AMOUNT)
        }

        try {
            val now = System.currentTimeMillis()
            database.withTransaction {
                val existing = feedDao.getPurchaseById(purchaseId)
                    ?: return@withTransaction FeedResult.Failure(FeedError.PURCHASE_NOT_FOUND)
                if (existing.ownerId != tenant.ownerId || existing.dairyId != tenant.dairyId) {
                    return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                }
                if (existing.status == FeedPurchaseStatus.CANCELLED.name) {
                    return@withTransaction FeedResult.Failure(FeedError.PURCHASE_ALREADY_CANCELLED)
                }
                val currentPaid = LedgerValidation.parseExactScale2(existing.paidAmount)
                val currentPending = LedgerValidation.parseExactScale2(existing.pendingAmount)
                if (scaledPay > currentPending) {
                    return@withTransaction FeedResult.Failure(FeedError.PAID_EXCEEDS_TOTAL)
                }
                val nextPaid = AnimalFeedValidation.scale2(currentPaid.add(scaledPay))
                val nextPending = AnimalFeedValidation.scale2(currentPending.subtract(scaledPay))
                val totalPurchaseAmt = LedgerValidation.parseExactScale2(existing.totalAmount)
                val updated = existing.copy(
                    paidAmount = nextPaid.toPlainString(),
                    pendingAmount = nextPending.toPlainString(),
                    paymentMode = paymentMode.name,
                    paymentStatus = FeedPurchasePaymentStatus.compute(totalPurchaseAmt, nextPaid).name,
                    updatedAt = now,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = existing.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FPUR") }
                )
                feedDao.updatePurchase(updated)
                val itemEntities = feedDao.getPurchaseItems(purchaseId)
                val items = itemEntities.map { it.toDomain() }
                SyncQueueEnqueuer.enqueueFeedPurchase(database, updated, itemEntities, "UPDATE", now)
                recordFeedAuditLocked(
                    action = AuditActionType.ANIMAL_FEED_PAYMENT_RECORDED,
                    recordId = "FEED_PUR_$purchaseId",
                    recordTitle = "${existing.purchaseNumber} • ${existing.supplierName}",
                    previousValue = "paid=${existing.paidAmount}, pending=${existing.pendingAmount}",
                    newValue = "paid=${updated.paidAmount}, pending=${updated.pendingAmount} (+₹${scaledPay.toPlainString()})",
                    diffSummary = "Supplier payment ₹${scaledPay.toPlainString()} on ${existing.purchaseNumber}",
                    remarks = remarks?.trim()?.takeIf { it.isNotEmpty() },
                    actorName = tenant.actorName,
                    now = now
                )
                FeedResult.Success(updated.toDomain(items))
            }.also { if (it is FeedResult.Success) SyncScheduler.enqueueImmediateSync(context) }
        } catch (_: Throwable) {
            FeedResult.Failure(FeedError.DATABASE_ERROR)
        }
    }

    override suspend fun cancelPurchase(purchaseId: Long, reason: String?): FeedResult<Unit> =
        withContext(Dispatchers.IO) {
            val tenant = requireActiveOwnerTenantForWrite()
                ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
            val cleanReason = reason?.trim()?.takeIf { it.isNotEmpty() }

            try {
                val now = System.currentTimeMillis()
                val today = DateTimeFormatterUtil.todayIsoDate(now)
                database.withTransaction {
                    val existing = feedDao.getPurchaseById(purchaseId)
                        ?: return@withTransaction FeedResult.Failure(FeedError.PURCHASE_NOT_FOUND)
                    if (existing.ownerId != tenant.ownerId || existing.dairyId != tenant.dairyId) {
                        return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                    }
                    if (existing.status == FeedPurchaseStatus.CANCELLED.name) {
                        return@withTransaction FeedResult.Failure(FeedError.PURCHASE_ALREADY_CANCELLED)
                    }

                    val items = feedDao.getPurchaseItems(purchaseId)
                    // Check cumulative purchased qty per product doesn't exceed remaining stock
                    val qtyByProduct = items.groupBy { it.productId }.mapValues { (_, list) ->
                        list.sumOf { it.quantity }
                    }
                    for ((prodId, neededQty) in qtyByProduct) {
                        val prod = feedDao.getProductById(prodId)
                            ?: return@withTransaction FeedResult.Failure(FeedError.PRODUCT_NOT_FOUND)
                        if (prod.stockQuantity + 1e-6 < neededQty) {
                            return@withTransaction FeedResult.Failure(FeedError.PURCHASE_STOCK_ALREADY_CONSUMED)
                        }
                    }

                    items.forEachIndexed { idx, line ->
                        val prod = feedDao.getProductById(line.productId)!!
                        val nextStock = AnimalFeedValidation.roundStock3((prod.stockQuantity - line.quantity).coerceAtLeast(0.0))
                        val prodUuid = prod.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FPROD") }
                        val updatedProd = prod.copy(
                            stockQuantity = nextStock,
                            updatedAt = now,
                            recordVersion = prod.recordVersion + 1,
                            syncStatus = SyncRecordStatus.PENDING.name,
                            syncUuid = prodUuid
                        )
                        feedDao.updateProduct(updatedProd)
                        SyncQueueEnqueuer.enqueueFeedProduct(database, updatedProd, "UPDATE", now)
                        val mov = FeedStockMovementEntity(
                            ownerId = tenant.ownerId,
                            dairyId = tenant.dairyId,
                            productId = prod.productId,
                            productNameSnapshot = prod.productName,
                            unitSnapshot = prod.unit,
                            movementType = FeedMovementType.PURCHASE_REVERSAL.name,
                            quantityDelta = -line.quantity,
                            stockAfter = nextStock,
                            unitCost = line.unitCost,
                            referenceType = "FEED_PURCHASE_CANCEL",
                            referenceId = purchaseId,
                            remarks = cleanReason ?: "Cancelled ${existing.purchaseNumber}",
                            actorName = tenant.actorName,
                            movementDate = today,
                            createdAt = now + idx,
                            recordVersion = 1,
                            syncStatus = SyncRecordStatus.PENDING.name,
                            syncUuid = SyncQueueEnqueuer.newSyncUuid("FMOV")
                        )
                        val movId = feedDao.insertStockMovement(mov)
                        SyncQueueEnqueuer.enqueueFeedStockMovement(database, mov.copy(movementId = movId), updatedProd.productCode, prodUuid, "CREATE", now)
                    }

                    val cancelledPurchase = existing.copy(
                        status = FeedPurchaseStatus.CANCELLED.name,
                        pendingAmount = AnimalFeedValidation.ZERO.toPlainString(),
                        updatedAt = now,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FPUR") }
                    )
                    feedDao.updatePurchase(cancelledPurchase)
                    SyncQueueEnqueuer.enqueueFeedPurchase(database, cancelledPurchase, items, "REVERSE_OR_CORRECT", now)
                    recordFeedAuditLocked(
                        action = AuditActionType.ANIMAL_FEED_PURCHASE_CANCELLED,
                        recordId = "FEED_PUR_$purchaseId",
                        recordTitle = "${existing.purchaseNumber} • ${existing.supplierName}",
                        previousValue = "status=${existing.status}, total=${existing.totalAmount}",
                        newValue = "status=CANCELLED",
                        diffSummary = "Cancelled feed purchase ${existing.purchaseNumber}",
                        remarks = cleanReason,
                        actorName = tenant.actorName,
                        now = now
                    )
                    FeedResult.Success(Unit)
                }.also { if (it is FeedResult.Success) SyncScheduler.enqueueImmediateSync(context) }
            } catch (_: Throwable) {
                FeedResult.Failure(FeedError.DATABASE_ERROR)
            }
        }

    // --- Customer-Wise Feed Sales & Ledger/10-Day Slip Sync ---

    override suspend fun createSaleOrder(
        customerId: Long,
        saleDate: String,
        items: List<FeedSaleLineInput>,
        settlementMode: FeedSettlementMode,
        paidAtSaleAmount: BigDecimal,
        remarks: String?,
        paymentMethod: PaymentMode
    ): FeedResult<FeedOrder> = withContext(Dispatchers.IO) {
        val tenant = requireActiveOwnerTenantForWrite()
            ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)

        val err = AnimalFeedValidation.validateSaleOrderInput(saleDate, items, settlementMode, paidAtSaleAmount)
        if (err != null) return@withContext FeedResult.Failure(err)
        val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

        try {
            val now = System.currentTimeMillis()
            val txOutcome = database.withTransaction {
                val customer = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction FeedResult.Failure(FeedError.CUSTOMER_NOT_FOUND)
                if (customer.isDeleted) {
                    return@withTransaction FeedResult.Failure(FeedError.CUSTOMER_NOT_FOUND)
                }
                if (customer.ownerId != tenant.ownerId) {
                    return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                }
                if (customer.status != CustomerStatus.ACTIVE.name) {
                    return@withTransaction FeedResult.Failure(FeedError.CUSTOMER_INACTIVE)
                }

                // First validate all products, active state, tenant ownership, AND cumulative stock
                val prodCache = mutableMapOf<Long, FeedProductEntity>()
                val qtyNeededByProd = mutableMapOf<Long, Double>()
                var totalAmt = AnimalFeedValidation.ZERO

                for (line in items) {
                    val prod = prodCache[line.productId] ?: feedDao.getProductById(line.productId)
                        ?: return@withTransaction FeedResult.Failure(FeedError.PRODUCT_NOT_FOUND)
                    if (prod.ownerId != tenant.ownerId || prod.dairyId != tenant.dairyId) {
                        return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                    }
                    if (!prod.isActive) {
                        return@withTransaction FeedResult.Failure(FeedError.PRODUCT_INACTIVE)
                    }
                    prodCache[prod.productId] = prod
                    val newQtyNeeded = (qtyNeededByProd[prod.productId] ?: 0.0) + line.quantity
                    if (prod.stockQuantity + 1e-6 < newQtyNeeded) {
                        return@withTransaction FeedResult.Failure(FeedError.INSUFFICIENT_STOCK)
                    }
                    qtyNeededByProd[prod.productId] = newQtyNeeded

                    val linePrice = AnimalFeedValidation.scale2(line.unitPrice)
                    val lineTotal = AnimalFeedValidation.scale2(
                        BigDecimal.valueOf(line.quantity).multiply(linePrice)
                    )
                    totalAmt = AnimalFeedValidation.scale2(totalAmt.add(lineTotal))
                }

                val effectivePaidAtSale: BigDecimal
                val effectiveBillDeducted: BigDecimal
                val effectivePendingDue: BigDecimal

                when (settlementMode) {
                    FeedSettlementMode.CASH_PAID -> {
                        effectivePaidAtSale = totalAmt
                        effectiveBillDeducted = AnimalFeedValidation.ZERO
                        effectivePendingDue = AnimalFeedValidation.ZERO
                    }
                    FeedSettlementMode.DEDUCT_FROM_BILL -> {
                        effectivePaidAtSale = AnimalFeedValidation.ZERO
                        effectiveBillDeducted = totalAmt
                        effectivePendingDue = AnimalFeedValidation.ZERO
                    }
                    FeedSettlementMode.CREDIT_DUE -> {
                        val scaledPartial = AnimalFeedValidation.scale2(paidAtSaleAmount)
                        if (scaledPartial > totalAmt) {
                            return@withTransaction FeedResult.Failure(FeedError.PAID_EXCEEDS_TOTAL)
                        }
                        effectivePaidAtSale = scaledPartial
                        effectiveBillDeducted = AnimalFeedValidation.ZERO
                        effectivePendingDue = AnimalFeedValidation.scale2(totalAmt.subtract(scaledPartial))
                    }
                }

                val orderNo = nextSequenceNumberLocked(tenant.ownerId, "FORD", 5, true, now)
                val orderEntity = FeedOrderEntity(
                    ownerId = tenant.ownerId,
                    dairyId = tenant.dairyId,
                    orderNumber = orderNo,
                    customerId = customer.customerId,
                    customerCodeSnapshot = customer.customerCode,
                    customerNameSnapshot = customer.customerName,
                    customerMobileSnapshot = customer.mobileNumber,
                    saleDate = saleDate,
                    totalAmount = totalAmt.toPlainString(),
                    paidAtSaleAmount = effectivePaidAtSale.toPlainString(),
                    paidLaterAmount = AnimalFeedValidation.ZERO.toPlainString(),
                    billDeductedAmount = effectiveBillDeducted.toPlainString(),
                    pendingDueAmount = effectivePendingDue.toPlainString(),
                    settlementMode = settlementMode.name,
                    paymentMethod = paymentMethod.name,
                    linkedDuesTxId = null,
                    linkedAdjustmentTxId = null,
                    status = FeedOrderStatus.COMPLETED.name,
                    remarks = cleanRemarks,
                    isDeleted = false,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("FORD")
                )
                val orderId = feedDao.insertOrder(orderEntity)

                val itemEntities = mutableListOf<FeedOrderItemEntity>()
                val summaryParts = mutableListOf<String>()
                items.forEachIndexed { idx, line ->
                    val latestProd = feedDao.getProductById(line.productId)!!
                    val saleQty = AnimalFeedValidation.roundStock3(line.quantity)
                    if (latestProd.stockQuantity + 1e-6 < saleQty) {
                        throw IllegalStateException("Insufficient stock during write")
                    }
                    val nextStock = AnimalFeedValidation.roundStock3((latestProd.stockQuantity - saleQty).coerceAtLeast(0.0))
                    val linePrice = AnimalFeedValidation.scale2(line.unitPrice)
                    val lineTotal = AnimalFeedValidation.scale2(BigDecimal.valueOf(saleQty).multiply(linePrice))
                    val prodUuid = latestProd.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FPROD") }
                    val updatedProd = latestProd.copy(
                        stockQuantity = nextStock,
                        updatedAt = now,
                        recordVersion = latestProd.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = prodUuid
                    )
                    feedDao.updateProduct(updatedProd)
                    SyncQueueEnqueuer.enqueueFeedProduct(database, updatedProd, "UPDATE", now)
                    val mov = FeedStockMovementEntity(
                        ownerId = tenant.ownerId,
                        dairyId = tenant.dairyId,
                        productId = latestProd.productId,
                        productNameSnapshot = latestProd.productName,
                        unitSnapshot = latestProd.unit,
                        movementType = FeedMovementType.SALE_OUT.name,
                        quantityDelta = -saleQty,
                        stockAfter = nextStock,
                        unitCost = latestProd.purchasePrice,
                        referenceType = "FEED_ORDER",
                        referenceId = orderId,
                        remarks = "$orderNo • ${customer.customerName}",
                        actorName = tenant.actorName,
                        movementDate = saleDate,
                        createdAt = now + idx,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("FMOV")
                    )
                    val movId = feedDao.insertStockMovement(mov)
                    SyncQueueEnqueuer.enqueueFeedStockMovement(database, mov.copy(movementId = movId), updatedProd.productCode, prodUuid, "CREATE", now)
                    itemEntities.add(
                        FeedOrderItemEntity(
                            orderId = orderId,
                            productId = latestProd.productId,
                            productNameSnapshot = latestProd.productName,
                            unitSnapshot = latestProd.unit,
                            quantity = saleQty,
                            unitPrice = linePrice.toPlainString(),
                            lineTotal = lineTotal.toPlainString()
                        )
                    )
                    summaryParts.add("${latestProd.productName} x${formatQty(saleQty)}")
                }
                feedDao.insertOrderItems(itemEntities)
                val savedOrderItems = feedDao.getOrderItems(orderId)
                val itemsSummary = summaryParts.joinToString(", ")

                var duesTxId: Long? = null
                var adjTxId: Long? = null
                val ledgerDueExposure = AnimalFeedValidation.scale2(
                    effectivePendingDue.add(effectiveBillDeducted)
                )

                if (ledgerDueExposure > BigDecimal.ZERO) {
                    val duesEntity = CustomerLedgerTransactionEntity(
                        customerId = customer.customerId,
                        transactionDate = saleDate,
                        transactionType = LedgerTransactionType.ANIMAL_FEED_DUES.name,
                        creditAmount = LedgerValidation.ZERO.toPlainString(),
                        debitAmount = ledgerDueExposure.toPlainString(),
                        description = "$orderNo: $itemsSummary",
                        sourceType = SOURCE_TYPE_FEED_ORDER_DUES,
                        sourceId = orderId,
                        referenceNumber = orderNo,
                        paymentMode = null,
                        paymentType = null,
                        status = LedgerTransactionStatus.POSTED.name,
                        reversedTransactionId = null,
                        remarks = cleanRemarks,
                        createdAt = now,
                        updatedAt = now,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
                    )
                    duesTxId = ledgerDao.insert(duesEntity)
                    SyncQueueEnqueuer.enqueueLedgerTransaction(
                        database,
                        duesEntity.copy(transactionId = duesTxId),
                        "CREATE",
                        now
                    )
                }

                if (effectiveBillDeducted > BigDecimal.ZERO) {
                    val adjEntity = CustomerLedgerTransactionEntity(
                        customerId = customer.customerId,
                        transactionDate = saleDate,
                        transactionType = LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT.name,
                        creditAmount = LedgerValidation.ZERO.toPlainString(),
                        debitAmount = effectiveBillDeducted.toPlainString(),
                        description = "Feed Bill Deduction ($orderNo): $itemsSummary",
                        sourceType = SOURCE_TYPE_FEED_ORDER_ADJUSTMENT,
                        sourceId = orderId,
                        referenceNumber = "ADJ-$orderNo",
                        paymentMode = null,
                        paymentType = null,
                        status = LedgerTransactionStatus.POSTED.name,
                        reversedTransactionId = null,
                        remarks = cleanRemarks,
                        createdAt = now + 1L,
                        updatedAt = now + 1L,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
                    )
                    adjTxId = ledgerDao.insert(adjEntity)
                    SyncQueueEnqueuer.enqueueLedgerTransaction(
                        database,
                        adjEntity.copy(transactionId = adjTxId),
                        "CREATE",
                        now
                    )
                }

                val finalOrder = orderEntity.copy(
                    orderId = orderId,
                    linkedDuesTxId = duesTxId,
                    linkedAdjustmentTxId = adjTxId
                )
                if (duesTxId != null || adjTxId != null) {
                    feedDao.updateOrder(finalOrder)
                    ledgerAuditDao.insert(
                        LedgerAuditEntity(
                            customerId = customer.customerId,
                            transactionId = adjTxId ?: duesTxId,
                            action = "ANIMAL_FEED_SALE",
                            actorName = tenant.actorName,
                            oldValue = null,
                            newValue = "$orderNo | $itemsSummary | ₹${totalAmt.toPlainString()} | ${settlementMode.name}",
                            remarks = cleanRemarks,
                            createdAt = now
                        )
                    )
                }

                val savedItems = savedOrderItems.map { it.toDomain() }
                SyncQueueEnqueuer.enqueueFeedOrder(database, finalOrder, savedOrderItems, "CREATE", now)
                recordFeedAuditLocked(
                    action = AuditActionType.ANIMAL_FEED_SALE_CREATED,
                    recordId = "FEED_ORD_$orderId",
                    recordTitle = "$orderNo • ${customer.customerName}",
                    previousValue = null,
                    newValue = "Total ₹${totalAmt.toPlainString()} | Paid ₹${effectivePaidAtSale.toPlainString()} | BillDed ₹${effectiveBillDeducted.toPlainString()} | Due ₹${effectivePendingDue.toPlainString()}",
                    diffSummary = "Sold $itemsSummary to ${customer.customerCode} (${customer.customerName})",
                    remarks = cleanRemarks,
                    customerId = customer.customerId,
                    customerCodeSnapshot = customer.customerCode,
                    actorName = tenant.actorName,
                    now = now
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "FEED_ORDER_CREATED",
                        description = "$orderNo • ${customer.customerName} • ₹${totalAmt.toPlainString()}",
                        createdAt = now,
                        customerId = customer.customerId
                    )
                )
                FeedResult.Success(finalOrder.toDomain(savedItems))
            }
            if (txOutcome is FeedResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            txOutcome
        } catch (_: IllegalStateException) {
            FeedResult.Failure(FeedError.INSUFFICIENT_STOCK)
        } catch (_: Throwable) {
            FeedResult.Failure(FeedError.DATABASE_ERROR)
        }
    }

    override suspend fun deductOrderFromMilkBill(orderId: Long): FeedResult<FeedOrder> =
        withContext(Dispatchers.IO) {
            val tenant = requireActiveOwnerTenantForWrite()
                ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)

            try {
                val now = System.currentTimeMillis()
                val txOutcome = database.withTransaction {
                    val existing = feedDao.getOrderById(orderId)
                        ?: return@withTransaction FeedResult.Failure(FeedError.ORDER_NOT_FOUND)
                    if (existing.ownerId != tenant.ownerId || existing.dairyId != tenant.dairyId) {
                        return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                    }
                    if (existing.status == FeedOrderStatus.CANCELLED.name) {
                        return@withTransaction FeedResult.Failure(FeedError.ORDER_ALREADY_CANCELLED)
                    }
                    val currentPending = LedgerValidation.parseExactScale2(existing.pendingDueAmount)
                    if (currentPending <= BigDecimal.ZERO) {
                        return@withTransaction FeedResult.Failure(FeedError.INVALID_AMOUNT)
                    }

                    val existingAdj = existing.linkedAdjustmentTxId?.let { ledgerDao.getById(it) }
                    val items = feedDao.getOrderItems(orderId).map { it.toDomain() }
                    val itemsSummary = items.joinToString(", ") { "${it.productNameSnapshot} x${formatQty(it.quantity)}" }

                    val nextBillDeducted = AnimalFeedValidation.scale2(
                        LedgerValidation.parseExactScale2(existing.billDeductedAmount).add(currentPending)
                    )

                    val adjTxId = if (existingAdj == null) {
                        val adjEntity = CustomerLedgerTransactionEntity(
                            customerId = existing.customerId,
                            transactionDate = existing.saleDate,
                            transactionType = LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT.name,
                            creditAmount = LedgerValidation.ZERO.toPlainString(),
                            debitAmount = nextBillDeducted.toPlainString(),
                            description = "Feed Bill Deduction (${existing.orderNumber}): $itemsSummary",
                            sourceType = SOURCE_TYPE_FEED_ORDER_ADJUSTMENT,
                            sourceId = orderId,
                            referenceNumber = "ADJ-${existing.orderNumber}",
                            paymentMode = null,
                            paymentType = null,
                            status = LedgerTransactionStatus.POSTED.name,
                            reversedTransactionId = null,
                            remarks = existing.remarks,
                            createdAt = now,
                            updatedAt = now,
                            recordVersion = 1,
                            syncStatus = SyncRecordStatus.PENDING.name,
                            syncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
                        )
                        val newAdjId = ledgerDao.insert(adjEntity)
                        SyncQueueEnqueuer.enqueueLedgerTransaction(
                            database,
                            adjEntity.copy(transactionId = newAdjId),
                            "CREATE",
                            now
                        )
                        newAdjId
                    } else {
                        val updatedAdj = existingAdj.copy(
                            debitAmount = nextBillDeducted.toPlainString(),
                            status = LedgerTransactionStatus.POSTED.name,
                            updatedAt = now,
                            recordVersion = existingAdj.recordVersion + 1,
                            syncStatus = SyncRecordStatus.PENDING.name
                        )
                        ledgerDao.update(updatedAdj)
                        SyncQueueEnqueuer.enqueueLedgerTransaction(database, updatedAdj, "UPDATE", now)
                        updatedAdj.transactionId
                    }

                    // Ensure linkedDuesTxId has exact debitAmount = nextBillDeducted + 0
                    val duesTxId = syncOrderDuesLedgerTxLocked(
                        order = existing,
                        dueExposure = nextBillDeducted,
                        description = "${existing.orderNumber}: $itemsSummary",
                        now = now
                    )

                    val updatedOrder = existing.copy(
                        billDeductedAmount = nextBillDeducted.toPlainString(),
                        pendingDueAmount = AnimalFeedValidation.ZERO.toPlainString(),
                        settlementMode = FeedSettlementMode.DEDUCT_FROM_BILL.name,
                        linkedDuesTxId = duesTxId,
                        linkedAdjustmentTxId = adjTxId,
                        updatedAt = now,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FORD") }
                    )
                    feedDao.updateOrder(updatedOrder)
                    SyncQueueEnqueuer.enqueueFeedOrder(database, updatedOrder, feedDao.getOrderItems(orderId), "UPDATE", now)

                    ledgerAuditDao.insert(
                        LedgerAuditEntity(
                            customerId = existing.customerId,
                            transactionId = adjTxId,
                            action = "ANIMAL_FEED_BILL_DEDUCTED",
                            actorName = tenant.actorName,
                            oldValue = "pending=${existing.pendingDueAmount}",
                            newValue = "billDeducted=${updatedOrder.billDeductedAmount}",
                            remarks = existing.remarks,
                            createdAt = now
                        )
                    )
                    recordFeedAuditLocked(
                        action = AuditActionType.ANIMAL_FEED_SALE_CREATED,
                        recordId = "FEED_ORD_$orderId",
                        recordTitle = "${existing.orderNumber} • ${existing.customerNameSnapshot}",
                        previousValue = "pendingDue=${existing.pendingDueAmount}",
                        newValue = "billDeducted=${updatedOrder.billDeductedAmount}, pendingDue=0.00",
                        diffSummary = "Deducted feed order ${existing.orderNumber} from customer milk bill",
                        remarks = existing.remarks,
                        customerId = existing.customerId,
                        customerCodeSnapshot = existing.customerCodeSnapshot,
                        actorName = tenant.actorName,
                        now = now
                    )
                    FeedResult.Success(updatedOrder.toDomain(items))
                }
                if (txOutcome is FeedResult.Success) {
                    SyncScheduler.enqueueImmediateSync(context)
                }
                txOutcome
            } catch (_: Throwable) {
                FeedResult.Failure(FeedError.DATABASE_ERROR)
            }
        }

    override suspend fun cancelSaleOrder(orderId: Long, reason: String?): FeedResult<Unit> =
        withContext(Dispatchers.IO) {
            val tenant = requireActiveOwnerTenantForWrite()
                ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
            val cleanReason = reason?.trim()?.takeIf { it.isNotEmpty() }

            try {
                val now = System.currentTimeMillis()
                val today = DateTimeFormatterUtil.todayIsoDate(now)
                val txOutcome = database.withTransaction {
                    val existing = feedDao.getOrderById(orderId)
                        ?: return@withTransaction FeedResult.Failure(FeedError.ORDER_NOT_FOUND)
                    if (existing.ownerId != tenant.ownerId || existing.dairyId != tenant.dairyId) {
                        return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                    }
                    if (existing.status == FeedOrderStatus.CANCELLED.name) {
                        return@withTransaction FeedResult.Failure(FeedError.ORDER_ALREADY_CANCELLED)
                    }
                    val paidLater = LedgerValidation.parseExactScale2(existing.paidLaterAmount)
                    if (paidLater > BigDecimal.ZERO) {
                        return@withTransaction FeedResult.Failure(FeedError.ORDER_HAS_LATER_PAYMENTS)
                    }

                    val items = feedDao.getOrderItems(orderId)
                    items.forEachIndexed { idx, item ->
                        feedDao.getProductById(item.productId)?.let { prod ->
                            val restoredStock = AnimalFeedValidation.roundStock3(prod.stockQuantity + item.quantity)
                            val prodUuid = prod.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FPROD") }
                            val updatedProd = prod.copy(
                                stockQuantity = restoredStock,
                                updatedAt = now,
                                recordVersion = prod.recordVersion + 1,
                                syncStatus = SyncRecordStatus.PENDING.name,
                                syncUuid = prodUuid
                            )
                            feedDao.updateProduct(updatedProd)
                            SyncQueueEnqueuer.enqueueFeedProduct(database, updatedProd, "UPDATE", now)
                            val mov = FeedStockMovementEntity(
                                ownerId = tenant.ownerId,
                                dairyId = tenant.dairyId,
                                productId = prod.productId,
                                productNameSnapshot = prod.productName,
                                unitSnapshot = prod.unit,
                                movementType = FeedMovementType.SALE_REVERSAL.name,
                                quantityDelta = item.quantity,
                                stockAfter = restoredStock,
                                unitCost = prod.purchasePrice,
                                referenceType = "FEED_ORDER_CANCEL",
                                referenceId = orderId,
                                remarks = cleanReason ?: "Cancelled ${existing.orderNumber}",
                                actorName = tenant.actorName,
                                movementDate = today,
                                createdAt = now + idx,
                                recordVersion = 1,
                                syncStatus = SyncRecordStatus.PENDING.name,
                                syncUuid = SyncQueueEnqueuer.newSyncUuid("FMOV")
                            )
                            val movId = feedDao.insertStockMovement(mov)
                            SyncQueueEnqueuer.enqueueFeedStockMovement(database, mov.copy(movementId = movId), updatedProd.productCode, prodUuid, "CREATE", now)
                        }
                    }

                    existing.linkedDuesTxId?.let { txId ->
                        ledgerDao.getById(txId)?.let { tx ->
                            val rev = tx.copy(
                                status = LedgerTransactionStatus.REVERSED.name,
                                remarks = cleanReason ?: tx.remarks,
                                updatedAt = now,
                                recordVersion = tx.recordVersion + 1,
                                syncStatus = SyncRecordStatus.PENDING.name
                            )
                            ledgerDao.update(rev)
                            SyncQueueEnqueuer.enqueueLedgerTransaction(database, rev, "REVERSE_OR_CORRECT", now)
                        }
                    }
                    existing.linkedAdjustmentTxId?.let { txId ->
                        ledgerDao.getById(txId)?.let { tx ->
                            val rev = tx.copy(
                                status = LedgerTransactionStatus.REVERSED.name,
                                remarks = cleanReason ?: tx.remarks,
                                updatedAt = now,
                                recordVersion = tx.recordVersion + 1,
                                syncStatus = SyncRecordStatus.PENDING.name
                            )
                            ledgerDao.update(rev)
                            SyncQueueEnqueuer.enqueueLedgerTransaction(database, rev, "REVERSE_OR_CORRECT", now)
                        }
                    }

                    val cancelledOrder = existing.copy(
                        status = FeedOrderStatus.CANCELLED.name,
                        pendingDueAmount = AnimalFeedValidation.ZERO.toPlainString(),
                        billDeductedAmount = AnimalFeedValidation.ZERO.toPlainString(),
                        updatedAt = now,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FORD") }
                    )
                    feedDao.updateOrder(cancelledOrder)
                    SyncQueueEnqueuer.enqueueFeedOrder(database, cancelledOrder, items, "REVERSE_OR_CORRECT", now)
                    recordFeedAuditLocked(
                        action = AuditActionType.ANIMAL_FEED_SALE_CREATED,
                        recordId = "FEED_ORD_$orderId",
                        recordTitle = "${existing.orderNumber} • ${existing.customerNameSnapshot}",
                        previousValue = "status=${existing.status}, total=${existing.totalAmount}",
                        newValue = "status=CANCELLED",
                        diffSummary = "Cancelled customer feed order ${existing.orderNumber}",
                        remarks = cleanReason,
                        customerId = existing.customerId,
                        customerCodeSnapshot = existing.customerCodeSnapshot,
                        actorName = tenant.actorName,
                        now = now
                    )
                    FeedResult.Success(Unit)
                }
                if (txOutcome is FeedResult.Success) {
                    SyncScheduler.enqueueImmediateSync(context)
                }
                txOutcome
            } catch (_: Throwable) {
                FeedResult.Failure(FeedError.DATABASE_ERROR)
            }
        }

    // --- Customer Feed Payments & FIFO Allocation ---

    override suspend fun recordCustomerFeedPayment(
        customerId: Long,
        paymentDate: String,
        amount: BigDecimal,
        paymentMode: PaymentMode,
        referenceNumber: String?,
        targetOrderId: Long?,
        remarks: String?
    ): FeedResult<FeedCustomerPayment> = withContext(Dispatchers.IO) {
        val tenant = requireActiveOwnerTenantForWrite()
            ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)

        if (!DateTimeFormatterUtil.isValidIsoDate(paymentDate)) {
            return@withContext FeedResult.Failure(FeedError.INVALID_DATE)
        }
        val scaledAmt = AnimalFeedValidation.scale2(amount)
        if (scaledAmt <= BigDecimal.ZERO) {
            return@withContext FeedResult.Failure(FeedError.INVALID_AMOUNT)
        }
        val cleanRef = referenceNumber?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

        try {
            val now = System.currentTimeMillis()
            val txOutcome = database.withTransaction {
                val customer = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction FeedResult.Failure(FeedError.CUSTOMER_NOT_FOUND)
                if (customer.isDeleted) {
                    return@withTransaction FeedResult.Failure(FeedError.CUSTOMER_NOT_FOUND)
                }
                if (customer.ownerId != tenant.ownerId) {
                    return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                }

                val openOrders = feedDao.getOpenOrdersForCustomerAsc(customerId)
                    .filter { LedgerValidation.parseExactScale2(it.pendingDueAmount) > BigDecimal.ZERO }

                val allocationTargets = if (targetOrderId != null) {
                    val target = feedDao.getOrderById(targetOrderId)
                        ?: return@withTransaction FeedResult.Failure(FeedError.ORDER_NOT_FOUND)
                    if (target.ownerId != tenant.ownerId || target.customerId != customerId) {
                        return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                    }
                    if (target.status == FeedOrderStatus.CANCELLED.name) {
                        return@withTransaction FeedResult.Failure(FeedError.ORDER_ALREADY_CANCELLED)
                    }
                    listOf(target)
                } else {
                    openOrders
                }

                val maxApplicable = AnimalFeedValidation.scale2(
                    allocationTargets.fold(AnimalFeedValidation.ZERO) { acc, o ->
                        acc.add(LedgerValidation.parseExactScale2(o.pendingDueAmount))
                    }
                )
                if (maxApplicable <= BigDecimal.ZERO || scaledAmt > maxApplicable) {
                    return@withTransaction FeedResult.Failure(FeedError.PAID_EXCEEDS_TOTAL)
                }

                var remainingToApply = scaledAmt
                val allocations = JSONArray()
                for (ord in allocationTargets) {
                    if (remainingToApply <= BigDecimal.ZERO) break
                    val pend = LedgerValidation.parseExactScale2(ord.pendingDueAmount)
                    if (pend <= BigDecimal.ZERO) continue
                    val applied = if (remainingToApply >= pend) pend else remainingToApply
                    val nextPend = AnimalFeedValidation.scale2(pend.subtract(applied))
                    val nextPaidLater = AnimalFeedValidation.scale2(
                        LedgerValidation.parseExactScale2(ord.paidLaterAmount).add(applied)
                    )
                    val itemsSummary = feedDao.getOrderItems(ord.orderId)
                        .joinToString(", ") { "${it.productNameSnapshot} x${formatQty(it.quantity)}" }
                    val billDed = LedgerValidation.parseExactScale2(ord.billDeductedAmount)
                    val updatedDuesTxId = syncOrderDuesLedgerTxLocked(
                        order = ord,
                        dueExposure = AnimalFeedValidation.scale2(nextPend.add(billDed)),
                        description = "${ord.orderNumber}: $itemsSummary",
                        now = now
                    )
                    val updatedOrd = ord.copy(
                        paidLaterAmount = nextPaidLater.toPlainString(),
                        pendingDueAmount = nextPend.toPlainString(),
                        linkedDuesTxId = updatedDuesTxId,
                        updatedAt = now,
                        recordVersion = ord.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = ord.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FORD") }
                    )
                    feedDao.updateOrder(updatedOrd)
                    SyncQueueEnqueuer.enqueueFeedOrder(database, updatedOrd, feedDao.getOrderItems(ord.orderId), "UPDATE", now)
                    allocations.put(
                        JSONObject().apply {
                            put("orderId", ord.orderId)
                            put("amount", applied.toPlainString())
                        }
                    )
                    remainingToApply = AnimalFeedValidation.scale2(remainingToApply.subtract(applied))
                }

                val payNo = nextSequenceNumberLocked(tenant.ownerId, "FPAY", 5, true, now)
                val paymentEntity = FeedCustomerPaymentEntity(
                    ownerId = tenant.ownerId,
                    dairyId = tenant.dairyId,
                    paymentNumber = payNo,
                    customerId = customer.customerId,
                    customerCodeSnapshot = customer.customerCode,
                    customerNameSnapshot = customer.customerName,
                    paymentDate = paymentDate,
                    amount = scaledAmt.toPlainString(),
                    paymentMode = paymentMode.name,
                    referenceNumber = cleanRef,
                    targetOrderId = targetOrderId,
                    allocatedOrdersJson = allocations.toString(),
                    remarks = cleanRemarks,
                    status = FeedPaymentStatus.POSTED.name,
                    reversedAt = null,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("FPAY")
                )
                val paymentId = feedDao.insertPayment(paymentEntity)
                val savedPayment = paymentEntity.copy(paymentId = paymentId)
                SyncQueueEnqueuer.enqueueFeedPayment(database, savedPayment, "CREATE", now)

                recordFeedAuditLocked(
                    action = AuditActionType.ANIMAL_FEED_PAYMENT_RECORDED,
                    recordId = "FEED_PAY_$paymentId",
                    recordTitle = "$payNo • ${customer.customerName}",
                    previousValue = null,
                    newValue = "Amount ₹${scaledAmt.toPlainString()} | ${paymentMode.name}",
                    diffSummary = "Recorded feed payment $payNo of ₹${scaledAmt.toPlainString()} from ${customer.customerCode}",
                    remarks = cleanRemarks,
                    customerId = customer.customerId,
                    customerCodeSnapshot = customer.customerCode,
                    actorName = tenant.actorName,
                    now = now
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "FEED_PAYMENT_RECORDED",
                        description = "$payNo • ${customer.customerName} • ₹${scaledAmt.toPlainString()}",
                        createdAt = now,
                        customerId = customer.customerId
                    )
                )
                FeedResult.Success(savedPayment.toDomain())
            }
            if (txOutcome is FeedResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            txOutcome
        } catch (_: Throwable) {
            FeedResult.Failure(FeedError.DATABASE_ERROR)
        }
    }

    override suspend fun reverseCustomerFeedPayment(paymentId: Long, reason: String?): FeedResult<Unit> =
        withContext(Dispatchers.IO) {
            val tenant = requireActiveOwnerTenantForWrite()
                ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
            val cleanReason = reason?.trim()?.takeIf { it.isNotEmpty() }

            try {
                val now = System.currentTimeMillis()
                val txOutcome = database.withTransaction {
                    val payment = feedDao.getPaymentById(paymentId)
                        ?: return@withTransaction FeedResult.Failure(FeedError.PAYMENT_NOT_FOUND)
                    if (payment.ownerId != tenant.ownerId || payment.dairyId != tenant.dairyId) {
                        return@withTransaction FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
                    }
                    if (payment.status == FeedPaymentStatus.REVERSED.name) {
                        return@withTransaction FeedResult.Failure(FeedError.PAYMENT_ALREADY_REVERSED)
                    }

                    val allocJson = payment.allocatedOrdersJson
                    if (!allocJson.isNullOrBlank()) {
                        val arr = runCatching { JSONArray(allocJson) }.getOrNull()
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                val orderId = obj.optLong("orderId", 0L)
                                val appliedStr = obj.optString("amount", "0.00")
                                val appliedAmt = LedgerValidation.parseExactScale2(appliedStr)
                                if (orderId > 0L && appliedAmt > BigDecimal.ZERO) {
                                    feedDao.getOrderById(orderId)?.let { ord ->
                                        val nextPaidLater = AnimalFeedValidation.scale2(
                                            LedgerValidation.parseExactScale2(ord.paidLaterAmount)
                                                .subtract(appliedAmt)
                                                .max(AnimalFeedValidation.ZERO)
                                        )
                                        val nextPending = AnimalFeedValidation.scale2(
                                            LedgerValidation.parseExactScale2(ord.pendingDueAmount)
                                                .add(appliedAmt)
                                        )
                                        val itemsSummary = feedDao.getOrderItems(ord.orderId)
                                            .joinToString(", ") { "${it.productNameSnapshot} x${formatQty(it.quantity)}" }
                                        val billDed = LedgerValidation.parseExactScale2(ord.billDeductedAmount)
                                        val updatedDuesTxId = syncOrderDuesLedgerTxLocked(
                                            order = ord,
                                            dueExposure = AnimalFeedValidation.scale2(nextPending.add(billDed)),
                                            description = "${ord.orderNumber}: $itemsSummary",
                                            now = now
                                        )
                                        val updatedOrd = ord.copy(
                                            paidLaterAmount = nextPaidLater.toPlainString(),
                                            pendingDueAmount = nextPending.toPlainString(),
                                            linkedDuesTxId = updatedDuesTxId,
                                            updatedAt = now,
                                            recordVersion = ord.recordVersion + 1,
                                            syncStatus = SyncRecordStatus.PENDING.name,
                                            syncUuid = ord.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FORD") }
                                        )
                                        feedDao.updateOrder(updatedOrd)
                                        SyncQueueEnqueuer.enqueueFeedOrder(database, updatedOrd, feedDao.getOrderItems(ord.orderId), "UPDATE", now)
                                    }
                                }
                            }
                        }
                    }

                    val reversedPay = payment.copy(
                        status = FeedPaymentStatus.REVERSED.name,
                        reversedAt = now,
                        remarks = cleanReason ?: payment.remarks,
                        updatedAt = now,
                        recordVersion = payment.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = payment.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("FPAY") }
                    )
                    feedDao.updatePayment(reversedPay)
                    SyncQueueEnqueuer.enqueueFeedPayment(database, reversedPay, "REVERSE_OR_CORRECT", now)
                    recordFeedAuditLocked(
                        action = AuditActionType.ANIMAL_FEED_PAYMENT_RECORDED,
                        recordId = "FEED_PAY_$paymentId",
                        recordTitle = "${payment.paymentNumber} • ${payment.customerNameSnapshot}",
                        previousValue = "status=POSTED, amount=${payment.amount}",
                        newValue = "status=REVERSED",
                        diffSummary = "Reversed feed payment ${payment.paymentNumber} (₹${payment.amount})",
                        remarks = cleanReason,
                        customerId = payment.customerId,
                        customerCodeSnapshot = payment.customerCodeSnapshot,
                        actorName = tenant.actorName,
                        now = now
                    )
                    FeedResult.Success(Unit)
                }
                if (txOutcome is FeedResult.Success) {
                    SyncScheduler.enqueueImmediateSync(context)
                }
                txOutcome
            } catch (_: Throwable) {
                FeedResult.Failure(FeedError.DATABASE_ERROR)
            }
        }

    // --- PDF Receipts & Feed Reports ---

    override suspend fun generateSaleOrderReceipt(
        orderId: Long,
        language: AppLanguage
    ): FeedResult<ReceiptRecord> = withContext(Dispatchers.IO) {
        val tenant = resolveOwnerTenantForRead(null)
            ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
        val order = feedDao.getOrderById(orderId)
            ?: return@withContext FeedResult.Failure(FeedError.ORDER_NOT_FOUND)
        if (order.ownerId != tenant.first || order.dairyId != tenant.second) {
            return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
        }
        val repo = resolvedReceiptRepository
            ?: return@withContext FeedResult.Failure(FeedError.PDF_GENERATION_FAILED)
        when (val res = repo.generateFeedSaleReceipt(orderId, language)) {
            is ReceiptResult.Success -> FeedResult.Success(res.data)
            is ReceiptResult.Failure -> FeedResult.Failure(
                when (res.error) {
                    ReceiptError.CUSTOMER_NOT_FOUND -> FeedError.CUSTOMER_NOT_FOUND
                    ReceiptError.PDF_GENERATION_FAILED -> FeedError.PDF_GENERATION_FAILED
                    else -> FeedError.DATABASE_ERROR
                }
            )
        }
    }

    override suspend fun generateFeedPaymentReceipt(
        paymentId: Long,
        language: AppLanguage
    ): FeedResult<ReceiptRecord> = withContext(Dispatchers.IO) {
        val tenant = resolveOwnerTenantForRead(null)
            ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
        val payment = feedDao.getPaymentById(paymentId)
            ?: return@withContext FeedResult.Failure(FeedError.PAYMENT_NOT_FOUND)
        if (payment.ownerId != tenant.first || payment.dairyId != tenant.second) {
            return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
        }
        val repo = resolvedReceiptRepository
            ?: return@withContext FeedResult.Failure(FeedError.PDF_GENERATION_FAILED)
        when (val res = repo.generateFeedPaymentReceipt(paymentId, language)) {
            is ReceiptResult.Success -> FeedResult.Success(res.data)
            is ReceiptResult.Failure -> FeedResult.Failure(
                when (res.error) {
                    ReceiptError.CUSTOMER_NOT_FOUND -> FeedError.CUSTOMER_NOT_FOUND
                    ReceiptError.PDF_GENERATION_FAILED -> FeedError.PDF_GENERATION_FAILED
                    else -> FeedError.DATABASE_ERROR
                }
            )
        }
    }

    override suspend fun generateFeedReportData(filter: FeedReportFilter): FeedResult<FeedReportData> =
        withContext(Dispatchers.IO) {
            val tenant = resolveOwnerTenantForRead(null)
                ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)

            if (filter.startDate.isNotBlank() && !DateTimeFormatterUtil.isValidIsoDate(filter.startDate)) {
                return@withContext FeedResult.Failure(FeedError.INVALID_DATE)
            }
            if (filter.endDate.isNotBlank() && !DateTimeFormatterUtil.isValidIsoDate(filter.endDate)) {
                return@withContext FeedResult.Failure(FeedError.INVALID_DATE)
            }

            try {
                val (ownerId, dairyId) = tenant
                val allProducts = feedDao.getProductsSnapshot(ownerId, dairyId).map { it.toDomain() }
                val allPurchases = feedDao.getPurchasesSnapshot(ownerId, dairyId).map { p ->
                    p.toDomain(feedDao.getPurchaseItems(p.purchaseId).map { it.toDomain() })
                }
                val allOrders = feedDao.getOrdersSnapshot(ownerId, dairyId).map { o ->
                    o.toDomain(feedDao.getOrderItems(o.orderId).map { it.toDomain() })
                }
                val allPayments = feedDao.getPaymentsSnapshot(ownerId, dairyId).map { it.toDomain() }
                val allMovements = feedDao.getStockMovementsSnapshot(ownerId, dairyId).map { it.toDomain() }

                val customersSnapshot = loadCustomersSnapshot(ownerId)
                val ownerCustIds = customersSnapshot.map { it.customerId }.toSet()
                val legacySales = legacyFeedDao.observeAllActive().first()
                    .filter { it.customerId in ownerCustIds }
                    .map { it.toLegacyFeedDomain() }
                val filteredProducts = allProducts.filter { p ->
                    (filter.productId == null || p.productId == filter.productId) &&
                        (!filter.lowStockOnly || p.isLowStock)
                }

                val filteredOrders = allOrders.filter { o ->
                    o.status == FeedOrderStatus.COMPLETED &&
                        (filter.startDate.isBlank() || o.saleDate >= filter.startDate) &&
                        (filter.endDate.isBlank() || o.saleDate <= filter.endDate) &&
                        (filter.customerId == null || o.customerId == filter.customerId) &&
                        (filter.productId == null || o.items.any { it.productId == filter.productId })
                }

                val filteredPurchases = allPurchases.filter { p ->
                    p.status == FeedPurchaseStatus.COMPLETED &&
                        (filter.startDate.isBlank() || p.purchaseDate >= filter.startDate) &&
                        (filter.endDate.isBlank() || p.purchaseDate <= filter.endDate) &&
                        (filter.productId == null || p.items.any { it.productId == filter.productId })
                }

                val filteredMovements = allMovements.filter { m ->
                    (filter.startDate.isBlank() || m.movementDate >= filter.startDate) &&
                        (filter.endDate.isBlank() || m.movementDate <= filter.endDate) &&
                        (filter.productId == null || m.productId == filter.productId)
                }

                val summariesAll = AnimalFeedValidation.computeCustomerSummaries(
                    customers = customersSnapshot.filter { filter.customerId == null || it.customerId == filter.customerId },
                    orders = allOrders,
                    payments = allPayments,
                    legacySales = legacySales
                )
                val filteredSummaries = if (filter.reportType == FeedReportType.CUSTOMER_OUTSTANDING) {
                    summariesAll.filter { it.outstandingDueAmount > BigDecimal.ZERO || it.totalOrdersCount > 0 }
                } else {
                    summariesAll
                }

                val totalSalesAmt = AnimalFeedValidation.scale2(
                    filteredOrders.fold(AnimalFeedValidation.ZERO) { acc, o -> acc.add(o.totalAmount) }
                )
                val totalPaidSalesAmt = AnimalFeedValidation.scale2(
                    filteredOrders.fold(AnimalFeedValidation.ZERO) { acc, o ->
                        acc.add(o.paidAtSaleAmount).add(o.paidLaterAmount)
                    }
                )
                val totalBillDedAmt = AnimalFeedValidation.scale2(
                    filteredOrders.fold(AnimalFeedValidation.ZERO) { acc, o -> acc.add(o.billDeductedAmount) }
                )
                val totalPurchaseAmt = AnimalFeedValidation.scale2(
                    filteredPurchases.fold(AnimalFeedValidation.ZERO) { acc, p -> acc.add(p.totalAmount) }
                )
                val totalSupplierPay = AnimalFeedValidation.computeSupplierPayable(filteredPurchases)
                val totalCustOut = AnimalFeedValidation.scale2(
                    if (filter.reportType == FeedReportType.SALES_SUMMARY) {
                        filteredOrders.fold(AnimalFeedValidation.ZERO) { acc, o -> acc.add(o.pendingDueAmount) }
                    } else {
                        filteredSummaries.fold(AnimalFeedValidation.ZERO) { acc, c -> acc.add(c.outstandingDueAmount) }
                    }
                )
                val invVal = AnimalFeedValidation.computeInventoryValue(filteredProducts)
                val lowCount = filteredProducts.count { it.isLowStock }

                FeedResult.Success(
                    FeedReportData(
                        reportType = filter.reportType,
                        startDate = filter.startDate,
                        endDate = filter.endDate,
                        products = filteredProducts,
                        orders = filteredOrders,
                        purchases = filteredPurchases,
                        customerSummaries = filteredSummaries,
                        movements = filteredMovements,
                        totalSalesAmount = totalSalesAmt,
                        totalPaidSalesAmount = totalPaidSalesAmt,
                        totalBillDeductedAmount = totalBillDedAmt,
                        totalPurchaseAmount = totalPurchaseAmt,
                        totalSupplierPayable = totalSupplierPay,
                        totalCustomerOutstanding = totalCustOut,
                        totalInventoryValue = invVal,
                        lowStockCount = lowCount
                    )
                )
            } catch (_: Throwable) {
                FeedResult.Failure(FeedError.DATABASE_ERROR)
            }
        }

    override suspend fun exportFeedReportPdf(
        filter: FeedReportFilter,
        language: AppLanguage
    ): FeedResult<File> = withContext(Dispatchers.IO) {
        val ctx = context?.applicationContext
            ?: return@withContext FeedResult.Failure(FeedError.PDF_GENERATION_FAILED)
        val tenant = resolveOwnerTenantForRead(null)
            ?: return@withContext FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS)
        val dataResult = generateFeedReportData(filter)
        if (dataResult is FeedResult.Failure) return@withContext dataResult
        val reportData = (dataResult as FeedResult.Success).data

        val dairyProfile = dairyProfileDao.getDairyProfileByOwnerId(tenant.first)?.toFeedDairyProfileDomain()
            ?: dairyProfileDao.getDairyProfile()?.toFeedDairyProfileDomain()
        val token = "${filter.reportType.name}_${System.currentTimeMillis()}"
        val targetFile = ReportPdfGenerator.buildReportFile(ctx, "FeedReport", token)
        val generator = FeedPdfGenerator(ctx)
        val ok = generator.generateFeedReportPdf(
            file = targetFile,
            dairyProfile = dairyProfile,
            report = reportData,
            language = language
        )
        if (!ok || !targetFile.exists() || targetFile.length() <= 0L) {
            runCatching { targetFile.delete() }
            FeedResult.Failure(FeedError.PDF_GENERATION_FAILED)
        } else {
            FeedResult.Success(targetFile)
        }
    }

    // --- Internal Helpers ---

    private suspend fun loadCustomersSnapshot(ownerId: Long): List<com.omkar.dairy.domain.model.Customer> {
        return customerDao.observeAllCustomers().first()
            .filter { !it.isDeleted && it.ownerId == ownerId }
            .map { it.toLedgerCustomerDomain() }
    }

    private suspend fun syncOrderDuesLedgerTxLocked(
        order: FeedOrderEntity,
        dueExposure: BigDecimal,
        description: String,
        now: Long
    ): Long? {
        val scaledExposure = AnimalFeedValidation.scale2(dueExposure).max(AnimalFeedValidation.ZERO)
        val existingTx = order.linkedDuesTxId?.let { ledgerDao.getById(it) }
            ?: ledgerDao.findBySource(SOURCE_TYPE_FEED_ORDER_DUES, order.orderId)

        if (existingTx == null) {
            if (scaledExposure <= BigDecimal.ZERO) return null
            val duesEntity = CustomerLedgerTransactionEntity(
                customerId = order.customerId,
                transactionDate = order.saleDate,
                transactionType = LedgerTransactionType.ANIMAL_FEED_DUES.name,
                creditAmount = LedgerValidation.ZERO.toPlainString(),
                debitAmount = scaledExposure.toPlainString(),
                description = description,
                sourceType = SOURCE_TYPE_FEED_ORDER_DUES,
                sourceId = order.orderId,
                referenceNumber = order.orderNumber,
                paymentMode = null,
                paymentType = null,
                status = LedgerTransactionStatus.POSTED.name,
                reversedTransactionId = null,
                remarks = order.remarks,
                createdAt = now,
                updatedAt = now,
                recordVersion = 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
            )
            val newId = ledgerDao.insert(duesEntity)
            SyncQueueEnqueuer.enqueueLedgerTransaction(
                database,
                duesEntity.copy(transactionId = newId),
                "CREATE",
                now
            )
            return newId
        }

        val updatedTx = if (scaledExposure <= BigDecimal.ZERO) {
            existingTx.copy(
                debitAmount = AnimalFeedValidation.ZERO.toPlainString(),
                status = LedgerTransactionStatus.REVERSED.name,
                updatedAt = now,
                recordVersion = existingTx.recordVersion + 1,
                syncStatus = SyncRecordStatus.PENDING.name
            )
        } else {
            existingTx.copy(
                debitAmount = scaledExposure.toPlainString(),
                status = LedgerTransactionStatus.POSTED.name,
                updatedAt = now,
                recordVersion = existingTx.recordVersion + 1,
                syncStatus = SyncRecordStatus.PENDING.name
            )
        }
        ledgerDao.update(updatedTx)
        SyncQueueEnqueuer.enqueueLedgerTransaction(database, updatedTx, "UPDATE", now)
        return updatedTx.transactionId
    }

    private suspend fun recordFeedAuditLocked(
        action: AuditActionType,
        recordId: String,
        recordTitle: String,
        previousValue: String?,
        newValue: String?,
        diffSummary: String,
        remarks: String?,
        customerId: Long? = null,
        customerCodeSnapshot: String? = null,
        actorName: String,
        now: Long
    ) {
        val entry = AuditRecorder.recordInTransaction(
            database = database,
            module = AuditModule.ANIMAL_FEED,
            action = action,
            recordId = recordId,
            recordTitle = recordTitle,
            previousValue = previousValue,
            newValue = newValue,
            diffSummary = diffSummary,
            reasonOrRemark = remarks,
            customerId = customerId,
            customerCodeSnapshot = customerCodeSnapshot,
            performedByOverride = actorName,
            createdAtMillis = now
        )
        SyncQueueEnqueuer.enqueueAuditHistory(database, entry, now)
    }

    private fun formatQty(qty: Double): String {
        return if (qty % 1.0 == 0.0) {
            qty.toInt().toString()
        } else {
            String.format(Locale.US, "%.2f", qty).trimEnd('0').trimEnd('.')
        }
    }
}
