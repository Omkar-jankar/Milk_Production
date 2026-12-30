package com.omkar.dairy.presentation.feed

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddShoppingCart
import androidx.compose.material.icons.rounded.PointOfSale
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.FeedCustomerSummary
import com.omkar.dairy.domain.model.FeedOrderStatus
import com.omkar.dairy.domain.model.FeedProduct
import com.omkar.dairy.domain.model.FeedPurchase
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import java.math.BigDecimal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnimalFeedManagementScreen(
    viewModel: AnimalFeedViewModel,
    onOpenReceiptPdf: (Long) -> Unit,
    onBack: () -> Unit
) {
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val products by viewModel.products.collectAsStateWithLifecycle()
    val lowStockProducts by viewModel.lowStockProducts.collectAsStateWithLifecycle()
    val stockMovements by viewModel.stockMovements.collectAsStateWithLifecycle()
    val purchases by viewModel.purchases.collectAsStateWithLifecycle()
    val orders by viewModel.orders.collectAsStateWithLifecycle()
    val customerSummaries by viewModel.customerSummaries.collectAsStateWithLifecycle()
    val customers by viewModel.customers.collectAsStateWithLifecycle()
    val selectedCustomerDetail by viewModel.selectedCustomerDetail.collectAsStateWithLifecycle()
    val auditHistory by viewModel.auditHistory.collectAsStateWithLifecycle()
    val reportFilter by viewModel.reportFilter.collectAsStateWithLifecycle()
    val reportData by viewModel.reportData.collectAsStateWithLifecycle()
    val exportedPdf by viewModel.exportedPdfFile.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val snackbarRes by viewModel.snackbarRes.collectAsStateWithLifecycle()
    val pendingReceiptId by viewModel.pendingReceiptId.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showProductDialog by remember { mutableStateOf(false) }
    var editingProduct by remember { mutableStateOf<FeedProduct?>(null) }
    var adjustTargetProduct by remember { mutableStateOf<FeedProduct?>(null) }
    var showAdjustDialog by remember { mutableStateOf(false) }
    var showPurchaseDialog by remember { mutableStateOf(false) }
    var restockInitialProduct by remember { mutableStateOf<FeedProduct?>(null) }
    var payingPurchase by remember { mutableStateOf<FeedPurchase?>(null) }
    var confirmCancelPurchaseId by remember { mutableStateOf<Long?>(null) }
    var showSaleDialog by remember { mutableStateOf(false) }
    var confirmCancelOrderId by remember { mutableStateOf<Long?>(null) }
    var payingCustomer by remember { mutableStateOf<FeedCustomerSummary?>(null) }
    var confirmReversePaymentId by remember { mutableStateOf<Long?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarText = snackbarRes?.let { appString(it) }
    LaunchedEffect(snackbarText) {
        if (snackbarText != null) {
            snackbarHostState.showSnackbar(snackbarText)
            viewModel.consumeSnackbar()
        }
    }

    LaunchedEffect(pendingReceiptId) {
        pendingReceiptId?.let { rid ->
            viewModel.consumePendingReceipt()
            onOpenReceiptPdf(rid)
        }
    }

    BackHandler(enabled = selectedTab != 0 && selectedCustomerDetail == null) {
        selectedTab = 0
    }

    val tabTitles = listOf(
        appString(R.string.p13_tab_overview),
        appString(R.string.p13_tab_products),
        appString(R.string.p13_tab_stock),
        appString(R.string.p13_tab_purchases),
        appString(R.string.p13_tab_sales),
        appString(R.string.p13_tab_customers),
        appString(R.string.p13_tab_reports),
        appString(R.string.p13_tab_audit)
    )

    Scaffold(
        containerColor = OmkarColors.PureWhite,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = appString(R.string.p13_screen_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("p13_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back),
                            tint = OmkarColors.NavyInk
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = OmkarColors.PureWhite)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            when (selectedTab) {
                1 -> FloatingActionButton(
                    onClick = {
                        editingProduct = null
                        showProductDialog = true
                    },
                    containerColor = OmkarColors.TealPrimary,
                    contentColor = OmkarColors.PureWhite,
                    modifier = Modifier.testTag("p13_fab_add_product")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = appString(R.string.p13_action_new_product))
                }
                2 -> FloatingActionButton(
                    onClick = {
                        adjustTargetProduct = products.firstOrNull()
                        showAdjustDialog = true
                    },
                    containerColor = OmkarColors.TealPrimary,
                    contentColor = OmkarColors.PureWhite,
                    modifier = Modifier.testTag("p13_fab_adjust_stock")
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = appString(R.string.p13_action_adjust_stock))
                }
                3 -> FloatingActionButton(
                    onClick = {
                        restockInitialProduct = null
                        showPurchaseDialog = true
                    },
                    containerColor = OmkarColors.TealPrimary,
                    contentColor = OmkarColors.PureWhite,
                    modifier = Modifier.testTag("p13_fab_add_purchase")
                ) {
                    Icon(Icons.Rounded.AddShoppingCart, contentDescription = appString(R.string.p13_action_new_purchase))
                }
                0, 4 -> FloatingActionButton(
                    onClick = { showSaleDialog = true },
                    containerColor = OmkarColors.TealPrimary,
                    contentColor = OmkarColors.PureWhite,
                    modifier = Modifier.testTag("p13_fab_add_sale")
                ) {
                    Icon(Icons.Rounded.PointOfSale, contentDescription = appString(R.string.p13_action_new_sale))
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
            ) {
            if (isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                containerColor = OmkarColors.PureWhite,
                contentColor = OmkarColors.TealPrimary,
                edgePadding = 12.dp
            ) {
                tabTitles.forEachIndexed { idx, title ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = {
                            selectedTab = idx
                            if (idx != 5) viewModel.selectCustomer(null)
                        },
                        text = {
                            Text(
                                text = title,
                                fontWeight = if (selectedTab == idx) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        modifier = Modifier.testTag("p13_tab_$idx")
                    )
                }
            }

            when (selectedTab) {
                0 -> FeedOverviewTab(
                    stats = stats,
                    lowStockProducts = lowStockProducts,
                    topDueCustomers = customerSummaries.filter { it.outstandingDueAmount > BigDecimal.ZERO },
                    onOpenNewProduct = {
                        editingProduct = null
                        showProductDialog = true
                    },
                    onOpenNewPurchase = {
                        restockInitialProduct = null
                        showPurchaseDialog = true
                    },
                    onOpenNewSale = { showSaleDialog = true },
                    onOpenCustomerLedger = { cid ->
                        viewModel.selectCustomer(cid)
                        selectedTab = 5
                    },
                    onRestockProduct = { prod ->
                        restockInitialProduct = prod
                        showPurchaseDialog = true
                    }
                )
                1 -> FeedProductsTab(
                    products = products,
                    onAddProduct = {
                        editingProduct = null
                        showProductDialog = true
                    },
                    onEditProduct = { prod ->
                        editingProduct = prod
                        showProductDialog = true
                    },
                    onToggleActive = viewModel::toggleProductActive,
                    onDeleteProduct = viewModel::deleteProductIfUnused,
                    onAdjustStock = { prod ->
                        adjustTargetProduct = prod
                        showAdjustDialog = true
                    }
                )
                2 -> FeedStockMovementsTab(
                    products = products,
                    movements = stockMovements,
                    onOpenAdjustStock = { prod ->
                        adjustTargetProduct = prod
                        showAdjustDialog = true
                    }
                )
                3 -> FeedPurchasesTab(
                    purchases = purchases,
                    onPaySupplier = { payingPurchase = it },
                    onCancelPurchase = { confirmCancelPurchaseId = it }
                )
                4 -> FeedSalesTab(
                    orders = orders,
                    onDeductFromMilkBill = viewModel::deductOrderFromMilkBill,
                    onCancelOrder = { confirmCancelOrderId = it },
                    onOpenOrderReceiptPdf = viewModel::openSaleReceiptPdf
                )
                5 -> FeedCustomersAndLedgerTab(
                    summaries = customerSummaries,
                    selectedDetail = selectedCustomerDetail,
                    onSelectCustomer = viewModel::selectCustomer,
                    onRecordPayment = { payingCustomer = it },
                    onReversePayment = { confirmReversePaymentId = it },
                    onOpenOrderReceiptPdf = viewModel::openSaleReceiptPdf,
                    onOpenPaymentReceiptPdf = viewModel::openPaymentReceiptPdf
                )
                6 -> FeedReportsTab(
                    filter = reportFilter,
                    reportData = reportData,
                    isBusy = isBusy,
                    onUpdateFilter = viewModel::updateReportFilter,
                    onRefresh = viewModel::refreshReport,
                    onExportPdf = viewModel::exportReportPdf
                )
                7 -> FeedAuditHistoryTab(audits = auditHistory)
            }
            }
        }
    }

    if (showProductDialog) {
        ProductEditorDialog(
            editing = editingProduct,
            isBusy = isBusy,
            onDismiss = { showProductDialog = false },
            onSave = { name, cat, unit, buy, sell, openStock, threshold, supplier, remarks ->
                viewModel.saveProduct(
                    productId = editingProduct?.productId,
                    productName = name,
                    category = cat,
                    unit = unit,
                    purchasePrice = buy,
                    sellingPrice = sell,
                    openingStock = openStock,
                    lowStockThreshold = threshold,
                    isActive = editingProduct?.isActive ?: true,
                    supplierName = supplier,
                    remarks = remarks,
                    onSuccess = { showProductDialog = false }
                )
            }
        )
    }

    if (showAdjustDialog) {
        StockAdjustDialog(
            products = products,
            initialProduct = adjustTargetProduct,
            isBusy = isBusy,
            onDismiss = { showAdjustDialog = false },
            onConfirm = { productId, movementType, qty, dateIso, remarks ->
                viewModel.adjustStock(
                    productId = productId,
                    movementType = movementType,
                    quantity = qty,
                    movementDate = dateIso,
                    remarks = remarks,
                    onSuccess = { showAdjustDialog = false }
                )
            }
        )
    }

    if (showPurchaseDialog) {
        val supplierOptions = remember(purchases, products) {
            (purchases.map { it.supplierName } + products.mapNotNull { it.supplierName })
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
        }
        PurchaseCreateDialog(
            products = products,
            initialProduct = restockInitialProduct,
            isBusy = isBusy,
            existingSuppliers = supplierOptions,
            onDismiss = { showPurchaseDialog = false },
            onSave = { dateIso, supplier, mobile, invoice, items, paid, mode, remarks ->
                viewModel.createPurchase(
                    purchaseDate = dateIso,
                    supplierName = supplier,
                    supplierMobile = mobile,
                    invoiceNumber = invoice,
                    items = items,
                    paidAmount = paid,
                    paymentMode = mode,
                    remarks = remarks,
                    onSuccess = { showPurchaseDialog = false }
                )
            }
        )
    }

    payingPurchase?.let { p ->
        SupplierPurchasePaymentDialog(
            purchase = p,
            isBusy = isBusy,
            onDismiss = { payingPurchase = null },
            onSave = { amt, mode, dateIso, remarks ->
                viewModel.recordPurchasePayment(
                    purchaseId = p.purchaseId,
                    paymentAmount = amt,
                    paymentMode = mode,
                    paymentDate = dateIso,
                    remarks = remarks,
                    onSuccess = { payingPurchase = null }
                )
            }
        )
    }

    confirmCancelPurchaseId?.let { pid ->
        AlertDialog(
            onDismissRequest = { confirmCancelPurchaseId = null },
            title = { Text(appString(R.string.p13_confirm_cancel_title)) },
            text = { Text(appString(R.string.p13_confirm_cancel_purchase_msg)) },
            confirmButton = {
                Button(onClick = {
                    viewModel.cancelPurchase(pid)
                    confirmCancelPurchaseId = null
                }) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancelPurchaseId = null }) { Text(appString(R.string.action_cancel)) }
            }
        )
    }

    if (showSaleDialog) {
        FeedSaleCreateDialog(
            products = products,
            customers = customers,
            isBusy = isBusy,
            onDismiss = { showSaleDialog = false },
            onSave = { cid, saleDate, items, mode, paidAtSale, remarks, paymentMethod ->
                viewModel.createSaleOrder(
                    customerId = cid,
                    saleDate = saleDate,
                    items = items,
                    settlementMode = mode,
                    paidAtSaleAmount = paidAtSale,
                    remarks = remarks,
                    paymentMethod = paymentMethod,
                    onSuccess = { showSaleDialog = false }
                )
            }
        )
    }

    confirmCancelOrderId?.let { oid ->
        AlertDialog(
            onDismissRequest = { confirmCancelOrderId = null },
            title = { Text(appString(R.string.p13_confirm_cancel_title)) },
            text = { Text(appString(R.string.p13_confirm_cancel_sale_msg)) },
            confirmButton = {
                Button(onClick = {
                    viewModel.cancelSaleOrder(oid)
                    confirmCancelOrderId = null
                }) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancelOrderId = null }) { Text(appString(R.string.action_cancel)) }
            }
        )
    }

    payingCustomer?.let { cs ->
        val openOrders = remember(orders, cs) {
            orders.filter {
                it.customerId == cs.customerId &&
                    it.status == FeedOrderStatus.COMPLETED &&
                    it.pendingDueAmount > BigDecimal.ZERO
            }
        }
        CustomerFeedPaymentDialog(
            summary = cs,
            openOrders = openOrders,
            isBusy = isBusy,
            onDismiss = { payingCustomer = null },
            onSave = { dateIso, amt, mode, ref, targetOid, remarks ->
                viewModel.recordCustomerFeedPayment(
                    customerId = cs.customerId,
                    paymentDate = dateIso,
                    amount = amt,
                    paymentMode = mode,
                    referenceNumber = ref,
                    targetOrderId = targetOid,
                    remarks = remarks,
                    onSuccess = { payingCustomer = null }
                )
            }
        )
    }

    confirmReversePaymentId?.let { payId ->
        AlertDialog(
            onDismissRequest = { confirmReversePaymentId = null },
            title = { Text(appString(R.string.p13_confirm_cancel_title)) },
            text = { Text(appString(R.string.p13_confirm_reverse_pay_msg)) },
            confirmButton = {
                Button(onClick = {
                    viewModel.reverseCustomerFeedPayment(payId)
                    confirmReversePaymentId = null
                }) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReversePaymentId = null }) { Text(appString(R.string.action_cancel)) }
            }
        )
    }

    exportedPdf?.let { file ->
        FeedReportPdfPreviewDialog(
            pdfFile = file,
            onDismiss = viewModel::dismissExportedPdf
        )
    }
}
