package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.AnimalFeedSale
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.DairyExpense
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.MilkSale
import com.omkar.dairy.domain.model.MilkSaleBuyerType
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PaymentMode
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal

interface OperationsRepository {
    fun observeAnimalFeedSales(): Flow<List<AnimalFeedSale>>
    suspend fun createAnimalFeedSale(
        customerId: Long,
        saleDate: String,
        feedItemName: String,
        quantity: Double,
        unit: FeedUnit,
        ratePerUnit: BigDecimal,
        settlementMode: FeedSettlementMode,
        remarks: String?
    ): Result<Long>
    suspend fun deductCreditFeedSaleFromBill(feedSaleId: Long): Result<Unit>
    suspend fun deleteAnimalFeedSale(feedSaleId: Long): Result<Unit>

    fun observeMilkSales(): Flow<List<MilkSale>>
    suspend fun createMilkSale(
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
    ): Result<Long>
    suspend fun markMilkSalePaid(saleId: Long, paymentMode: PaymentMode): Result<Unit>
    suspend fun deleteMilkSale(saleId: Long): Result<Unit>

    fun observeDairyExpenses(): Flow<List<DairyExpense>>
    suspend fun createDairyExpense(
        expenseDate: String,
        category: ExpenseCategory,
        title: String,
        amount: BigDecimal,
        paymentMode: PaymentMode,
        paidTo: String?,
        remarks: String?
    ): Result<Long>
    suspend fun deleteDairyExpense(expenseId: Long): Result<Unit>
}
