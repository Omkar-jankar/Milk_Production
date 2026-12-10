package com.omkar.dairy.presentation.finance

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.domain.model.DairyExpense
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.ExpensePaymentStatus
import com.omkar.dairy.domain.model.FinanceDatePreset
import com.omkar.dairy.domain.model.FinanceReportType
import com.omkar.dairy.domain.model.IncomeCategory
import com.omkar.dairy.domain.model.ProfitLossPeriodMode
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors

@Composable
fun financeExpenseCategoryLabel(expense: DairyExpense): String {
    if (expense.category == ExpenseCategory.CUSTOM && !expense.customCategoryName.isNullOrBlank()) {
        return expense.customCategoryName
    }
    return financeExpenseCategoryEnumLabel(expense.category)
}

@Composable
fun financeExpenseCategoryEnumLabel(category: ExpenseCategory): String = when (category) {
    ExpenseCategory.ANIMAL_FEED_PURCHASE -> appString(R.string.p14_exp_cat_feed_purchase)
    ExpenseCategory.SALARY -> appString(R.string.expenses_cat_salary)
    ExpenseCategory.ELECTRICITY -> appString(R.string.expenses_cat_electricity)
    ExpenseCategory.RENT -> appString(R.string.expenses_cat_rent)
    ExpenseCategory.VEHICLE_DIESEL -> appString(R.string.p14_exp_cat_vehicle_diesel)
    ExpenseCategory.VEHICLE_MAINTENANCE -> appString(R.string.p14_exp_cat_vehicle_maint)
    ExpenseCategory.MILK_TRANSPORTATION -> appString(R.string.p14_exp_cat_milk_transport)
    ExpenseCategory.TRANSPORT -> appString(R.string.expenses_cat_transport)
    ExpenseCategory.MAINTENANCE -> appString(R.string.expenses_cat_maintenance)
    ExpenseCategory.EQUIPMENT -> appString(R.string.expenses_cat_equipment)
    ExpenseCategory.PACKAGING_EXPENSES -> appString(R.string.p14_exp_cat_packaging)
    ExpenseCategory.MEDICAL_VETERINARY -> appString(R.string.p14_exp_cat_medical_vet)
    ExpenseCategory.OTHER -> appString(R.string.expenses_cat_other)
    ExpenseCategory.CUSTOM -> appString(R.string.p14_exp_cat_custom)
}

@Composable
fun financeIncomeCategoryLabel(category: IncomeCategory): String = when (category) {
    IncomeCategory.MILK_SALES_INCOME -> appString(R.string.p14_inc_cat_milk)
    IncomeCategory.ANIMAL_FEED_SALES_INCOME -> appString(R.string.p14_inc_cat_feed)
    IncomeCategory.OTHER_DAIRY_INCOME -> appString(R.string.p14_inc_cat_other)
    IncomeCategory.ADDITIONAL_INCOME -> appString(R.string.p14_inc_cat_additional)
}

@Composable
fun financeExpenseStatusLabel(status: ExpensePaymentStatus): String = when (status) {
    ExpensePaymentStatus.PAID -> appString(R.string.p14_exp_status_paid)
    ExpensePaymentStatus.PENDING -> appString(R.string.p14_exp_status_pending)
}

@Composable
fun financeDatePresetLabel(preset: FinanceDatePreset): String = when (preset) {
    FinanceDatePreset.TODAY -> appString(R.string.p7_filter_today)
    FinanceDatePreset.YESTERDAY -> appString(R.string.p7_filter_yesterday)
    FinanceDatePreset.THIS_WEEK -> appString(R.string.p7_filter_this_week)
    FinanceDatePreset.THIS_MONTH -> appString(R.string.p7_filter_this_month)
    FinanceDatePreset.PREVIOUS_MONTH -> appString(R.string.p7_filter_prev_month)
    FinanceDatePreset.THIS_YEAR -> appString(R.string.p7_filter_this_year)
    FinanceDatePreset.ALL -> appString(R.string.p14_filter_all)
    FinanceDatePreset.CUSTOM -> appString(R.string.p7_filter_custom)
}

@Composable
fun financePlModeLabel(mode: ProfitLossPeriodMode): String = when (mode) {
    ProfitLossPeriodMode.DAILY -> appString(R.string.p14_pl_daily)
    ProfitLossPeriodMode.MONTHLY -> appString(R.string.p14_pl_monthly)
    ProfitLossPeriodMode.YEARLY -> appString(R.string.p14_pl_yearly)
    ProfitLossPeriodMode.CUSTOM -> appString(R.string.p14_pl_custom)
}

@Composable
fun financeReportTypeLabel(type: FinanceReportType): String = when (type) {
    FinanceReportType.DAILY_EXPENSE -> appString(R.string.p14_rep_daily_exp)
    FinanceReportType.MONTHLY_EXPENSE -> appString(R.string.p14_rep_monthly_exp)
    FinanceReportType.YEARLY_EXPENSE -> appString(R.string.p14_rep_yearly_exp)
    FinanceReportType.CATEGORY_WISE_EXPENSE -> appString(R.string.p14_rep_cat_exp)
    FinanceReportType.INCOME_REPORT -> appString(R.string.p14_rep_income)
    FinanceReportType.PROFIT_LOSS_REPORT -> appString(R.string.p14_rep_pl)
    FinanceReportType.PAYMENT_MODE_REPORT -> appString(R.string.p14_rep_mode)
    FinanceReportType.CUSTOM_DATE_RANGE_REPORT -> appString(R.string.p14_rep_custom)
}

@Composable
fun FinanceBadgeChip(
    text: String,
    containerColor: Color,
    textColor: Color
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun FinanceEmptyCard(
    message: String,
    testTag: String
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = OmkarColors.NavyMuted,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun FinanceBreakdownRow(
    label: String,
    value: String,
    sublabel: String? = null,
    accent: Color = OmkarColors.TealPrimary
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = OmkarColors.NavyInk
            )
            if (!sublabel.isNullOrBlank()) {
                Text(
                    text = sublabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = OmkarColors.NavyMuted
                )
            }
        }
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = accent
        )
    }
}
