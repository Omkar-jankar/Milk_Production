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
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.PaymentRepositoryImpl
import com.omkar.dairy.data.repository.RateRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.LedgerResult
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ReceiptResult
import com.omkar.dairy.domain.model.ReceiptStatus
import com.omkar.dairy.domain.model.ReceiptType
import com.omkar.dairy.domain.model.ShareChannel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [36],
    shadows = [ShadowPdfDocument::class, ShadowPdfDocumentPage::class]
)
class OmkarDairyReceiptRobolectricTest {

    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var rateProvider: RoomRateProvider
    private lateinit var rateRepository: RateRepositoryImpl
    private lateinit var customerRepository: CustomerRepositoryImpl
    private lateinit var collectionRepository: MilkCollectionRepositoryImpl
    private lateinit var paymentRepository: PaymentRepositoryImpl
    private lateinit var advanceRepository: AdvanceRepositoryImpl
    private lateinit var receiptRepository: ReceiptRepositoryImpl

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
        paymentRepository = PaymentRepositoryImpl(database)
        advanceRepository = AdvanceRepositoryImpl(database)
        receiptRepository = ReceiptRepositoryImpl(context, database)
    }

    @After
    fun teardown() {
        database.close()
        File(context.filesDir, "receipts").deleteRecursively()
    }

    private fun assertValidPdfFile(path: String?) {
        assertNotNull(path)
        val file = File(path!!)
        assertTrue("PDF file should exist at $path", file.exists())
        assertTrue("PDF file should be non-empty", file.length() > 100L)
        val header = file.inputStream().use { input ->
            val buf = ByteArray(5)
            val read = input.read(buf)
            if (read == 5) String(buf, Charsets.US_ASCII) else ""
        }
        assertEquals("%PDF-", header)
    }

    @Test
    fun `all five pdf receipt types generate valid pdfs enforce pending rate safety and keep unique sequential numbers`() = runBlocking {
        val customer = (customerRepository.createCustomer(
            customerName = "प्रदीप जाधव",
            mobileNumber = "9876512345",
            village = "इंदापूर",
            fullAddress = null,
            milkType = MilkType.BOTH,
            accountStartDate = "2026-11-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data

        val cowChart = (rateRepository.createRateChart(
            chartName = "Cow Active",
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
            rateRaw = "42.00",
            effectiveFrom = "2026-11-01",
            remarks = null,
            status = RateEntryStatus.ACTIVE
        )
        rateRepository.activateRateChart(cowChart.rateChartId)

        val calcCollection = (collectionRepository.saveCollection(
            customerId = customer.customerId,
            collectionDate = "2026-11-10",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.0,
            snf = 8.5
        ) as CollectionResult.Success).data

        val blockedPending = collectionRepository.saveCollection(
            customerId = customer.customerId,
            collectionDate = "2026-11-11",
            session = CollectionSession.EVENING,
            milkType = MilkType.BUFFALO,
            liters = 6.0,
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
                collectionDate = "2026-11-11",
                session = CollectionSession.EVENING.name,
                milkType = MilkType.BUFFALO.name,
                liters = 6.0,
                fat = 6.5,
                snf = 9.0,
                rateStatus = RateStatus.PENDING.name,
                pendingReason = "NO_ACTIVE_CHART",
                createdAt = System.currentTimeMillis(),
                modifiedAt = System.currentTimeMillis()
            )
        )
        val pendingCollection = collectionRepository.getCollectionById(pendingColId)!!
        assertEquals(RateStatus.PENDING, pendingCollection.rateStatus)

        val paymentTx = (paymentRepository.recordPayment(
            customerId = customer.customerId,
            paymentDate = "2026-11-12",
            amount = BigDecimal("200.00"),
            paymentType = PaymentType.REGULAR_PAYMENT,
            paymentMode = PaymentMode.UPI,
            referenceNumber = "UPI-5511",
            remarks = "Part payment",
            confirmOverpayment = false
        ) as LedgerResult.Success).data

        val advance = (advanceRepository.giveAdvance(
            customerId = customer.customerId,
            advanceDate = "2026-11-13",
            amount = BigDecimal("500.00"),
            paymentMode = PaymentMode.CASH,
            purpose = "Feed",
            referenceNumber = null,
            remarks = null
        ) as LedgerResult.Success).data

        // 1. Milk Collection PDF (CALCULATED)
        val milkRes1 = receiptRepository.generateMilkCollectionReceipt(
            calcCollection.collectionId,
            AppLanguage.MARATHI
        )
        assertTrue("Expected Success but got $milkRes1", milkRes1 is ReceiptResult.Success)
        val milkPdf1 = (milkRes1 as ReceiptResult.Success).data
        assertEquals(ReceiptType.MILK_COLLECTION, milkPdf1.receiptType)
        assertEquals(ReceiptStatus.GENERATED, milkPdf1.status)
        assertEquals(BigDecimal("420.00"), milkPdf1.amount)
        assertValidPdfFile(milkPdf1.fileUri)

        // 2. Milk Collection PDF (PENDING -> no fabricated amount)
        val milkPdf2 = (receiptRepository.generateMilkCollectionReceipt(
            pendingCollection.collectionId,
            AppLanguage.ENGLISH
        ) as ReceiptResult.Success).data
        assertEquals(RateStatus.PENDING, milkPdf2.rateStatusSnapshot)
        assertNull(milkPdf2.amount)
        assertNotEquals(milkPdf1.receiptNumber, milkPdf2.receiptNumber)
        assertValidPdfFile(milkPdf2.fileUri)

        // 3. Payment Receipt PDF
        val payPdf = (receiptRepository.generatePaymentReceipt(
            paymentTx.transactionId,
            AppLanguage.MARATHI
        ) as ReceiptResult.Success).data
        assertEquals(ReceiptType.PAYMENT, payPdf.receiptType)
        assertEquals(BigDecimal("200.00"), payPdf.amount)
        assertValidPdfFile(payPdf.fileUri)

        // 4. Advance Receipt PDF
        val advPdf = (receiptRepository.generateAdvanceReceipt(
            advance.advanceId,
            AppLanguage.MARATHI
        ) as ReceiptResult.Success).data
        assertEquals(ReceiptType.ADVANCE, advPdf.receiptType)
        assertEquals(BigDecimal("500.00"), advPdf.amount)
        assertValidPdfFile(advPdf.fileUri)

        // 5. Customer Ledger Statement PDF
        val stmtPdf = (receiptRepository.generateCustomerStatementReceipt(
            customerId = customer.customerId,
            startDate = "2026-11-01",
            endDate = "2026-11-30",
            language = AppLanguage.MARATHI
        ) as ReceiptResult.Success).data
        assertEquals(ReceiptType.CUSTOMER_LEDGER_STATEMENT, stmtPdf.receiptType)
        assertValidPdfFile(stmtPdf.fileUri)

        // 6. Monthly Statement Data & Monthly Statement PDF
        val monthlyData = receiptRepository.getMonthlyStatementData(customer.customerId, 11, 2026)
        assertNotNull(monthlyData)
        assertEquals(10.0, monthlyData!!.morningCowLiters, 0.001)
        assertEquals(6.0, monthlyData.eveningBuffaloLiters, 0.001)
        assertEquals(1, monthlyData.pendingRateCount)
        assertEquals(BigDecimal("420.00"), monthlyData.totalConfirmedMilkAmount)

        val monthlyPdf = (receiptRepository.generateMonthlyStatementReceipt(
            customerId = customer.customerId,
            month = 11,
            year = 2026,
            language = AppLanguage.ENGLISH
        ) as ReceiptResult.Success).data
        assertEquals(ReceiptType.MONTHLY_STATEMENT, monthlyPdf.receiptType)
        assertValidPdfFile(monthlyPdf.fileUri)

        // 7. Regeneration preserves original receiptNumber and sets status REGENERATED
        val regen = (receiptRepository.regenerateReceipt(milkPdf1.receiptId, AppLanguage.ENGLISH) as ReceiptResult.Success).data
        assertEquals(milkPdf1.receiptNumber, regen.receiptNumber)
        assertEquals(ReceiptStatus.REGENERATED, regen.status)
        assertValidPdfFile(regen.fileUri)

        // 8. Share logging updates status to SHARED and logs audit entry
        receiptRepository.recordShareInitiated(
            customerId = customer.customerId,
            receiptId = payPdf.receiptId,
            channel = ShareChannel.WHATSAPP,
            recipientMobile = customer.mobileNumber,
            summary = "Payment confirmation"
        )
        val refreshedPayPdf = receiptRepository.observeReceiptById(payPdf.receiptId).first()
        assertEquals(ReceiptStatus.SHARED, refreshedPayPdf?.status)

        val history = receiptRepository.observeReceiptsForCustomer(customer.customerId).first()
        assertEquals(6, history.size)
        assertEquals(6, history.map { it.receiptNumber }.toSet().size)
    }

    @Test
    fun `migration 5 to 6 adds receipt tables without erasing existing v5 data`() {
        val dbName = "migration_5_6_omkar.db"
        context.deleteDatabase(dbName)
        val v5Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS customers (customerId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, customerCode TEXT NOT NULL, customerName TEXT NOT NULL, mobileNumber TEXT NOT NULL, normalizedMobileNumber TEXT NOT NULL, village TEXT NOT NULL, fullAddress TEXT, milkType TEXT NOT NULL, accountStartDate TEXT NOT NULL, status TEXT NOT NULL, remarks TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                        db.execSQL("INSERT INTO customers (customerId, customerCode, customerName, mobileNumber, normalizedMobileNumber, village, milkType, accountStartDate, status, createdAt, updatedAt) VALUES (1, 'CUST-00001', 'रामचंद्र', '9876543210', '9876543210', 'सातारा', 'COW', '2026-11-01', 'ACTIVE', 100, 100)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build()
        )

        val db = v5Helper.writableDatabase
        OmkarDairyDatabase.MIGRATION_5_6.migrate(db)

        val tablesCursor = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('receipts','receipt_sequences')")
        assertEquals(2, tablesCursor.count)
        tablesCursor.close()

        val custCursor = db.query("SELECT customerCode, customerName FROM customers WHERE customerId = 1")
        assertTrue(custCursor.moveToFirst())
        assertEquals("CUST-00001", custCursor.getString(0))
        custCursor.close()

        db.close()
        context.deleteDatabase(dbName)
    }
}
