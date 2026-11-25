package com.omkar.dairy.di

import android.content.Context
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.DairyProfileRepositoryImpl
import com.omkar.dairy.data.repository.DashboardRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.SettingsRepositoryImpl
import com.omkar.dairy.domain.rate.RateProvider
import com.omkar.dairy.domain.rate.UnconfiguredRateProvider
import com.omkar.dairy.domain.repository.CustomerRepository
import com.omkar.dairy.domain.repository.DairyProfileRepository
import com.omkar.dairy.domain.repository.DashboardRepository
import com.omkar.dairy.domain.repository.MilkCollectionRepository
import com.omkar.dairy.domain.repository.OwnerRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import com.omkar.dairy.utils.ConnectivityMonitor

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: OmkarDairyDatabase by lazy {
        OmkarDairyDatabase.getInstance(appContext)
    }

    val cryptoManager: KeystoreCryptoManager by lazy {
        KeystoreCryptoManager()
    }

    val sessionPreferences: SessionPreferences by lazy {
        SessionPreferences(appContext, cryptoManager)
    }

    val ownerRepository: OwnerRepository by lazy {
        OwnerRepositoryImpl(database, sessionPreferences)
    }

    val dairyProfileRepository: DairyProfileRepository by lazy {
        DairyProfileRepositoryImpl(appContext, database)
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepositoryImpl(database)
    }

    val dashboardRepository: DashboardRepository by lazy {
        DashboardRepositoryImpl(database)
    }

    val customerRepository: CustomerRepository by lazy {
        CustomerRepositoryImpl(database)
    }

    val rateProvider: RateProvider by lazy {
        UnconfiguredRateProvider()
    }

    val milkCollectionRepository: MilkCollectionRepository by lazy {
        MilkCollectionRepositoryImpl(database, rateProvider)
    }

    val connectivityMonitor: ConnectivityMonitor by lazy {
        ConnectivityMonitor(appContext)
    }
}
