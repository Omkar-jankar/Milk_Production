export type AppLanguage = 'en' | 'mr';
export type ThemeMode = 'light' | 'dark';
export type SessionRole = 'ADMIN' | 'OWNER' | 'CUSTOMER';
export type MilkType = 'COW' | 'BUFFALO' | 'BOTH';
export type CollectionSession = 'MORNING' | 'EVENING';
export type AccountStatus = 'ACTIVE' | 'INACTIVE' | 'SUSPENDED';
export type AdvanceDeductionMode = 'AUTO_DEDUCTION' | 'MANUAL_ADJUSTMENT' | 'FIXED_AMOUNT';
export type CustomerPortalLinkStatus = 'NOT_LINKED' | 'INVITED' | 'ACTIVE' | 'SUSPENDED';
export type SyncHealthStatus = 'SYNCED' | 'PENDING' | 'FAILED' | 'CONFLICT';

export interface CustomerWebPortalMeta {
  status: CustomerPortalLinkStatus;
  linkedUid?: string | null;
  invitedEmail?: string | null;
  invitedAtMillis?: number | null;
  linkedAtMillis?: number | null;
  suspendedAtMillis?: number | null;
  statusReason?: string | null;
  updatedAtMillis: number;
}

export type SyncEntityType =
  | 'CUSTOMER'
  | 'MILK_COLLECTION'
  | 'RATE_CHART'
  | 'RATE_ENTRY'
  | 'LEDGER_TRANSACTION'
  | 'ADVANCE'
  | 'ADVANCE_ADJUSTMENT'
  | 'RECEIPT'
  | 'DAIRY_PROFILE'
  | 'APP_SETTINGS'
  | 'FEED_PRODUCT'
  | 'FEED_STOCK_MOVEMENT'
  | 'FEED_PURCHASE'
  | 'FEED_ORDER'
  | 'FEED_PAYMENT'
  | 'DAIRY_EXPENSE'
  | 'DAIRY_INCOME'
  | 'SECURITY_EVENT'
  | 'SALARY_SLIP';

export interface AdminIdentity {
  uid: string;
  email: string;
  adminName: string;
  mobileNumber: string;
  adminCode: string;
}

export interface CloudOwnerProfile {
  ownerUid: string;
  ownerCode: string;
  tenantDairyId: string;
  authEmail: string;
  ownerName: string;
  mobileNumber: string;
  alternateMobile?: string;
  email?: string;
  fullAddress: string;
  village: string;
  taluka: string;
  district: string;
  state: string;
  registrationDate: string;
  status: AccountStatus;
  sessionVersion: number;
  dairyName: string;
  dairyCode?: string;
  dairyContactNumber: string;
  planType: string;
  validFrom: string;
  validTill?: string;
  paymentStatus: string;
  statusReason?: string;
}

export interface CloudDevice {
  deviceId: string;
  ownerUid: string;
  tenantDairyId: string;
  deviceName: string;
  deviceModel: string;
  osVersion: string;
  isTrusted: boolean;
  firstSeenAtMillis: number;
  lastSeenAtMillis: number;
  loginCount: number;
}

export interface CloudSession {
  sessionId: string;
  ownerUid: string;
  tenantDairyId: string;
  deviceId: string;
  deviceName: string;
  sessionVersion: number;
  createdAtMillis: number;
  lastActiveAtMillis: number;
  expiresAtMillis: number;
  isRevoked: boolean;
  revokedAtMillis?: number;
  revokedReason?: string;
}

export interface SyncRecordMeta {
  recordKey: string;
  entityType: SyncEntityType;
  localRecordId: number;
  syncUuid: string;
  recordVersion: number;
  deleted: boolean;
  financialProtected: boolean;
  checksumSha256: string;
  lastOperationId: string;
  updatedAtMillis: number;
}

export interface SyncedItem<T> {
  meta: SyncRecordMeta;
  data: T;
}

export interface Customer {
  customerId: number;
  customerCode: string;
  customerName: string;
  mobileNumber: string;
  normalizedMobileNumber: string;
  village: string;
  fullAddress?: string | null;
  milkType: MilkType;
  accountStartDate: string;
  status: 'ACTIVE' | 'INACTIVE';
  remarks?: string | null;
  isDeleted?: boolean;
  deletedAt?: number | null;
  deletedBy?: string | null;
  deletionReason?: string | null;
  webPortal?: CustomerWebPortalMeta | null;
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface MilkCollection {
  collectionId: number;
  customerId: number;
  customerSyncUuid: string;
  customerCodeSnapshot: string;
  customerNameSnapshot: string;
  mobileNumberSnapshot: string;
  collectionDate: string;
  session: CollectionSession;
  milkType: 'COW' | 'BUFFALO';
  liters: number;
  fat: number;
  snf: number;
  ratePerLiter: string;
  totalAmount: string;
  rateStatus: string;
  rateSourceId?: number | null;
  calculationVersion?: number;
  pendingReason?: string | null;
  isDeleted?: boolean;
  isReversed?: boolean;
  reversedReason?: string | null;
  reversedAt?: number | null;
  correctedFromId?: number | null;
  recordVersion: number;
  syncUuid: string;
  modifiedAt: number;
}

export interface RateChart {
  rateChartId: number;
  chartName: string;
  milkType: 'COW' | 'BUFFALO';
  effectiveFrom: string;
  effectiveTo?: string | null;
  chartVersion: number;
  status: 'ACTIVE' | 'INACTIVE';
  isLockedUsed?: boolean;
  parentChartId?: number | null;
  remarks?: string | null;
  isDeleted?: boolean;
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface RateEntry {
  rateEntryId: number;
  rateChartId: number;
  rateChartSyncUuid: string;
  milkType: 'COW' | 'BUFFALO';
  entryMode: 'EXACT' | 'RANGE';
  fatValue?: number | null;
  snfValue?: number | null;
  fatMin?: number | null;
  fatMax?: number | null;
  snfMin?: number | null;
  snfMax?: number | null;
  ratePerLiter: string;
  effectiveFrom: string;
  remarks?: string | null;
  status: 'ACTIVE' | 'INACTIVE';
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface LedgerTransaction {
  transactionId: number;
  customerId: number;
  customerSyncUuid: string;
  customerCodeSnapshot: string;
  transactionDate: string;
  transactionType: string;
  creditAmount: string;
  debitAmount: string;
  description: string;
  sourceType?: string | null;
  sourceId?: number | null;
  sourceSyncUuid?: string | null;
  referenceNumber?: string | null;
  paymentMode?: string | null;
  paymentType?: string | null;
  status: string;
  reversedTransactionId?: number | null;
  remarks?: string | null;
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface CustomerAdvance {
  advanceId: number;
  customerId: number;
  customerSyncUuid: string;
  customerCodeSnapshot: string;
  advanceDate: string;
  originalAmount: string;
  remainingAmount: string;
  purpose: string;
  paymentMode: string;
  referenceNumber?: string | null;
  status: string;
  remarks?: string | null;
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface AdvanceAdjustment {
  adjustmentId: number;
  advanceId: number;
  advanceSyncUuid: string;
  customerId: number;
  customerSyncUuid: string;
  customerCodeSnapshot: string;
  adjustmentDate: string;
  adjustmentAmount: string;
  adjustmentKind: string;
  targetTransactionId?: number | null;
  remarks?: string | null;
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface Receipt {
  receiptId: number;
  receiptNumber: string;
  receiptType: string;
  customerId?: number | null;
  customerSyncUuid?: string;
  customerCodeSnapshot?: string;
  sourceTransactionId?: number | null;
  periodStartDate?: string | null;
  periodEndDate?: string | null;
  amountText?: string | null;
  rateStatusSnapshot?: string | null;
  generatedAt: number;
  fileName: string;
  status: string;
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface SalarySlip {
  salarySlipId: number;
  ownerId?: number;
  dairyId?: number;
  customerId: number;
  customerSyncUuid: string;
  customerCodeSnapshot: string;
  slipNumber: string;
  periodStartDate: string;
  periodEndDate: string;
  milkType: MilkType;
  totalEntries: number;
  totalLiters: number;
  avgFat: number;
  avgSnf: number;
  ratePerLiterText: string;
  milkAmountText: string;
  openingBalanceText: string;
  deductionsText: string;
  advancesAdjustedText: string;
  netPayableText: string;
  closingDueText: string;
  remarks?: string | null;
  isManuallyEdited?: boolean;
  modifiedBy?: string;
  modifiedAt?: number;
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface FeedProduct {
  productId: number;
  productCode: string;
  productName: string;
  normalizedName: string;
  category: string;
  unit: string;
  purchasePrice: string;
  sellingPrice: string;
  stockQuantity: number;
  lowStockThreshold: number;
  isActive: boolean;
  supplierName?: string | null;
  remarks?: string | null;
  isDeleted?: boolean;
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface FeedPurchaseItem {
  productCode: string;
  productSyncUuid: string;
  productNameSnapshot: string;
  unitSnapshot: string;
  quantity: number;
  unitCost: string;
  lineTotal: string;
}

export interface FeedPurchase {
  purchaseId: number;
  purchaseNumber: string;
  purchaseDate: string;
  supplierName: string;
  supplierMobile?: string | null;
  invoiceNumber?: string | null;
  totalAmount: string;
  paidAmount: string;
  pendingAmount: string;
  paymentMode: string;
  status: string;
  remarks?: string | null;
  isDeleted?: boolean;
  items: FeedPurchaseItem[];
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface FeedOrderItem {
  productCode: string;
  productSyncUuid: string;
  productNameSnapshot: string;
  unitSnapshot: string;
  quantity: number;
  unitPrice: string;
  lineTotal: string;
}

export interface FeedOrder {
  orderId: number;
  orderNumber: string;
  customerId: number;
  customerSyncUuid: string;
  customerCodeSnapshot: string;
  customerNameSnapshot: string;
  customerMobileSnapshot?: string;
  saleDate: string;
  totalAmount: string;
  paidAtSaleAmount: string;
  paidLaterAmount: string;
  billDeductedAmount: string;
  pendingDueAmount: string;
  settlementMode: string;
  status: string;
  remarks?: string | null;
  isDeleted?: boolean;
  items: FeedOrderItem[];
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface FeedPayment {
  paymentId: number;
  paymentNumber: string;
  customerId: number;
  customerSyncUuid: string;
  customerCodeSnapshot: string;
  customerNameSnapshot: string;
  paymentDate: string;
  amount: string;
  paymentMode: string;
  referenceNumber?: string | null;
  allocatedOrdersJson?: string;
  remarks?: string | null;
  status: string;
  reversedAt?: number | null;
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface FeedStockMovement {
  movementId: number;
  productId: number;
  productCode: string;
  productSyncUuid: string;
  productNameSnapshot: string;
  unitSnapshot: string;
  movementType: string;
  quantityDelta: number;
  stockAfter: number;
  unitCost: string;
  referenceType?: string | null;
  referenceId?: number | null;
  remarks?: string | null;
  actorName: string;
  movementDate: string;
  createdAt: number;
  recordVersion: number;
  syncUuid: string;
}

export interface DairyExpense {
  expenseId: number;
  expenseNumber: string;
  expenseDate: string;
  category: string;
  title: string;
  amount: string;
  paymentMode: string;
  paidTo?: string | null;
  remarks?: string | null;
  paymentStatus: string;
  isDeleted?: boolean;
  deletedAt?: number | null;
  deletedBy?: string | null;
  deletionReason?: string | null;
  createdBy?: string;
  updatedBy?: string;
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface DairyIncome {
  incomeId: number;
  incomeNumber: string;
  incomeTitle: string;
  incomeCategory: string;
  amount: string;
  incomeDate: string;
  paymentMode: string;
  receivedFrom?: string | null;
  description?: string | null;
  referenceNumber?: string | null;
  transactionStatus: string;
  isDeleted?: boolean;
  deletedAt?: number | null;
  deletedBy?: string | null;
  deletionReason?: string | null;
  createdBy?: string;
  updatedBy?: string;
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface DairyProfile {
  dairyId: number;
  dairyName: string;
  dairyCode?: string | null;
  ownerName: string;
  mobileNumber: string;
  address: string;
  village: string;
  taluka: string;
  district: string;
  state: string;
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface AppSettingsPayload {
  settingId: number;
  selectedLanguage: string;
  themeMode: string;
  autoLockEnabled: boolean;
  autoLockTimeoutMinutes: number;
  allowFutureCollectionDate: boolean;
  minFatLimit: number;
  maxFatLimit: number;
  minSnfLimit: number;
  maxSnfLimit: number;
  variationAlertsEnabled: boolean;
  variationLookbackCount: number;
  variationMinSamples: number;
  qtyVariationPercent: number;
  fatVariationTolerance: number;
  snfVariationTolerance: number;
  advanceDeductionMode?: AdvanceDeductionMode;
  fixedAdvanceDeductionAmount?: string;
  recordVersion: number;
  syncUuid: string;
  updatedAt: number;
}

export interface AuditHistoryItem {
  auditUuid: string;
  auditId: number;
  moduleName: string;
  recordId: string;
  actionType: string;
  actionDate: string;
  actionTime: string;
  performedBy: string;
  previousValue?: string | null;
  newValue?: string | null;
  diffSummary?: string | null;
  reasonRemark?: string | null;
  syncedAtMillis: number;
}

export interface RecycleBinItem {
  recycleUuid: string;
  category: 'CUSTOMER' | 'MILK_COLLECTION' | 'RATE_CHART' | 'OTHER_MASTER' | 'NON_FINANCIAL';
  entityType: string;
  originalRecordId: number;
  displayTitle: string;
  displaySubtitle: string;
  status: 'IN_BIN' | 'RESTORED' | 'PERMANENTLY_DELETED';
  deletedBy: string;
  deletionReason?: string | null;
  deletedAtMillis: number;
  restoredAtMillis?: number | null;
  permanentlyDeletedAtMillis?: number | null;
}

export interface CustomerPortalSummary {
  dairyId: string;
  customerUid: string;
  ownerUid: string;
  customerCode: string;
  totalMilkLiters: number;
  outstandingBalance: number;
  feedOutstanding: number;
  updatedAtMillis: number;
}

export interface CustomerCloudSlip {
  slipId: string;
  dairyId: string;
  ownerId: number;
  ownerUid: string;
  customerId: number;
  customerCode: string;
  customerName: string;
  customerUid?: string | null;
  milkType: MilkType;
  slipType: string;
  session: string;
  collectionDate?: string | null;
  periodStartDate?: string | null;
  periodEndDate?: string | null;
  fileName: string;
  storagePath: string;
  checksumSha256: string;
  fileSizeBytes: number;
  recordVersion: number;
  syncStatus: string;
}

export interface AuthSessionState {
  role: SessionRole;
  admin?: AdminIdentity;
  owner?: CloudOwnerProfile;
  ownerSessionId?: string;
  ownerDeviceId?: string;
  customerUid?: string;
  customerEmail?: string;
}

export interface OwnerWorkspaceData {
  customers: SyncedItem<Customer>[];
  collections: SyncedItem<MilkCollection>[];
  rateCharts: SyncedItem<RateChart>[];
  rateEntries: SyncedItem<RateEntry>[];
  ledgerTransactions: SyncedItem<LedgerTransaction>[];
  advances: SyncedItem<CustomerAdvance>[];
  advanceAdjustments: SyncedItem<AdvanceAdjustment>[];
  receipts: SyncedItem<Receipt>[];
  salarySlips: SyncedItem<SalarySlip>[];
  feedProducts: SyncedItem<FeedProduct>[];
  feedPurchases: SyncedItem<FeedPurchase>[];
  feedOrders: SyncedItem<FeedOrder>[];
  feedPayments: SyncedItem<FeedPayment>[];
  feedStockMovements: SyncedItem<FeedStockMovement>[];
  expenses: SyncedItem<DairyExpense>[];
  incomes: SyncedItem<DairyIncome>[];
  dairyProfile: SyncedItem<DairyProfile> | null;
  appSettings: SyncedItem<AppSettingsPayload> | null;
  auditHistory: AuditHistoryItem[];
  recycleBin: RecycleBinItem[];
  devices: CloudDevice[];
  sessions: CloudSession[];
  customerPortalSummaries: CustomerPortalSummary[];
}
