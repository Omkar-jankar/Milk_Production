package com.omkar.dairy

import android.app.Application
import android.content.Context
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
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
import com.omkar.dairy.data.repository.ReportRepositoryImpl
import com.omkar.dairy.data.repository.SettingsRepositoryImpl
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.domain.model.ReportPdfResult
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.reports.FinancialSummaryScreen
import com.omkar.dairy.presentation.reports.ReportEmptyCard
import com.omkar.dairy.presentation.reports.ReportViewModel
import com.omkar.dairy.presentation.reports.ReportsDashboardScreen
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import java.io.File
import java.io.OutputStream
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [36],
    application = Application::class,
    shadows = [ShadowPdfDocument::class, ShadowPdfDocumentPage::class]
)
class OmkarDairyReportRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var rateProvider: RoomRateProvider
    private lateinit var rateRepository: RateRepositoryImpl
    private lateinit var customerRepository: CustomerRepositoryImpl
    private lateinit var collectionRepository: MilkCollectionRepositoryImpl
    private lateinit var paymentRepository: PaymentRepositoryImpl
    private lateinit var advanceRepository: AdvanceRepositoryImpl
    private lateinit var settingsRepository: SettingsRepositoryImpl
    private lateinit var reportRepository: ReportRepositoryImpl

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
        settingsRepository = SettingsRepositoryImpl(database)
        reportRepository = ReportRepositoryImpl(context, database)
    }

    @After
    fun teardown() {
        database.close()
        File(context.filesDir, "reports").deleteRecursively()
    }

    private fun assertValidPdf(result: ReportPdfResult) {
        assertTrue("Expected Success PDF result, got $result", result is ReportPdfResult.Success)
        val pdf = (result as ReportPdfResult.Success).pdf
        assertTrue(pdf.file.exists())
        assertTrue(pdf.file.length() > 100L)
        assertTrue(pdf.pageCount >= 1)
        val header = pdf.file.inputStream().use { input ->
            val buf = ByteArray(5)
            val n = input.read(buf)
            if (n == 5) String(buf, Charsets.US_ASCII) else ""
        }
        assertEquals("%PDF-", header)
    }

    @Test
    fun `all report pdf exports generate valid pdfs in marathi and english and record audits`() = runBlocking {
        val c1 = (customerRepository.createCustomer(
            customerName = "गणेश पवार",
            mobileNumber = "9822110011",
            village = "बारामती",
            fullAddress = null,
            milkType = MilkType.BOTH,
            accountStartDate = "2026-11-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data

        collectionRepository.saveCollection(
            customerId = c1.customerId,
            collectionDate = "2026-11-15",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.0,
            snf = 8.5
        )
        paymentRepository.recordPayment(
            customerId = c1.customerId,
            paymentDate = "2026-11-15",
            amount = BigDecimal("200.00"),
            paymentType = PaymentType.REGULAR_PAYMENT,
            paymentMode = PaymentMode.UPI,
            referenceNumber = "UTR123",
            remarks = null,
            confirmOverpayment = true
        )
        advanceRepository.giveAdvance(
            customerId = c1.customerId,
            advanceDate = "2026-11-15",
            amount = BigDecimal("100.00"),
            paymentMode = PaymentMode.CASH,
            purpose = "खाद्य",
            referenceNumber = null,
            remarks = null
        )

        assertValidPdf(reportRepository.generateDailyReportPdf("2026-11-15", "2026-11-15", AppLanguage.MARATHI))
        assertValidPdf(reportRepository.generateMonthlyReportPdf(11, 2026, AppLanguage.ENGLISH))
        assertValidPdf(reportRepository.generateYearlyReportPdf(2026, AppLanguage.MARATHI))
        assertValidPdf(reportRepository.generateCustomerReportPdf(c1.customerId, "2026-11-01", "2026-11-30", AppLanguage.MARATHI))
        assertValidPdf(reportRepository.generateMilkTypeReportPdf(MilkType.COW, "2026-11-01", "2026-11-30", AppLanguage.ENGLISH))
        assertValidPdf(reportRepository.generateSessionReportPdf(CollectionSession.MORNING, "2026-11-01", "2026-11-30", AppLanguage.MARATHI))
        assertValidPdf(reportRepository.generatePaymentReportPdf("2026-11-01", "2026-11-30", AppLanguage.MARATHI))
        assertValidPdf(reportRepository.generateAdvanceReportPdf("2026-11-01", "2026-11-30", AppLanguage.ENGLISH))
        assertValidPdf(reportRepository.generateOutstandingReportPdf(AppLanguage.MARATHI))
        assertValidPdf(reportRepository.generateFinancialSummaryPdf("2026-11-01", "2026-11-30", AppLanguage.ENGLISH))

        // Add enough collections across distinct dates to trigger multi-page PDF pagination
        repeat(35) { i ->
            val date = if (i < 31) {
                String.format(java.util.Locale.US, "2026-10-%02d", i + 1)
            } else {
                String.format(java.util.Locale.US, "2026-11-%02d", i - 30)
            }
            val session = if (i % 2 == 0) CollectionSession.MORNING else CollectionSession.EVENING
            collectionRepository.saveCollection(
                customerId = c1.customerId,
                collectionDate = date,
                session = session,
                milkType = MilkType.COW,
                liters = 5.0 + (i % 5),
                fat = 4.0,
                snf = 8.5
            )
        }
        val multiPageResult = reportRepository.generateDailyReportPdf("2026-10-01", "2026-11-16", AppLanguage.MARATHI)
        assertValidPdf(multiPageResult)
        val multiPagePdf = (multiPageResult as ReportPdfResult.Success).pdf
        assertTrue("Expected multi-page PDF >= 2 pages, got ${multiPagePdf.pageCount}", multiPagePdf.pageCount >= 2)

        val audits = reportRepository.observeRecentReportAudits(20).first()
        assertEquals(11, audits.size)
    }

    @Test
    fun `migration 6 to 7 adds report_audits table without losing v6 data`() {
        val dbName = "migration_6_7_test.db"
        context.deleteDatabase(dbName)
        val callback = object : SupportSQLiteOpenHelper.Callback(6) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `customers` (`customerId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `customerCode` TEXT NOT NULL, `customerName` TEXT NOT NULL, `mobileNumber` TEXT NOT NULL, `normalizedMobileNumber` TEXT NOT NULL, `village` TEXT NOT NULL, `fullAddress` TEXT, `milkType` TEXT NOT NULL, `accountStartDate` TEXT NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("INSERT INTO `customers` (`customerId`,`customerCode`,`customerName`,`mobileNumber`,`normalizedMobileNumber`,`village`,`milkType`,`accountStartDate`,`status`,`createdAt`,`updatedAt`) VALUES (1,'CUST-00001','विजय','9999999999','9999999999','पुणे','COW','2026-01-01','ACTIVE',100,100)")
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callback)
                .build()
        )
        val db = helper.writableDatabase
        OmkarDairyDatabase.MIGRATION_6_7.migrate(db)

        val custCursor = db.query("SELECT customerName FROM customers WHERE customerId = 1")
        assertTrue(custCursor.moveToFirst())
        assertEquals("विजय", custCursor.getString(0))
        custCursor.close()

        val auditTableCursor = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='report_audits'")
        assertTrue(auditTableCursor.moveToFirst())
        auditTableCursor.close()

        db.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun `reports dashboard renders all 12 categories and financial summary displays unavailable card`() {
        val vm = ReportViewModel(reportRepository, customerRepository, settingsRepository)
        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.MARATHI) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.MARATHI) {
                    ReportsDashboardScreen(
                        viewModel = vm,
                        onBack = {},
                        onOpenCategory = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reports_dashboard_screen").assertIsDisplayed()
        ReportCategory.entries.forEach { cat ->
            composeRule.onNodeWithTag("reports_dashboard_screen")
                .performScrollToNode(hasTestTag("report_cat_${cat.name}"))
            composeRule.onNodeWithTag("report_cat_${cat.name}").assertIsDisplayed()
        }
    }

    @Test
    fun `empty report card renders clearly when no database records match`() {
        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                    ReportEmptyCard()
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("report_empty_card").assertIsDisplayed()
    }

    @Test
    fun `financial summary screen displays unavailable expenses and profit card`() {
        val vm = ReportViewModel(reportRepository, customerRepository, settingsRepository)
        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                    FinancialSummaryScreen(
                        viewModel = vm,
                        onBack = {},
                        onExportPdf = {}
                    )
                }
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.financialSummaryReport.value != null
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("financial_summary_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("financial_summary_screen")
            .performScrollToNode(hasTestTag("financial_unavailable_card"))
        composeRule.onNodeWithTag("financial_unavailable_card").assertIsDisplayed()
    }
}

@Implements(PdfDocument::class)
class ShadowPdfDocument {
    private var openPage: PdfDocument.Page? = null
    private var finishedPagesCount = 0
    private var closed = false

    @Implementation
    fun __constructor__() {
        closed = false
        finishedPagesCount = 0
        openPage = null
    }

    @Implementation
    fun startPage(pageInfo: PdfDocument.PageInfo?): PdfDocument.Page {
        check(!closed) { "document is closed!" }
        check(openPage == null) { "cannot start page before finishing previous page" }
        val page = Shadow.newInstanceOf(PdfDocument.Page::class.java)
        val pageShadow = Shadow.extract<ShadowPdfDocumentPage>(page)
        pageShadow.initPage(pageInfo)
        openPage = page
        return page
    }

    @Implementation
    fun finishPage(page: PdfDocument.Page?) {
        check(!closed) { "document is closed!" }
        check(page != null && page === openPage) { "page is not active" }
        val pageShadow = Shadow.extract<ShadowPdfDocumentPage>(page)
        pageShadow.markFinished()
        openPage = null
        finishedPagesCount += 1
    }

    @Implementation
    fun writeTo(out: OutputStream) {
        check(!closed) { "document is closed!" }
        val pdfBytes = buildString {
            append("%PDF-1.4\n")
            append("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n")
            append("2 0 obj << /Type /Pages /Count $finishedPagesCount /Kids [3 0 R] >> endobj\n")
            append("3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] >> endobj\n")
            append("xref\n0 4\n0000000000 65535 f \ntrailer << /Size 4 /Root 1 0 R >>\nstartxref\n9\n%%EOF\n")
        }.toByteArray(Charsets.US_ASCII)
        out.write(pdfBytes)
        out.flush()
    }

    @Implementation
    fun close() {
        closed = true
        openPage = null
    }
}

@Implements(PdfDocument.Page::class)
class ShadowPdfDocumentPage {
    private var canvas: Canvas = Canvas()
    private var info: PdfDocument.PageInfo? = null
    private var finished = false

    fun initPage(pageInfo: PdfDocument.PageInfo?) {
        info = pageInfo
        canvas = Canvas()
        finished = false
    }

    fun markFinished() {
        finished = true
    }

    @Implementation
    fun getCanvas(): Canvas = canvas

    @Implementation
    fun getInfo(): PdfDocument.PageInfo? = info
}
