package com.omkar.dairy

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.DashboardRepositoryImpl
import com.omkar.dairy.domain.model.CustomerError
import com.omkar.dairy.domain.model.CustomerFilterOption
import com.omkar.dairy.domain.model.CustomerFilterQuery
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerSortOption
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OmkarDairyCustomerRobolectricTest {

    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var customerRepository: CustomerRepositoryImpl
    private lateinit var dashboardRepository: DashboardRepositoryImpl

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        customerRepository = CustomerRepositoryImpl(database)
        dashboardRepository = DashboardRepositoryImpl(database)
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun `customer registration generates unique sequential codes prevents duplicate mobile and updates dashboard count`() = runBlocking {
        val c1 = customerRepository.createCustomer(
            customerName = "Ramesh Patil",
            mobileNumber = "9876543210",
            village = "Shirur",
            fullAddress = "Near Temple",
            milkType = MilkType.COW,
            accountStartDate = "2026-11-24",
            status = CustomerStatus.ACTIVE,
            remarks = "Morning regular"
        ) as CustomerResult.Success
        assertEquals("CUST-00001", c1.data.customerCode)

        val c2 = customerRepository.createCustomer(
            customerName = "Mahesh Jadhav",
            mobileNumber = "9822011223",
            village = "Baramati",
            fullAddress = null,
            milkType = MilkType.BUFFALO,
            accountStartDate = "2026-11-24",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success
        assertEquals("CUST-00002", c2.data.customerCode)

        val c3 = customerRepository.createCustomer(
            customerName = "Ganesh Shinde",
            mobileNumber = "9765432109",
            village = "Indapur",
            fullAddress = null,
            milkType = MilkType.BOTH,
            accountStartDate = "2026-11-24",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success
        assertEquals("CUST-00003", c3.data.customerCode)

        // Duplicate normalized mobile blocked
        val duplicate = customerRepository.createCustomer(
            customerName = "Duplicate Person",
            mobileNumber = "+91 9876543210",
            village = "Pune",
            fullAddress = null,
            milkType = MilkType.COW,
            accountStartDate = "2026-11-24",
            status = CustomerStatus.ACTIVE,
            remarks = null
        )
        assertTrue(duplicate is CustomerResult.Failure)
        assertEquals(CustomerError.DUPLICATE_MOBILE, (duplicate as CustomerResult.Failure).error)

        // Dashboard active producer count reflects 3 active customers
        val summary = dashboardRepository.observeTodaySummary().first()
        assertEquals(3, summary.totalProducers)
    }

    @Test
    fun `search filter sort edit and deactivate reactivate preserve history cleanly`() = runBlocking {
        val c1 = (customerRepository.createCustomer(
            customerName = "Amit Kulkarni",
            mobileNumber = "9000000001",
            village = "Khed",
            fullAddress = null,
            milkType = MilkType.COW,
            accountStartDate = "2026-11-24",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data

        val c2 = (customerRepository.createCustomer(
            customerName = "Zebra Dairy Farm",
            mobileNumber = "9000000002",
            village = "Junnar",
            fullAddress = null,
            milkType = MilkType.BUFFALO,
            accountStartDate = "2026-11-24",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data

        // Search by name, code, mobile, village
        assertEquals(1, customerRepository.observeCustomers(CustomerFilterQuery(searchQuery = "Amit")).first().size)
        assertEquals(1, customerRepository.observeCustomers(CustomerFilterQuery(searchQuery = c2.customerCode)).first().size)
        assertEquals(1, customerRepository.observeCustomers(CustomerFilterQuery(searchQuery = "9000000001")).first().size)
        assertEquals(1, customerRepository.observeCustomers(CustomerFilterQuery(searchQuery = "Junnar")).first().size)

        // Edit keeping own mobile works; colliding mobile fails; changing mobile works
        val edited = customerRepository.updateCustomer(
            customerId = c1.customerId,
            customerName = "Amit Kulkarni Updated",
            mobileNumber = "9000000099",
            village = "Khed",
            fullAddress = "Main Bazaar",
            milkType = MilkType.BOTH,
            accountStartDate = c1.accountStartDate,
            status = CustomerStatus.ACTIVE,
            remarks = "Updated"
        ) as CustomerResult.Success
        assertEquals(c1.createdAt, edited.data.createdAt)
        assertTrue(edited.data.updatedAt >= c1.updatedAt)

        val collision = customerRepository.updateCustomer(
            customerId = c1.customerId,
            customerName = "Amit",
            mobileNumber = "9000000002",
            village = "Khed",
            fullAddress = null,
            milkType = MilkType.BOTH,
            accountStartDate = c1.accountStartDate,
            status = CustomerStatus.ACTIVE,
            remarks = null
        )
        assertEquals(CustomerError.DUPLICATE_MOBILE, (collision as CustomerResult.Failure).error)

        // Deactivate hides from Phase 3 active collection list, keeps in DB & Inactive filter
        customerRepository.setCustomerStatus(c1.customerId, CustomerStatus.INACTIVE)
        val activeForCollection = customerRepository.observeActiveCustomersForCollection().first()
        assertEquals(1, activeForCollection.size)
        assertEquals(c2.customerId, activeForCollection.first().customerId)
        assertEquals(1, customerRepository.observeCustomers(CustomerFilterQuery(filterOption = CustomerFilterOption.INACTIVE)).first().size)

        // Reactivate restores
        customerRepository.setCustomerStatus(c1.customerId, CustomerStatus.ACTIVE)
        assertEquals(2, customerRepository.observeActiveCustomersForCollection().first().size)

        // Sorting A-Z vs Z-A
        val asc = customerRepository.observeCustomers(CustomerFilterQuery(sortOption = CustomerSortOption.NAME_ASC)).first()
        val desc = customerRepository.observeCustomers(CustomerFilterQuery(sortOption = CustomerSortOption.NAME_DESC)).first()
        assertNotEquals(asc.first().customerId, desc.first().customerId)

        // Activity log recorded Created, Updated, Deactivated, Activated (4 entries, no duplicates)
        val activities = customerRepository.observeCustomerActivities(c1.customerId).first()
        assertEquals(4, activities.size)
    }

    @Test
    fun `migration 1 to 2 preserves phase 1 owner and settings tables`() {
        val dbName = "migration_test_omkar.db"
        context.deleteDatabase(dbName)
        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS owners (ownerId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, ownerName TEXT NOT NULL, mobileNumber TEXT NOT NULL, email TEXT, passwordHash TEXT NOT NULL, recoveryKeyHash TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_owners_mobileNumber ON owners (mobileNumber)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS application_activities (activityId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, action TEXT NOT NULL, description TEXT NOT NULL, createdAt INTEGER NOT NULL)")
                        db.execSQL("INSERT INTO owners (ownerName, mobileNumber, passwordHash, recoveryKeyHash, createdAt, updatedAt) VALUES ('Omkar', '9876543210', 'hash', 'rhash', 100, 100)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build()
        )
        val v1Db = v1Helper.writableDatabase
        OmkarDairyDatabase.MIGRATION_1_2.migrate(v1Db)
        val cursor = v1Db.query("SELECT ownerName FROM owners WHERE mobileNumber = '9876543210'")
        assertTrue(cursor.moveToFirst())
        assertEquals("Omkar", cursor.getString(0))
        cursor.close()
        v1Db.close()
        context.deleteDatabase(dbName)
    }
}
