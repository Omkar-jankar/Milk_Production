import type { AppLanguage } from '../types';

export const RATE_NOT_AVAILABLE_MR = 'या नोंदीसाठी दर उपलब्ध नाही. कृपया नोंद तपासा किंवा दरपत्रक बदला.';
export const RATE_NOT_AVAILABLE_EN =
  'No rate is available for this entry. Please check the entry or update the rate chart.';

export interface CopyMap {
  appName: string;
  tagline: string;
  logout: string;
  confirmLogout: string;
  cancel: string;
  save: string;
  add: string;
  edit: string;
  delete: string;
  restore: string;
  search: string;
  loading: string;
  noData: string;
  today: string;
  cowMilk: string;
  buffaloMilk: string;
  morning: string;
  evening: string;
  totalProducers: string;
  mainModules: string;
  financialSummary: string;
  navDashboard: string;
  navCollection: string;
  navCustomers: string;
  navRates: string;
  navAdvances: string;
  navBills: string;
  navFeed: string;
  navMilkSales: string;
  navFinance: string;
  navLedger: string;
  navReports: string;
  navRecycleBin: string;
  navAudit: string;
  navSettings: string;
  navSecurity: string;
  navSync: string;
  rateUnavailableAlert: string;
  exportCsv: string;
  print: string;
  loginTitle: string;
  roleAdmin: string;
  roleOwner: string;
  roleCustomer: string;
}

const EN: CopyMap = {
  appName: 'DairySphere Management',
  tagline: 'Reliable Digital Milk Collection & Dairy Management',
  logout: 'Logout',
  confirmLogout: 'Are you sure you want to log out of your DairySphere Web session?',
  cancel: 'Cancel',
  save: 'Save',
  add: 'Add New',
  edit: 'Edit',
  delete: 'Delete',
  restore: 'Restore',
  search: 'Search...',
  loading: 'Loading...',
  noData: 'No records found.',
  today: "Today's Collection",
  cowMilk: 'Cow Milk',
  buffaloMilk: 'Buffalo Milk',
  morning: 'Morning',
  evening: 'Evening',
  totalProducers: 'Total Producers',
  mainModules: 'Main Modules',
  financialSummary: 'Financial Summary & P&L',
  navDashboard: 'Dashboard',
  navCollection: 'Milk Collection',
  navCustomers: 'Producers',
  navRates: 'Rate Charts',
  navAdvances: 'Advances',
  navBills: '10-Day Bills',
  navFeed: 'Animal Feed',
  navMilkSales: 'Milk Sales',
  navFinance: 'Income & Expense',
  navLedger: 'Ledger & Payments',
  navReports: 'Reports & Export',
  navRecycleBin: 'Recycle Bin',
  navAudit: 'Audit History',
  navSettings: 'Profile & Settings',
  navSecurity: 'Devices & Sessions',
  navSync: 'Cloud Sync',
  rateUnavailableAlert: RATE_NOT_AVAILABLE_EN,
  exportCsv: 'Export CSV',
  print: 'Print / PDF',
  loginTitle: 'Sign in to DairySphere Web',
  roleAdmin: 'Global Admin',
  roleOwner: 'Dairy Owner',
  roleCustomer: 'Customer Portal',
};

const MR: CopyMap = {
  appName: 'DairySphere Management',
  tagline: 'विश्वासार्ह आणि डिजिटल दूध संकलन व्यवस्थापन',
  logout: 'लॉगआऊट',
  confirmLogout: 'तुम्हाला तुमचे DairySphere वेब सत्र बंद करायचे आहे का?',
  cancel: 'रद्द करा',
  save: 'जतन करा',
  add: 'नवीन जोडा',
  edit: 'संपादन',
  delete: 'हटवा',
  restore: 'पुनर्संचयित करा',
  search: 'शोधा...',
  loading: 'लोड होत आहे...',
  noData: 'नोंदी उपलब्ध नाहीत.',
  today: 'आजचे दूध संकलन',
  cowMilk: 'गाय दूध संकलन',
  buffaloMilk: 'म्हैस दूध संकलन',
  morning: 'सकाळ',
  evening: 'संध्याकाळ',
  totalProducers: 'एकूण दूध उत्पादक',
  mainModules: 'मुख्य विभाग',
  financialSummary: 'आर्थिक सारांश व नफा-तोटा',
  navDashboard: 'डॅशबोर्ड',
  navCollection: 'दूध संकलन',
  navCustomers: 'दूध उत्पादक',
  navRates: 'दरपत्रक',
  navAdvances: 'अॅडव्हान्स',
  navBills: '१० दिवसांचे बिल',
  navFeed: 'पशुखाद्य',
  navMilkSales: 'दूध विक्री',
  navFinance: 'उत्पन्न व खर्च',
  navLedger: 'खातेवही व देयक',
  navReports: 'अहवाल व निर्यात',
  navRecycleBin: 'रिसायकल बिन',
  navAudit: 'ऑडिट इतिहास',
  navSettings: 'प्रोफाइल व सेटिंग्ज',
  navSecurity: 'उपकरणे व सत्रे',
  navSync: 'क्लाउड सिंक',
  rateUnavailableAlert: RATE_NOT_AVAILABLE_MR,
  exportCsv: 'CSV डाउनलोड',
  print: 'प्रिंट / PDF',
  loginTitle: 'DairySphere वेबमध्ये लॉगिन करा',
  roleAdmin: 'ग्लोबल अॅडमिन',
  roleOwner: 'डेअरी मालक',
  roleCustomer: 'ग्राहक पोर्टल',
};

export function t(lang: AppLanguage): CopyMap {
  return lang === 'mr' ? MR : EN;
}
