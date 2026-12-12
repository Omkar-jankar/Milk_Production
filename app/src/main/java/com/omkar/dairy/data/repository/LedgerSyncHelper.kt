package com.omkar.dairy.data.repository

import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.LedgerAuditEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.domain.model.LedgerSourceType
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.usecase.LedgerValidation
import java.util.Locale

internal object MilkCollectionLedgerSync {

    /**
     * Synchronizes a MilkCollectionEntity with CustomerLedgerTransactionEntity inside an active
     * Room database transaction. Never creates duplicate earning rows for the same collectionId
     * and excludes PENDING rate or reversed collections from finalized earnings.
     */
    suspend fun syncInTransaction(
        database: OmkarDairyDatabase,
        collection: MilkCollectionEntity,
        actorName: String,
        now: Long
    ) {
        val ledgerDao = database.customerLedgerDao()
        val auditDao = database.ledgerAuditDao()
        val existing = ledgerDao.findBySource(
            sourceType = LedgerSourceType.MILK_COLLECTION.name,
            sourceId = collection.collectionId
        )

        val isConfirmedCalculated = !collection.isDeleted &&
            !collection.isReversed &&
            collection.rateStatus == RateStatus.CALCULATED.name &&
            !collection.totalAmount.isNullOrBlank()

        if (isConfirmedCalculated) {
            val amountStr = LedgerValidation.parseExactScale2(collection.totalAmount).toPlainString()
            val litersStr = String.format(Locale.US, "%.2f", collection.liters)
            val rateStr = collection.ratePerLiter ?: "0.00"
            val desc = "Milk (${collection.milkType} ${collection.session}): ${litersStr}L @ ₹$rateStr"

            if (existing == null) {
                val syncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
                val draft = CustomerLedgerTransactionEntity(
                    customerId = collection.customerId,
                    transactionDate = collection.collectionDate,
                    transactionType = LedgerTransactionType.MILK_EARNING.name,
                    creditAmount = amountStr,
                    debitAmount = LedgerValidation.ZERO.toPlainString(),
                    description = desc,
                    sourceType = LedgerSourceType.MILK_COLLECTION.name,
                    sourceId = collection.collectionId,
                    referenceNumber = collection.rateSourceId,
                    paymentMode = null,
                    paymentType = null,
                    status = LedgerTransactionStatus.POSTED.name,
                    reversedTransactionId = null,
                    remarks = collection.calculationVersion,
                    createdAt = collection.createdAt,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = syncUuid
                )
                val txId = ledgerDao.insert(draft)
                val saved = draft.copy(transactionId = txId)
                SyncQueueEnqueuer.enqueueLedgerTransaction(database, saved, "CREATE", now)

                auditDao.insert(
                    LedgerAuditEntity(
                        customerId = collection.customerId,
                        transactionId = txId,
                        action = "MILK_LEDGER_SYNCED",
                        actorName = actorName,
                        oldValue = null,
                        newValue = "${collection.collectionDate} | ₹$amountStr | $desc",
                        remarks = collection.calculationVersion,
                        createdAt = now
                    )
                )
            } else {
                val changed = existing.customerId != collection.customerId ||
                    existing.transactionDate != collection.collectionDate ||
                    existing.creditAmount != amountStr ||
                    existing.description != desc ||
                    existing.status != LedgerTransactionStatus.POSTED.name ||
                    existing.referenceNumber != collection.rateSourceId

                if (changed) {
                    val oldSummary = "Cust ${existing.customerId} | ${existing.transactionDate} | ₹${existing.creditAmount} | ${existing.status}"
                    val updated = existing.copy(
                        customerId = collection.customerId,
                        transactionDate = collection.collectionDate,
                        creditAmount = amountStr,
                        debitAmount = LedgerValidation.ZERO.toPlainString(),
                        description = desc,
                        referenceNumber = collection.rateSourceId,
                        status = LedgerTransactionStatus.POSTED.name,
                        remarks = collection.calculationVersion,
                        updatedAt = now,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { "TX_${existing.transactionId}" }
                    )
                    ledgerDao.update(updated)
                    SyncQueueEnqueuer.enqueueLedgerTransaction(database, updated, "UPDATE", now)

                    auditDao.insert(
                        LedgerAuditEntity(
                            customerId = collection.customerId,
                            transactionId = existing.transactionId,
                            action = "MILK_LEDGER_UPDATED",
                            actorName = actorName,
                            oldValue = oldSummary,
                            newValue = "Cust ${collection.customerId} | ${collection.collectionDate} | ₹$amountStr | POSTED",
                            remarks = collection.calculationVersion,
                            createdAt = now
                        )
                    )
                }
            }
        } else {
            // Rate is PENDING or collection soft-deleted/reversed: never keep unconfirmed/deleted earnings posted.
            if (existing != null && existing.status != LedgerTransactionStatus.REVERSED.name) {
                val oldSummary = "${existing.transactionDate} | ₹${existing.creditAmount}"
                val reasonDesc = when {
                    collection.isDeleted -> "Soft deleted (${collection.deletionReason ?: "Moved to Recycle Bin"})"
                    collection.isReversed -> "Reversed (${collection.reversedReason ?: "Corrected"})"
                    else -> "Reverted to PENDING (${collection.pendingReason ?: "UNCONFIGURED"})"
                }
                val reverted = existing.copy(
                    creditAmount = LedgerValidation.ZERO.toPlainString(),
                    status = LedgerTransactionStatus.REVERSED.name,
                    remarks = "$reasonDesc; Prev ₹${existing.creditAmount}",
                    updatedAt = now,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = existing.syncUuid.ifBlank { "TX_${existing.transactionId}" }
                )
                ledgerDao.update(reverted)
                SyncQueueEnqueuer.enqueueLedgerTransaction(database, reverted, "REVERSE_OR_CORRECT", now)

                auditDao.insert(
                    LedgerAuditEntity(
                        customerId = existing.customerId,
                        transactionId = existing.transactionId,
                        action = "MILK_LEDGER_REVERSED",
                        actorName = actorName,
                        oldValue = oldSummary,
                        newValue = reasonDesc,
                        remarks = reasonDesc,
                        createdAt = now
                    )
                )
            }
        }
    }
}
