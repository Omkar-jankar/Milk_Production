package com.omkar.dairy

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.repository.AdvanceRepositoryImpl
import com.omkar.dairy.data.repository.CustomerLedgerRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.PaymentRepositoryImpl
import com.omkar.dairy.data.repository.RateRepositoryImpl
import com.omkar.dairy.domain.model.AdvanceStatus
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.LedgerError
import com.omkar.dairy.domain.model.LedgerResult
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.ManualAdjustmentType
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OmkarDairyLedgerRobolectricTest {

    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var rateProvider: RoomRateProvider
    private lateinit var rateRepository: RateRepositoryImpl
    private lateinit var customerRepository: CustomerRepositoryImpl
    private lateinit var collectionRepository: MilkCollectionRepositoryImpl
    private lateinit var ledgerRepository: CustomerLedgerRepositoryImpl
    private lateinit var paymentRepository: PaymentRepositoryImpl
    private lateinit var advanceRepository: AdvanceRepositoryImpl

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        rateProvider = RoomRateProvider(database)
        rateRepository = RateRepositoryImpl(database, rateProvider)
        customerRepository = CustomerRepositoryImpl(database)
        collectionRepository = MilkCollectionRepositoryImpl(database, rateProvider)
        ledgerRepository = CustomerLedgerRepositoryImpl(database)
        paymentRepository = PaymentRepositoryImpl(database)
        advanceRepository = AdvanceRepositoryImpl(database)
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun `milk collection ledger sync updates without duplicates and integrates payments advances reversals and statement`() = runBlocking {
        val customer = (customerRepository.createCustomer(
            customerName = "Suresh Mane",
            mobileNumber = "9876500111",
            village = "Satara",
            fullAddress = null,
            milkType = MilkType.BOTH,
            accountStartDate = "2026-11-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data

        // 1. Create active Cow rate chart (40.00)
        val cowChart = (rateRepository.createRateChart(
            chartName = "Cow Standard",
            milkType = MilkType.COW,
            effectiveFrom = "2026-11-01",
            effectiveTo = null,
            remarks = null
        ) as RateResult.Success).data
        rateRepository.addRateEntry(
            rateChartId = cowChart.rateChartId,
            entryMode = RateEntryMode.EXACT,
            fatRaw = "4.0",
            snfRaw = "8.5",
            fatMinRaw = "",
            fatMaxRaw = "",
            snfMinRaw = "",
            snfMaxRaw = "",
            rateRaw = "40.00",
            effectiveFrom = "2026-11-01",
            remarks = null,
            status = RateEntryStatus.ACTIVE
        )
        rateRepository.activateRateChart(cowChart.rateChartId)

        // 2. Save confirmed Cow collection (10L @ 40 = 400.00) -> auto creates 1 MILK_EARNING tx
        val col1 = (collectionRepository.saveCollection(
            customerId = customer.customerId,
            collectionDate = "2026-11-10",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.0,
            snf = 8.5
        ) as CollectionResult.Success).data
        assertEquals(RateStatus.CALCULATED, col1.rateStatus)

        var summary = ledgerRepository.observeCustomerFinancialSummary(customer.customerId).first()!!
        assertEquals(BigDecimal("400.00"), summary.totalMilkAmount)
        assertEquals(BigDecimal("400.00"), summary.outstandingPayableBalance)

        // 3. Edit same collection to 15L (= 600.00) -> updates existing MILK_EARNING without duplicate row
        collectionRepository.updateCollection(
            collectionId = col1.collectionId,
            customerId = customer.customerId,
            collectionDate = "2026-11-10",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 15.0,
            fat = 4.0,
            snf = 8.5
        )
        val txListAfterEdit = ledgerRepository.observeCustomerTransactionsWithBalance(customer.customerId).first()
        val milkTxCount = txListAfterEdit.count { it.transaction.transactionType == LedgerTransactionType.MILK_EARNING }
        assertEquals(1, milkTxCount)
        assertEquals(BigDecimal("600.00"), txListAfterEdit.first().transaction.creditAmount)

        // 4. Unrated Buffalo collection is blocked on save; insert synthetic legacy PENDING row to verify isolation & recalculation
        val blockedPending = collectionRepository.saveCollection(
            customerId = customer.customerId,
            collectionDate = "2026-11-12",
            session = CollectionSession.EVENING,
            milkType = MilkType.BUFFALO,
            liters = 5.0,
            fat = 6.5,
            snf = 9.0
        )
        assertEquals(CollectionResult.Failure(com.omkar.dairy.domain.model.CollectionError.RATE_NOT_AVAILABLE), blockedPending)
        val pendingColId = database.milkCollectionDao().insert(
            com.omkar.dairy.data.entity.MilkCollectionEntity(
                customerId = customer.customerId,
                customerCodeSnapshot = customer.customerCode,
                customerNameSnapshot = customer.customerName,
                mobileNumberSnapshot = customer.mobileNumber,
                collectionDate = "2026-11-12",
                session = CollectionSession.EVENING.name,
                milkType = MilkType.BUFFALO.name,
                liters = 5.0,
                fat = 6.5,
                snf = 9.0,
                rateStatus = RateStatus.PENDING.name,
                pendingReason = "NO_ACTIVE_CHART",
                createdAt = System.currentTimeMillis(),
                modifiedAt = System.currentTimeMillis()
            )
        )
        val pendingCol = collectionRepository.getCollectionById(pendingColId)!!
        assertEquals(RateStatus.PENDING, pendingCol.rateStatus)

        summary = ledgerRepository.observeCustomerFinancialSummary(customer.customerId).first()!!
        assertEquals(BigDecimal("600.00"), summary.totalMilkAmount)
        assertEquals(1, summary.pendingMilkCount)

        // Now add Buffalo rate (60.00) and recalculate pending -> automatically syncs 300.00 to ledger
        val bufChart = (rateRepository.createRateChart(
            chartName = "Buffalo Standard",
            milkType = MilkType.BUFFALO,
            effectiveFrom = "2026-11-01",
            effectiveTo = null,
            remarks = null
        ) as RateResult.Success).data
        rateRepository.addRateEntry(
            rateChartId = bufChart.rateChartId,
            entryMode = RateEntryMode.EXACT,
            fatRaw = "6.5",
            snfRaw = "9.0",
            fatMinRaw = "",
            fatMaxRaw = "",
            snfMinRaw = "",
            snfMaxRaw = "",
            rateRaw = "60.00",
            effectiveFrom = "2026-11-01",
            remarks = null,
            status = RateEntryStatus.ACTIVE
        )
        rateRepository.activateRateChart(bufChart.rateChartId)
        rateRepository.recalculatePendingCollections(listOf(pendingCol.collectionId))

        summary = ledgerRepository.observeCustomerFinancialSummary(customer.customerId).first()!!
        assertEquals(BigDecimal("900.00"), summary.totalMilkAmount)
        assertEquals(0, summary.pendingMilkCount)

        // 5. Record Payment (400.00 UPI) & verify duplicate submission block
        val paymentRes = paymentRepository.recordPayment(
            customerId = customer.customerId,
            paymentDate = "2026-11-15",
            amount = BigDecimal("400.00"),
            paymentType = PaymentType.REGULAR_PAYMENT,
            paymentMode = PaymentMode.PHONEPE,
            referenceNumber = "UTR12345",
            remarks = "Part settlement",
            confirmOverpayment = false
        )
        assertTrue(paymentRes is LedgerResult.Success)
        val duplicatePay = paymentRepository.recordPayment(
            customerId = customer.customerId,
            paymentDate = "2026-11-15",
            amount = BigDecimal("400.00"),
            paymentType = PaymentType.REGULAR_PAYMENT,
            paymentMode = PaymentMode.PHONEPE,
            referenceNumber = "UTR12345",
            remarks = "Part settlement",
            confirmOverpayment = false
        )
        assertEquals(LedgerError.DUPLICATE_PAYMENT_SUBMISSION, (duplicatePay as LedgerResult.Failure).error)

        summary = ledgerRepository.observeCustomerFinancialSummary(customer.customerId).first()!!
        assertEquals(BigDecimal("500.00"), summary.outstandingPayableBalance)

        // 6. Give Advance (1000.00), verify separate from payable, adjust 300.00 against milk bill
        val advance = (advanceRepository.giveAdvance(
            customerId = customer.customerId,
            advanceDate = "2026-11-16",
            amount = BigDecimal("1000.00"),
            paymentMode = PaymentMode.CASH,
            purpose = "Cattle feed purchase",
            referenceNumber = null,
            remarks = null
        ) as LedgerResult.Success).data
        assertEquals(AdvanceStatus.ACTIVE, advance.status)
        assertEquals(BigDecimal("1000.00"), advance.remainingAmount)

        // Outstanding payable remains 500.00 until explicitly adjusted
        summary = ledgerRepository.observeCustomerFinancialSummary(customer.customerId).first()!!
        assertEquals(BigDecimal("500.00"), summary.outstandingPayableBalance)
        assertEquals(BigDecimal("1000.00"), summary.remainingAdvanceBalance)

        val adjRes = advanceRepository.adjustAdvance(
            advanceId = advance.advanceId,
            adjustmentDate = "2026-11-18",
            amount = BigDecimal("300.00"),
            remarks = "Deduct from Nov bill",
            confirmOverPayable = false
        )
        assertTrue(adjRes is LedgerResult.Success)
        summary = ledgerRepository.observeCustomerFinancialSummary(customer.customerId).first()!!
        assertEquals(BigDecimal("200.00"), summary.outstandingPayableBalance)
        assertEquals(BigDecimal("700.00"), summary.remainingAdvanceBalance)

        // 7. Reverse the Advance Adjustment and confirm remaining advance restores to 1000.00 & payable to 500.00
        val adjTx = ledgerRepository.observeCustomerTransactionsWithBalance(customer.customerId).first()
            .first { it.transaction.transactionType == LedgerTransactionType.ADVANCE_ADJUSTMENT }.transaction
        val reverseRes = ledgerRepository.reverseTransaction(adjTx.transactionId, "Wrong deduction entry")
        assertTrue(reverseRes is LedgerResult.Success)

        summary = ledgerRepository.observeCustomerFinancialSummary(customer.customerId).first()!!
        assertEquals(BigDecimal("500.00"), summary.outstandingPayableBalance)
        assertEquals(BigDecimal("1000.00"), summary.remainingAdvanceBalance)

        // 8. Record Advance Cash Return via PaymentType.ADVANCE_RETURN (FIFO)
        val returnRes = paymentRepository.recordPayment(
            customerId = customer.customerId,
            paymentDate = "2026-11-19",
            amount = BigDecimal("250.00"),
            paymentType = PaymentType.ADVANCE_RETURN,
            paymentMode = PaymentMode.CASH,
            referenceNumber = null,
            remarks = "Cash repaid",
            confirmOverpayment = false
        )
        assertTrue(returnRes is LedgerResult.Success)
        summary = ledgerRepository.observeCustomerFinancialSummary(customer.customerId).first()!!
        assertEquals(BigDecimal("750.00"), summary.remainingAdvanceBalance)

        // 9. Manual credit adjustment & audit trail + Statement Data check
        val manualRes = ledgerRepository.recordManualAdjustment(
            customerId = customer.customerId,
            adjustmentDate = "2026-11-20",
            adjustmentType = ManualAdjustmentType.CREDIT_PAYABLE,
            amount = BigDecimal("50.00"),
            reason = "Quality bonus",
            remarks = null
        )
        assertTrue(manualRes is LedgerResult.Success)
        val audits = ledgerRepository.observeCustomerAudits(customer.customerId).first()
        assertTrue(audits.isNotEmpty())

        val statementEndDate = maxOf("2026-11-30", DateTimeFormatterUtil.todayIsoDate())
        val statement = ledgerRepository.getCustomerStatementData(customer.customerId, "2026-11-01", statementEndDate)
        assertNotNull(statement)
        assertEquals(BigDecimal("550.00"), statement!!.closingPayableBalance)
        assertEquals(BigDecimal("900.00"), statement.periodMilkAmount)
        assertEquals(BigDecimal("400.00"), statement.periodPayments)
    }

    @Test
    fun `migration 4 to 5 preserves existing tables and idempotently backfills calculated collections`() {
        val dbName = "migration_4_5_omkar.db"
        context.deleteDatabase(dbName)
        val v4Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS customers (customerId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, customerCode TEXT NOT NULL, customerName TEXT NOT NULL, mobileNumber TEXT NOT NULL, normalizedMobileNumber TEXT NOT NULL, village TEXT NOT NULL, fullAddress TEXT, milkType TEXT NOT NULL, accountStartDate TEXT NOT NULL, status TEXT NOT NULL, remarks TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                        db.execSQL("INSERT INTO customers (customerId, customerCode, customerName, mobileNumber, normalizedMobileNumber, village, milkType, accountStartDate, status, createdAt, updatedAt) VALUES (1, 'CUST-00001', 'Ganesh', '9876543210', '9876543210', 'Pune', 'COW', '2026-11-01', 'ACTIVE', 100, 100)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS milk_collections (collectionId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, customerId INTEGER NOT NULL, customerCodeSnapshot TEXT NOT NULL, customerNameSnapshot TEXT NOT NULL, mobileNumberSnapshot TEXT NOT NULL, collectionDate TEXT NOT NULL, session TEXT NOT NULL, milkType TEXT NOT NULL, liters REAL NOT NULL, fat REAL NOT NULL, snf REAL NOT NULL, ratePerLiter TEXT, totalAmount TEXT, rateStatus TEXT NOT NULL, rateSourceId TEXT, calculationVersion TEXT, pendingReason TEXT, createdAt INTEGER NOT NULL, modifiedAt INTEGER NOT NULL)")
                        db.execSQL("INSERT INTO milk_collections (collectionId, customerId, customerCodeSnapshot, customerNameSnapshot, mobileNumberSnapshot, collectionDate, session, milkType, liters, fat, snf, ratePerLiter, totalAmount, rateStatus, rateSourceId, calculationVersion, pendingReason, createdAt, modifiedAt) VALUES (10, 1, 'CUST-00001', 'Ganesh', '9876543210', '2026-11-20', 'MORNING', 'COW', 10.0, 4.2, 8.5, '40.00', '400.00', 'CALCULATED', 'CHART:1', 'V1', NULL, 100, 100)")
                        db.execSQL("INSERT INTO milk_collections (collectionId, customerId, customerCodeSnapshot, customerNameSnapshot, mobileNumberSnapshot, collectionDate, session, milkType, liters, fat, snf, ratePerLiter, totalAmount, rateStatus, rateSourceId, calculationVersion, pendingReason, createdAt, modifiedAt) VALUES (11, 1, 'CUST-00001', 'Ganesh', '9876543210', '2026-11-21', 'EVENING', 'BUFFALO', 5.0, 6.0, 8.8, NULL, NULL, 'PENDING', NULL, NULL, 'NO_ACTIVE_CHART', 200, 200)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build()
        )

        val db = v4Helper.writableDatabase
        OmkarDairyDatabase.MIGRATION_4_5.migrate(db)

        // Verify all 4 Phase 5 tables exist
        val tablesCursor = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('customer_ledger_transactions','customer_advances','advance_adjustments','ledger_audits')")
        assertEquals(4, tablesCursor.count)
        tablesCursor.close()

        // Only CALCULATED collection (id=10) is backfilled; PENDING (id=11) is excluded
        val txCursor = db.query("SELECT sourceId, creditAmount, transactionType, status FROM customer_ledger_transactions")
        assertEquals(1, txCursor.count)
        assertTrue(txCursor.moveToFirst())
        assertEquals(10L, txCursor.getLong(0))
        assertEquals("400.00", txCursor.getString(1))
        assertEquals("MILK_EARNING", txCursor.getString(2))
        assertEquals("POSTED", txCursor.getString(3))
        txCursor.close()

        db.close()
        context.deleteDatabase(dbName)
    }
}
