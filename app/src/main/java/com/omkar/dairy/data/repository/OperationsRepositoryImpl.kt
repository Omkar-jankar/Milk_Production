package com.omkar.dairy.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.AnimalFeedSaleEntity
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.DairyExpenseEntity
import com.omkar.dairy.data.entity.LedgerAuditEntity
import com.omkar.dairy.data.entity.MilkSaleEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.AnimalFeedSale
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.DairyExpense
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.ExpensePaymentStatus
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.LedgerSourceType
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.MilkSale
import com.omkar.dairy.domain.model.MilkSaleBuyerType
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.repository.OperationsRepository
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.domain.usecase.LedgerValidation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

private fun AnimalFeedSaleEntity.toDomain() = AnimalFeedSale(
    feedSaleId = feedSaleId,
    customerId = customerId,
    customerCodeSnapshot = customerCodeSnapshot,
    customerNameSnapshot = customerNameSnapshot,
    saleDate = saleDate,
    feedItemName = feedItemName,
    quantity = quantity,
    unit = FeedUnit.fromCode(unitLabel),
    ratePerUnit = LedgerValidation.parseExactScale2(ratePerUnit),
    totalAmount = LedgerValidation.parseExactScale2(totalAmount),
    settlementMode = FeedSettlementMode.fromCode(settlementMode),
    linkedDuesTxId = linkedDuesTxId,
    linkedAdjustmentTxId = linkedAdjustmentTxId,
    remarks = remarks,
    createdAt = createdAt,
    updatedAt = updatedAt
)

private fun MilkSaleEntity.toDomain() = MilkSale(
    saleId = saleId,
    saleDate = saleDate,
    session = CollectionSession.fromCode(session),
    milkType = MilkType.fromCode(milkType),
    buyerType = MilkSaleBuyerType.fromCode(buyerType),
    buyerName = buyerName,
    buyerMobile = buyerMobile,
    liters = liters,
    ratePerLiter = LedgerValidation.parseExactScale2(ratePerLiter),
    totalAmount = LedgerValidation.parseExactScale2(totalAmount),
    paymentMode = PaymentMode.fromCode(paymentMode),
    isPaid = isPaid == 1,
    remarks = remarks,
    createdAt = createdAt,
    updatedAt = updatedAt,
    ownerId = ownerId,
    dairyId = dairyId
)

private fun DairyExpenseEntity.toDomain() = DairyExpense(
    expenseId = expenseId,
    expenseDate = expenseDate,
    category = ExpenseCategory.fromCode(category),
    title = title,
    amount = LedgerValidation.parseExactScale2(amount),
    paymentMode = PaymentMode.fromCode(paymentMode),
    paidTo = paidTo,
    remarks = remarks,
    createdAt = createdAt,
    updatedAt = updatedAt,
    ownerId = ownerId,
    dairyId = dairyId,
    expenseNumber = expenseNumber.ifBlank { "EXP-${expenseId.toString().padStart(5, '0')}" },
    customCategoryId = customCategoryId,
    customCategoryName = customCategoryName,
    paymentStatus = ExpensePaymentStatus.fromCode(paymentStatus),
    receiptAttachmentUri = receiptAttachmentUri,
    createdBy = createdBy,
    updatedBy = updatedBy,
    isDeleted = isDeleted == 1,
    deletedAt = deletedAt,
    deletedBy = deletedBy,
    deletionReason = deletionReason,
    syncUuid = syncUuid
)

class OperationsRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val context: Context? = null,
    private val sessionPreferences: SessionPreferences? = null
) : OperationsRepository {

    private val feedDao = database.animalFeedSaleDao()
    private val milkSaleDao = database.milkSaleDao()
    private val expenseDao = database.dairyExpenseDao()
    private val customerDao = database.customerDao()
    private val ledgerDao = database.customerLedgerDao()
    private val ledgerAuditDao = database.ledgerAuditDao()
    private val ownerDao = database.ownerDao()
    private val dairyProfileDao = database.dairyProfileDao()
    private val activityDao = database.applicationActivityDao()

    private suspend fun resolveOwnerDairyTriple(): Triple<Long, Long, String> {
        val session = sessionPreferences?.getSessionState()
        if (session != null && session.isLoggedIn && session.role == SessionRole.OWNER && session.ownerId != null) {
            val oid = session.ownerId
            val did = session.dairyId ?: dairyProfileDao.getDairyProfileByOwnerId(oid)?.dairyId ?: oid
            val name = ownerDao.getOwnerById(oid)?.ownerName ?: "Dairy Owner"
            return Triple(oid, did, name)
        }
        val owner = ownerDao.getOwner()
        val oid = owner?.ownerId ?: 1L
        val did = dairyProfileDao.getDairyProfileByOwnerId(oid)?.dairyId ?: owner?.ownerId ?: 1L
        return Triple(oid, did, owner?.ownerName ?: "Dairy Owner")
    }

    private suspend fun requireAuthorizedWriteScope(featureName: String): Triple<Long?, Long?, String> {
        val sp = sessionPreferences ?: return resolveOwnerDairyTriple().let { Triple(it.first, it.second, it.third) }
        val session = sp.getSessionState()
        if (!session.isLoggedIn) {
            throw SecurityException("Authentication required for $featureName")
        }
        return when (session.role) {
            SessionRole.OWNER -> {
                val valid = SecurityCoordinator.validateCurrentOwnerSession(
                    database = database,
                    sessionPreferences = sp,
                    featureName = featureName,
                    recordAuditOnFailure = true
                )
                if (valid !is SecurityCoordinator.LocalSessionValidationResult.Valid) {
                    throw SecurityException("Active Owner session required for $featureName")
                }
                Triple(valid.owner.ownerId, valid.resolvedDairyId, valid.owner.ownerName.ifBlank { "Dairy Owner" })
            }
            SessionRole.ADMIN -> Triple(null, null, "Admin")
            SessionRole.CUSTOMER, SessionRole.NONE ->
                throw SecurityException("Unauthorized role for $featureName")
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeScopedDairyId(): Flow<Pair<SessionRole, Long?>> {
        val sp = sessionPreferences ?: return flowOf(SessionRole.ADMIN to null)
        return sp.sessionStateFlow.flatMapLatest { session ->
            when {
                !session.isLoggedIn -> flowOf(SessionRole.NONE to null)
                session.role == SessionRole.ADMIN -> flowOf(SessionRole.ADMIN to null)
                session.role == SessionRole.OWNER && session.ownerId != null -> {
                    val did = session.dairyId
                        ?: dairyProfileDao.getDairyProfileByOwnerId(session.ownerId)?.dairyId
                        ?: session.ownerId
                    flowOf(SessionRole.OWNER to did)
                }
                else -> flowOf(SessionRole.NONE to null)
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeAnimalFeedSales(): Flow<List<AnimalFeedSale>> =
        observeScopedDairyId().flatMapLatest { (role, dairyId) ->
            when {
                role == SessionRole.ADMIN && dairyId == null ->
                    feedDao.observeAllActive().map { list -> list.map { it.toDomain() } }
                role == SessionRole.OWNER && dairyId != null ->
                    feedDao.observeActiveForDairy(dairyId).map { list -> list.map { it.toDomain() } }
                else -> flowOf(emptyList())
            }
        }

    override suspend fun createAnimalFeedSale(
        customerId: Long,
        saleDate: String,
        feedItemName: String,
        quantity: Double,
        unit: FeedUnit,
        ratePerUnit: BigDecimal,
        settlementMode: FeedSettlementMode,
        remarks: String?
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanItem = feedItemName.trim()
            require(cleanItem.isNotEmpty()) { "Feed item required" }
            require(quantity > 0.0) { "Quantity must be positive" }
            val rateScaled = ratePerUnit.setScale(2, RoundingMode.HALF_UP)
            require(rateScaled > BigDecimal.ZERO) { "Rate must be positive" }
            val totalScaled = BigDecimal.valueOf(quantity)
                .multiply(rateScaled)
                .setScale(2, RoundingMode.HALF_UP)
            val totalStr = totalScaled.toPlainString()

            val (callerOwnerId, callerDairyId, actorName) = requireAuthorizedWriteScope("feed_sale_create")
            val customer = customerDao.getCustomerById(customerId)
                ?: error("Producer not found")
            if (callerOwnerId != null && customer.ownerId != callerOwnerId) {
                throw SecurityException("Customer does not belong to current Owner")
            }
            if (callerDairyId != null && customer.dairyId != callerDairyId) {
                throw SecurityException("Customer does not belong to current Dairy")
            }
            val actor = actorName
            val now = System.currentTimeMillis()
            val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

            val saleId = database.withTransaction {
                val insertedId = feedDao.insert(
                    AnimalFeedSaleEntity(
                        customerId = customer.customerId,
                        customerCodeSnapshot = customer.customerCode,
                        customerNameSnapshot = customer.customerName,
                        saleDate = saleDate,
                        feedItemName = cleanItem,
                        quantity = quantity,
                        unitLabel = unit.name,
                        ratePerUnit = rateScaled.toPlainString(),
                        totalAmount = totalStr,
                        settlementMode = settlementMode.name,
                        remarks = cleanRemarks,
                        createdAt = now,
                        updatedAt = now
                    )
                )

                var duesTxId: Long? = null
                var adjustmentTxId: Long? = null

                if (settlementMode == FeedSettlementMode.CREDIT_DUE ||
                    settlementMode == FeedSettlementMode.DEDUCT_FROM_BILL
                ) {
                    val qtyText = if (quantity % 1.0 == 0.0) {
                        quantity.toInt().toString()
                    } else {
                        String.format(Locale.US, "%.2f", quantity)
                    }
                    val duesEntity = CustomerLedgerTransactionEntity(
                        customerId = customer.customerId,
                        transactionDate = saleDate,
                        transactionType = LedgerTransactionType.ANIMAL_FEED_DUES.name,
                        creditAmount = LedgerValidation.ZERO.toPlainString(),
                        debitAmount = totalStr,
                        description = "$cleanItem | $qtyText ${unit.name} @ ₹${rateScaled.toPlainString()}",
                        sourceType = LedgerSourceType.ANIMAL_FEED.name,
                        sourceId = insertedId,
                        referenceNumber = "FEED-$insertedId",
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

                if (settlementMode == FeedSettlementMode.DEDUCT_FROM_BILL) {
                    val adjEntity = CustomerLedgerTransactionEntity(
                        customerId = customer.customerId,
                        transactionDate = saleDate,
                        transactionType = LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT.name,
                        creditAmount = LedgerValidation.ZERO.toPlainString(),
                        debitAmount = totalStr,
                        description = "Feed Bill Deduction: $cleanItem",
                        sourceType = LedgerSourceType.ANIMAL_FEED_ADJUSTMENT.name,
                        sourceId = insertedId,
                        referenceNumber = "FEED-ADJ-$insertedId",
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
                    adjustmentTxId = ledgerDao.insert(adjEntity)
                    SyncQueueEnqueuer.enqueueLedgerTransaction(
                        database,
                        adjEntity.copy(transactionId = adjustmentTxId),
                        "CREATE",
                        now
                    )
                }

                if (duesTxId != null || adjustmentTxId != null) {
                    val savedRow = feedDao.getById(insertedId)
                    if (savedRow != null) {
                        feedDao.update(
                            savedRow.copy(
                                linkedDuesTxId = duesTxId,
                                linkedAdjustmentTxId = adjustmentTxId
                            )
                        )
                    }
                    ledgerAuditDao.insert(
                        LedgerAuditEntity(
                            customerId = customer.customerId,
                            transactionId = adjustmentTxId ?: duesTxId,
                            action = "ANIMAL_FEED_SALE",
                            actorName = actor,
                            oldValue = null,
                            newValue = "$cleanItem | ₹$totalStr | ${settlementMode.name}",
                            remarks = cleanRemarks,
                            createdAt = now
                        )
                    )
                }

                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "ANIMAL_FEED_SALE",
                        description = "${customer.customerName}: $cleanItem (₹$totalStr)",
                        createdAt = now,
                        customerId = customer.customerId
                    )
                )

                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.LEDGER,
                    action = AuditActionType.LEDGER_ADJUSTMENT_CREATED,
                    recordId = insertedId.toString(),
                    recordTitle = "$cleanItem • ${customer.customerName}",
                    newValue = "₹$totalStr (${settlementMode.name})",
                    reasonOrRemark = cleanRemarks,
                    customerId = customer.customerId,
                    customerCodeSnapshot = customer.customerCode,
                    createdAtMillis = now
                )

                insertedId
            }

            SyncScheduler.enqueueImmediateSync(context)
            saleId
        }
    }

    override suspend fun deductCreditFeedSaleFromBill(feedSaleId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (callerOwnerId, callerDairyId, actorName) = requireAuthorizedWriteScope("feed_sale_deduct")
                val sale = feedDao.getById(feedSaleId) ?: error("Feed sale not found")
                val customer = customerDao.getCustomerById(sale.customerId)
                    ?: error("Producer not found")
                if (callerOwnerId != null && customer.ownerId != callerOwnerId) {
                    throw SecurityException("Feed sale does not belong to current Owner")
                }
                if (callerDairyId != null && customer.dairyId != callerDairyId) {
                    throw SecurityException("Feed sale does not belong to current Dairy")
                }
                if (sale.settlementMode == FeedSettlementMode.DEDUCT_FROM_BILL.name &&
                    sale.linkedAdjustmentTxId != null
                ) {
                    return@runCatching
                }
                val actor = actorName
                val now = System.currentTimeMillis()
                database.withTransaction {
                    val adjEntity = CustomerLedgerTransactionEntity(
                        customerId = sale.customerId,
                        transactionDate = sale.saleDate,
                        transactionType = LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT.name,
                        creditAmount = LedgerValidation.ZERO.toPlainString(),
                        debitAmount = sale.totalAmount,
                        description = "Feed Bill Deduction: ${sale.feedItemName}",
                        sourceType = LedgerSourceType.ANIMAL_FEED_ADJUSTMENT.name,
                        sourceId = sale.feedSaleId,
                        referenceNumber = "FEED-ADJ-${sale.feedSaleId}",
                        paymentMode = null,
                        paymentType = null,
                        status = LedgerTransactionStatus.POSTED.name,
                        reversedTransactionId = null,
                        remarks = sale.remarks,
                        createdAt = now,
                        updatedAt = now,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
                    )
                    val adjTxId = ledgerDao.insert(adjEntity)
                    SyncQueueEnqueuer.enqueueLedgerTransaction(
                        database,
                        adjEntity.copy(transactionId = adjTxId),
                        "CREATE",
                        now
                    )
                    feedDao.update(
                        sale.copy(
                            settlementMode = FeedSettlementMode.DEDUCT_FROM_BILL.name,
                            linkedAdjustmentTxId = adjTxId,
                            updatedAt = now
                        )
                    )
                    ledgerAuditDao.insert(
                        LedgerAuditEntity(
                            customerId = sale.customerId,
                            transactionId = adjTxId,
                            action = "ANIMAL_FEED_DEDUCTED",
                            actorName = actor,
                            oldValue = sale.settlementMode,
                            newValue = FeedSettlementMode.DEDUCT_FROM_BILL.name,
                            remarks = sale.remarks,
                            createdAt = now
                        )
                    )
                }
                SyncScheduler.enqueueImmediateSync(context)
                Unit
            }
        }

    override suspend fun deleteAnimalFeedSale(feedSaleId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (callerOwnerId, callerDairyId, _) = requireAuthorizedWriteScope("feed_sale_delete")
                val sale = feedDao.getById(feedSaleId) ?: return@runCatching
                val customer = customerDao.getCustomerById(sale.customerId)
                if (customer != null && callerOwnerId != null && customer.ownerId != callerOwnerId) {
                    throw SecurityException("Feed sale does not belong to current Owner")
                }
                if (customer != null && callerDairyId != null && customer.dairyId != callerDairyId) {
                    throw SecurityException("Feed sale does not belong to current Dairy")
                }
                val now = System.currentTimeMillis()
                database.withTransaction {
                    feedDao.softDelete(feedSaleId, now)
                    listOfNotNull(sale.linkedDuesTxId, sale.linkedAdjustmentTxId).forEach { txId ->
                        val tx = ledgerDao.getById(txId)
                        if (tx != null && tx.status != LedgerTransactionStatus.REVERSED.name) {
                            val updatedTx = tx.copy(
                                status = LedgerTransactionStatus.REVERSED.name,
                                updatedAt = now,
                                recordVersion = tx.recordVersion + 1,
                                syncStatus = SyncRecordStatus.PENDING.name,
                                syncUuid = tx.syncUuid.ifBlank { "TX_${tx.transactionId}" }
                            )
                            ledgerDao.update(updatedTx)
                            SyncQueueEnqueuer.enqueueLedgerTransaction(
                                database,
                                updatedTx,
                                "REVERSE_OR_CORRECT",
                                now
                            )
                        }
                    }
                }
                SyncScheduler.enqueueImmediateSync(context)
                Unit
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeMilkSales(): Flow<List<MilkSale>> =
        observeScopedDairyId().flatMapLatest { (role, dairyId) ->
            when {
                role == SessionRole.ADMIN && dairyId == null ->
                    milkSaleDao.observeAllActive().map { list -> list.map { it.toDomain() } }
                role == SessionRole.OWNER && dairyId != null ->
                    milkSaleDao.observeActiveForDairy(dairyId).map { list -> list.map { it.toDomain() } }
                else -> flowOf(emptyList())
            }
        }

    override suspend fun createMilkSale(
        saleDate: String,
        session: CollectionSession,
        milkType: MilkType,
        buyerType: MilkSaleBuyerType,
        buyerName: String,
        buyerMobile: String?,
        liters: Double,
        ratePerLiter: BigDecimal,
        paymentMode: PaymentMode,
        isPaid: Boolean,
        remarks: String?
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBuyer = buyerName.trim()
            require(cleanBuyer.isNotEmpty()) { "Buyer name required" }
            require(liters > 0.0) { "Liters must be positive" }
            val rateScaled = ratePerLiter.setScale(2, RoundingMode.HALF_UP)
            require(rateScaled > BigDecimal.ZERO) { "Rate must be positive" }
            val totalStr = BigDecimal.valueOf(liters)
                .multiply(rateScaled)
                .setScale(2, RoundingMode.HALF_UP)
                .toPlainString()

            val now = System.currentTimeMillis()
            val (scopeOwnerId, scopeDairyId, actorName) = requireAuthorizedWriteScope("milk_sale_create")
            val ownerId = scopeOwnerId ?: resolveOwnerDairyTriple().first
            val dairyId = scopeDairyId ?: resolveOwnerDairyTriple().second
            database.withTransaction {
                val id = milkSaleDao.insert(
                    MilkSaleEntity(
                        saleDate = saleDate,
                        session = session.name,
                        milkType = milkType.name,
                        buyerType = buyerType.name,
                        buyerName = cleanBuyer,
                        buyerMobile = buyerMobile?.trim()?.takeIf { it.isNotEmpty() },
                        liters = liters,
                        ratePerLiter = rateScaled.toPlainString(),
                        totalAmount = totalStr,
                        paymentMode = paymentMode.name,
                        isPaid = if (isPaid) 1 else 0,
                        remarks = remarks?.trim()?.takeIf { it.isNotEmpty() },
                        createdAt = now,
                        updatedAt = now,
                        ownerId = ownerId,
                        dairyId = dairyId
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "MILK_SALE_RECORDED",
                        description = "$cleanBuyer: ${String.format(Locale.US, "%.2f", liters)}L (₹$totalStr)",
                        createdAt = now
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.INCOME,
                    action = AuditActionType.INCOME_CREATED,
                    recordId = "MS-$id",
                    recordTitle = "$cleanBuyer (Milk Sale)",
                    newValue = "₹$totalStr (${milkType.name})",
                    performedByOverride = actorName,
                    createdAtMillis = now
                )
                id
            }
        }
    }

    override suspend fun markMilkSalePaid(saleId: Long, paymentMode: PaymentMode): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (callerOwnerId, callerDairyId, _) = requireAuthorizedWriteScope("milk_sale_mark_paid")
                val existing = milkSaleDao.getById(saleId) ?: return@runCatching
                if (callerOwnerId != null && existing.ownerId != callerOwnerId) {
                    throw SecurityException("Milk sale does not belong to current Owner")
                }
                if (callerDairyId != null && existing.dairyId != callerDairyId) {
                    throw SecurityException("Milk sale does not belong to current Dairy")
                }
                milkSaleDao.markPaid(saleId, paymentMode.name, System.currentTimeMillis())
            }
        }

    override suspend fun deleteMilkSale(saleId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (callerOwnerId, callerDairyId, _) = requireAuthorizedWriteScope("milk_sale_delete")
                val existing = milkSaleDao.getById(saleId) ?: return@runCatching
                if (callerOwnerId != null && existing.ownerId != callerOwnerId) {
                    throw SecurityException("Milk sale does not belong to current Owner")
                }
                if (callerDairyId != null && existing.dairyId != callerDairyId) {
                    throw SecurityException("Milk sale does not belong to current Dairy")
                }
                milkSaleDao.softDelete(saleId, System.currentTimeMillis())
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeDairyExpenses(): Flow<List<DairyExpense>> =
        observeScopedDairyId().flatMapLatest { (role, dairyId) ->
            when {
                role == SessionRole.ADMIN && dairyId == null ->
                    expenseDao.observeAllActive().map { list -> list.map { it.toDomain() } }
                role == SessionRole.OWNER && dairyId != null ->
                    expenseDao.observeActiveForDairy(dairyId).map { list -> list.map { it.toDomain() } }
                else -> flowOf(emptyList())
            }
        }

    override suspend fun createDairyExpense(
        expenseDate: String,
        category: ExpenseCategory,
        title: String,
        amount: BigDecimal,
        paymentMode: PaymentMode,
        paidTo: String?,
        remarks: String?
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTitle = title.trim()
            require(cleanTitle.isNotEmpty()) { "Expense title required" }
            val amountScaled = amount.setScale(2, RoundingMode.HALF_UP)
            require(amountScaled > BigDecimal.ZERO) { "Amount must be positive" }
            val now = System.currentTimeMillis()
            val (scopeOwnerId, scopeDairyId, actorName) = requireAuthorizedWriteScope("dairy_expense_create")
            val ownerId = scopeOwnerId ?: resolveOwnerDairyTriple().first
            val dairyId = scopeDairyId ?: resolveOwnerDairyTriple().second
            val financeDao = database.dairyFinanceDao()
            database.withTransaction {
                val seqKey = "EXP_${dairyId}_${expenseDate.take(4)}"
                val nextNum = (financeDao.getSequence(seqKey)?.lastNumber ?: 0L) + 1L
                financeDao.upsertSequence(com.omkar.dairy.data.entity.FinanceSequenceEntity(seqKey, nextNum))
                val expenseNum = "EXP-${expenseDate.take(4)}-${nextNum.toString().padStart(5, '0')}"

                val id = expenseDao.insert(
                    DairyExpenseEntity(
                        expenseDate = expenseDate,
                        category = category.name,
                        title = cleanTitle,
                        amount = amountScaled.toPlainString(),
                        paymentMode = paymentMode.name,
                        paidTo = paidTo?.trim()?.takeIf { it.isNotEmpty() },
                        remarks = remarks?.trim()?.takeIf { it.isNotEmpty() },
                        createdAt = now,
                        updatedAt = now,
                        ownerId = ownerId,
                        dairyId = dairyId,
                        expenseNumber = expenseNum,
                        paymentStatus = ExpensePaymentStatus.PAID.name,
                        createdBy = actorName,
                        updatedBy = actorName,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("EXP")
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "DAIRY_EXPENSE_RECORDED",
                        description = "$expenseNum: $cleanTitle ₹${amountScaled.toPlainString()}",
                        createdAt = now
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.EXPENSE,
                    action = AuditActionType.EXPENSE_CREATED,
                    recordId = id.toString(),
                    recordTitle = "$expenseNum • $cleanTitle",
                    newValue = "₹${amountScaled.toPlainString()} (${category.name})",
                    reasonOrRemark = remarks,
                    performedByOverride = actorName,
                    createdAtMillis = now
                )
                id
            }
        }
    }

    override suspend fun deleteDairyExpense(expenseId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val now = System.currentTimeMillis()
                val (callerOwnerId, callerDairyId, actorName) = requireAuthorizedWriteScope("dairy_expense_delete")
                database.withTransaction {
                    val existing = expenseDao.getById(expenseId) ?: return@withTransaction
                    if (callerOwnerId != null && existing.ownerId != callerOwnerId) {
                        throw SecurityException("Expense does not belong to current Owner")
                    }
                    if (callerDairyId != null && existing.dairyId != callerDairyId) {
                        throw SecurityException("Expense does not belong to current Dairy")
                    }
                    expenseDao.update(
                        existing.copy(
                            isDeleted = 1,
                            deletedAt = now,
                            deletedBy = actorName,
                            updatedBy = actorName,
                            updatedAt = now,
                            recordVersion = existing.recordVersion + 1
                        )
                    )
                    AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.EXPENSE,
                        action = AuditActionType.EXPENSE_DELETED,
                        recordId = expenseId.toString(),
                        recordTitle = "${existing.expenseNumber.ifBlank { "EXP-$expenseId" }} • ${existing.title}",
                        previousValue = "₹${existing.amount}",
                        performedByOverride = actorName,
                        createdAtMillis = now
                    )
                }
            }
        }
}
