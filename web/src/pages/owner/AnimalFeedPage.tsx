import React, { useMemo, useRef, useState } from 'react';
import { AlertTriangle, Loader2, Package, Plus, Search, ShoppingBag, Truck, Wallet } from 'lucide-react';
import type {
  AppLanguage,
  FeedProduct,
  OwnerWorkspaceData,
} from '../../types';
import { newUuid } from '../../lib/crypto';
import { formatInr, formatMoney, parseMoney, todayIsoDate } from '../../lib/format';
import { generateCollisionSafeCode, generateCollisionSafeNumericId } from '../../lib/idGenerator';
import { fromPaise, toPaise } from '../../lib/billEngine';
import {
  buildFeedPaymentPlan,
  buildFeedPurchasePlan,
  buildFeedSalePlan,
} from '../../lib/feedEngine';
import { Badge, EmptyState, Modal, StatCard, type ToastMessage } from '../../components/UiKit';
import {
  type TenantWriteContext,
  commitSyncPlanAtomic,
} from '../../services/syncService';

interface AnimalFeedPageProps {
  data: OwnerWorkspaceData;
  ctx: TenantWriteContext;
  lang: AppLanguage;
  onToast: (toast: Omit<ToastMessage, 'id'>) => void;
}

export function AnimalFeedPage({ data, ctx, lang, onToast }: AnimalFeedPageProps) {
  const [tab, setTab] = useState<'products' | 'purchases' | 'sales' | 'payments'>('products');
  const [productModal, setProductModal] = useState(false);
  const [purchaseModal, setPurchaseModal] = useState(false);
  const [saleModal, setSaleModal] = useState(false);
  const [paymentModal, setPaymentModal] = useState(false);
  const [saving, setSaving] = useState(false);
  const [search, setSearch] = useState('');
  const [lowStockOnly, setLowStockOnly] = useState(false);
  const submittingRef = useRef(false);
  const draftProductUuidRef = useRef('');
  const draftPurchaseUuidRef = useRef('');
  const draftPurchaseMvUuidRef = useRef('');
  const draftSaleUuidRef = useRef('');
  const draftSaleMvUuidRef = useRef('');
  const draftPaymentUuidRef = useRef('');

  const [pForm, setPForm] = useState({
    productName: '',
    category: 'CATTLE_FEED',
    unit: 'BAG',
    purchasePrice: '',
    sellingPrice: '',
    lowStockThreshold: '5',
    supplierName: '',
  });
  const [purForm, setPurForm] = useState({
    productUuid: '',
    supplierName: '',
    invoiceNumber: '',
    quantity: '',
    unitCost: '',
    paidAmount: '',
    paymentMode: 'CASH',
    remarks: '',
  });
  const [saleForm, setSaleForm] = useState({
    customerUuid: '',
    productUuid: '',
    quantity: '',
    paidAtSale: '',
    settlementMode: 'CREDIT',
    remarks: '',
  });
  const [payForm, setPayForm] = useState({
    customerUuid: '',
    amount: '',
    paymentMode: 'CASH',
    referenceNumber: '',
    remarks: '',
  });

  const products = useMemo(
    () => data.feedProducts.filter((p) => !p.meta.deleted && !p.data.isDeleted),
    [data.feedProducts]
  );
  const activeCustomers = useMemo(
    () => data.customers.filter((c) => !c.meta.deleted && !c.data.isDeleted),
    [data.customers]
  );
  const orders = useMemo(
    () => data.feedOrders.filter((o) => !o.meta.deleted && !o.data.isDeleted),
    [data.feedOrders]
  );
  const purchases = useMemo(
    () => data.feedPurchases.filter((p) => !p.meta.deleted && !p.data.isDeleted),
    [data.feedPurchases]
  );
  const payments = useMemo(
    () => data.feedPayments.filter((p) => !p.meta.deleted),
    [data.feedPayments]
  );

  const lowStockCount = products.filter((p) => p.data.stockQuantity <= p.data.lowStockThreshold).length;
  const totalSupplierPending = fromPaise(
    purchases.reduce((s, p) => s + Math.max(0, toPaise(p.data.pendingAmount)), 0)
  );
  const totalCustomerDue = fromPaise(
    orders
      .filter((o) => String(o.data.status || '').toUpperCase() !== 'CANCELLED')
      .reduce((s, o) => s + Math.max(0, toPaise(o.data.pendingDueAmount)), 0)
  );

  const query = search.trim().toLowerCase();
  const filteredProducts = useMemo(
    () =>
      products.filter((p) => {
        if (lowStockOnly && p.data.stockQuantity > p.data.lowStockThreshold) return false;
        if (!query) return true;
        return (
          p.data.productName.toLowerCase().includes(query) ||
          p.data.productCode.toLowerCase().includes(query) ||
          String(p.data.supplierName || '').toLowerCase().includes(query)
        );
      }),
    [products, lowStockOnly, query]
  );
  const filteredPurchases = useMemo(
    () =>
      purchases.filter((p) => {
        if (!query) return true;
        return (
          p.data.purchaseNumber.toLowerCase().includes(query) ||
          p.data.supplierName.toLowerCase().includes(query) ||
          String(p.data.invoiceNumber || '').toLowerCase().includes(query)
        );
      }),
    [purchases, query]
  );
  const filteredOrders = useMemo(
    () =>
      orders.filter((o) => {
        if (!query) return true;
        return (
          o.data.orderNumber.toLowerCase().includes(query) ||
          o.data.customerNameSnapshot.toLowerCase().includes(query) ||
          String(o.data.settlementMode || '').toLowerCase().includes(query)
        );
      }),
    [orders, query]
  );
  const filteredPayments = useMemo(
    () =>
      payments.filter((p) => {
        if (!query) return true;
        return (
          p.data.paymentNumber.toLowerCase().includes(query) ||
          p.data.customerNameSnapshot.toLowerCase().includes(query) ||
          String(p.data.paymentMode || '').toLowerCase().includes(query)
        );
      }),
    [payments, query]
  );

  const openProductModal = () => {
    draftProductUuidRef.current = newUuid('FPRD');
    setProductModal(true);
  };

  const openPurchaseModal = () => {
    draftPurchaseUuidRef.current = newUuid('FPUR');
    draftPurchaseMvUuidRef.current = newUuid('FMV');
    setPurchaseModal(true);
  };

  const openSaleModal = () => {
    draftSaleUuidRef.current = newUuid('FORD');
    draftSaleMvUuidRef.current = newUuid('FMV');
    setSaleModal(true);
  };

  const openPaymentModal = () => {
    draftPaymentUuidRef.current = newUuid('FPAY');
    setPaymentModal(true);
  };

  const handleAddProduct = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submittingRef.current) return;
    const trimmedName = pForm.productName.trim();
    if (!trimmedName) {
      onToast({ kind: 'error', text: 'Enter a product name.' });
      return;
    }
    const purchasePrice = parseMoney(pForm.purchasePrice);
    const sellingPrice = parseMoney(pForm.sellingPrice);
    if (purchasePrice <= 0 || sellingPrice <= 0) {
      onToast({ kind: 'error', text: 'Enter valid positive purchase and selling prices.' });
      return;
    }
    submittingRef.current = true;
    setSaving(true);
    try {
      const productId = generateCollisionSafeNumericId();
      const syncUuid = draftProductUuidRef.current || newUuid('FPRD');
      if (products.some((p) => p.meta.syncUuid === syncUuid)) {
        throw new Error('This product submission was already recorded.');
      }
      const payload: FeedProduct = {
        productId,
        productCode: generateCollisionSafeCode('FD'),
        productName: trimmedName,
        normalizedName: trimmedName.toLowerCase(),
        category: pForm.category,
        unit: pForm.unit,
        purchasePrice: formatMoney(purchasePrice),
        sellingPrice: formatMoney(sellingPrice),
        stockQuantity: 0,
        lowStockThreshold: Math.max(0, Number(pForm.lowStockThreshold || 5)),
        isActive: true,
        supplierName: pForm.supplierName.trim() || null,
        isDeleted: false,
        recordVersion: 1,
        syncUuid,
        updatedAt: Date.now(),
      };
      await commitSyncPlanAtomic(
        ctx,
        [
          {
            entityType: 'FEED_PRODUCT',
            localRecordId: productId,
            syncUuid,
            operationType: 'CREATE',
            payload: payload as unknown as Record<string, unknown>,
            recordVersion: 1,
          },
        ],
        {
          moduleName: 'ANIMAL_FEED',
          recordId: payload.productCode,
          actionType: 'CREATE_PRODUCT',
          diffSummary: `${payload.productName} (${payload.unit}) · Buy ${formatInr(purchasePrice)} / Sell ${formatInr(sellingPrice)}`,
        }
      );
      setProductModal(false);
      draftProductUuidRef.current = '';
      setPForm({
        productName: '',
        category: 'CATTLE_FEED',
        unit: 'BAG',
        purchasePrice: '',
        sellingPrice: '',
        lowStockThreshold: '5',
        supplierName: '',
      });
      onToast({ kind: 'success', text: 'Feed product added.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Add product failed.' });
    } finally {
      submittingRef.current = false;
      setSaving(false);
    }
  };

  const handlePurchase = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submittingRef.current) return;
    const productItem = products.find((p) => p.meta.syncUuid === purForm.productUuid);
    const qty = Number(purForm.quantity);
    const cost = parseMoney(purForm.unitCost);
    if (!productItem || qty <= 0 || cost <= 0) {
      onToast({ kind: 'error', text: 'Select product, positive quantity, and unit cost.' });
      return;
    }
    submittingRef.current = true;
    setSaving(true);
    try {
      const plan = buildFeedPurchasePlan({
        data,
        product: productItem,
        supplierName: purForm.supplierName,
        invoiceNumber: purForm.invoiceNumber,
        quantity: qty,
        unitCost: cost,
        paidAmount: Math.max(0, parseMoney(purForm.paidAmount)),
        paymentMode: purForm.paymentMode,
        purchaseDate: todayIsoDate(),
        actorName: ctx.actorName,
        remarks: purForm.remarks,
        purchaseSyncUuid: draftPurchaseUuidRef.current || undefined,
        movementSyncUuid: draftPurchaseMvUuidRef.current || undefined,
        uuidFactory: newUuid,
      });
      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
      setPurchaseModal(false);
      draftPurchaseUuidRef.current = '';
      draftPurchaseMvUuidRef.current = '';
      setPurForm({
        productUuid: '',
        supplierName: '',
        invoiceNumber: '',
        quantity: '',
        unitCost: '',
        paidAmount: '',
        paymentMode: 'CASH',
        remarks: '',
      });
      onToast({ kind: 'success', text: 'Stock purchase recorded atomically & balance updated.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Purchase failed.' });
    } finally {
      submittingRef.current = false;
      setSaving(false);
    }
  };

  const handleSale = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submittingRef.current) return;
    const customer = activeCustomers.find((c) => c.meta.syncUuid === saleForm.customerUuid);
    const productItem = products.find((p) => p.meta.syncUuid === saleForm.productUuid);
    const qty = Number(saleForm.quantity);
    if (!customer || !productItem || qty <= 0) {
      onToast({ kind: 'error', text: 'Select producer, product, and positive quantity.' });
      return;
    }
    submittingRef.current = true;
    setSaving(true);
    try {
      const plan = buildFeedSalePlan({
        data,
        customer,
        product: productItem,
        quantity: qty,
        paidAtSale: Math.max(0, parseMoney(saleForm.paidAtSale)),
        settlementMode: saleForm.settlementMode,
        saleDate: todayIsoDate(),
        actorName: ctx.actorName,
        remarks: saleForm.remarks,
        orderSyncUuid: draftSaleUuidRef.current || undefined,
        movementSyncUuid: draftSaleMvUuidRef.current || undefined,
        uuidFactory: newUuid,
      });
      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
      setSaleModal(false);
      draftSaleUuidRef.current = '';
      draftSaleMvUuidRef.current = '';
      setSaleForm({
        customerUuid: '',
        productUuid: '',
        quantity: '',
        paidAtSale: '',
        settlementMode: 'CREDIT',
        remarks: '',
      });
      onToast({ kind: 'success', text: 'Feed sale recorded atomically & stock deducted.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Feed sale failed.' });
    } finally {
      submittingRef.current = false;
      setSaving(false);
    }
  };

  const handlePayment = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submittingRef.current) return;
    const customer = activeCustomers.find((c) => c.meta.syncUuid === payForm.customerUuid);
    const amount = parseMoney(payForm.amount);
    if (!customer || amount <= 0) {
      onToast({ kind: 'error', text: 'Select producer and valid payment amount.' });
      return;
    }
    submittingRef.current = true;
    setSaving(true);
    try {
      const plan = buildFeedPaymentPlan({
        data,
        customer,
        amount,
        paymentMode: payForm.paymentMode,
        paymentDate: todayIsoDate(),
        referenceNumber: payForm.referenceNumber,
        remarks: payForm.remarks,
        paymentSyncUuid: draftPaymentUuidRef.current || undefined,
        uuidFactory: newUuid,
      });
      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
      setPaymentModal(false);
      draftPaymentUuidRef.current = '';
      setPayForm({ customerUuid: '', amount: '', paymentMode: 'CASH', referenceNumber: '', remarks: '' });
      onToast({ kind: 'success', text: 'Customer feed payment recorded atomically & allocated.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Payment failed.' });
    } finally {
      submittingRef.current = false;
      setSaving(false);
    }
  };

  return (
    <div className="space-y-5">
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <StatCard label="Products" value={String(products.length)} icon={<Package className="h-5 w-5" />} accent="primary" />
        <StatCard label="Low Stock Alerts" value={String(lowStockCount)} icon={<AlertTriangle className="h-5 w-5" />} accent={lowStockCount > 0 ? 'danger' : 'success'} />
        <StatCard label="Supplier Pending" value={formatInr(totalSupplierPending)} icon={<Truck className="h-5 w-5" />} accent="warning" />
        <StatCard label="Customer Feed Due" value={formatInr(totalCustomerDue)} icon={<Wallet className="h-5 w-5" />} accent="buffalo" />
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="inline-flex p-1 rounded-xl bg-slate-200/70 dark:bg-slate-800 flex-wrap">
          {([
            ['products', lang === 'mr' ? 'उत्पादने व स्टॉक' : 'Products & Stock'],
            ['purchases', lang === 'mr' ? 'खरेदी' : 'Purchases'],
            ['sales', lang === 'mr' ? 'विक्री' : 'Sales'],
            ['payments', lang === 'mr' ? 'पेमेंट्स' : 'Payments'],
          ] as const).map(([id, label]) => (
            <button
              key={id}
              type="button"
              onClick={() => setTab(id)}
              className={`px-3.5 py-1.5 rounded-lg text-xs font-semibold cursor-pointer ${tab === id ? 'bg-surface shadow-sm' : 'text-muted'}`}
            >
              {label}
            </button>
          ))}
        </div>
        <div className="flex flex-wrap gap-2">
          <button type="button" onClick={openProductModal} className="ds-btn-secondary py-2 text-xs"><Plus className="h-3.5 w-3.5" /> Product</button>
          <button type="button" onClick={openPurchaseModal} className="ds-btn-secondary py-2 text-xs"><Truck className="h-3.5 w-3.5" /> Purchase</button>
          <button type="button" onClick={openSaleModal} className="ds-btn-primary py-2 text-xs"><ShoppingBag className="h-3.5 w-3.5" /> Feed Sale</button>
          <button type="button" onClick={openPaymentModal} className="ds-btn-secondary py-2 text-xs"><Wallet className="h-3.5 w-3.5" /> Payment</button>
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-3">
        <div className="relative flex-1 min-w-[200px] max-w-sm">
          <Search className="h-4 w-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            type="text"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder={lang === 'mr' ? 'उत्पादन, पुरवठादार, ऑर्डर किंवा उत्पादक शोधा...' : 'Search product, supplier, order, or producer...'}
            className="ds-input pl-9"
          />
        </div>
        {tab === 'products' && (
          <label className="inline-flex items-center gap-2 text-xs font-semibold cursor-pointer select-none px-3 py-2 rounded-lg border border-slate-200 dark:border-slate-700 bg-surface">
            <input
              type="checkbox"
              checked={lowStockOnly}
              onChange={(e) => setLowStockOnly(e.target.checked)}
            />
            <span>{lang === 'mr' ? 'फक्त कमी स्टॉक' : 'Low Stock Only'}</span>
          </label>
        )}
      </div>

      <div className="ds-card overflow-x-auto">
        {tab === 'products' &&
          (filteredProducts.length === 0 ? (
            <div className="p-6">
              <EmptyState
                title={products.length === 0 ? 'No feed products yet' : 'No products match current filter'}
                icon={<Package className="h-8 w-8" />}
              />
            </div>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                  <th className="py-3 px-4">Code</th>
                  <th className="py-3 px-3">Product</th>
                  <th className="py-3 px-3">Purchase Price</th>
                  <th className="py-3 px-3">Selling Price</th>
                  <th className="py-3 px-3">Stock Balance</th>
                  <th className="py-3 px-4">Status</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                {filteredProducts.map((p) => {
                  const low = p.data.stockQuantity <= p.data.lowStockThreshold;
                  return (
                    <tr key={p.meta.recordKey}>
                      <td className="py-3 px-4 font-mono text-xs">{p.data.productCode}</td>
                      <td className="py-3 px-3 font-semibold">{p.data.productName} <span className="text-xs text-muted">({p.data.unit})</span></td>
                      <td className="py-3 px-3">{formatInr(p.data.purchasePrice)}</td>
                      <td className="py-3 px-3">{formatInr(p.data.sellingPrice)}</td>
                      <td className="py-3 px-3 font-bold">{p.data.stockQuantity} {p.data.unit}</td>
                      <td className="py-3 px-4">
                        <Badge tone={low ? 'danger' : 'success'}>{low ? 'LOW STOCK' : 'IN STOCK'}</Badge>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          ))}

        {tab === 'purchases' &&
          (filteredPurchases.length === 0 ? (
            <div className="p-6"><EmptyState title={purchases.length === 0 ? 'No stock purchases recorded' : 'No purchases match search'} /></div>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                  <th className="py-3 px-4">Date</th>
                  <th className="py-3 px-3">Purchase #</th>
                  <th className="py-3 px-3">Supplier</th>
                  <th className="py-3 px-3">Total</th>
                  <th className="py-3 px-3">Paid</th>
                  <th className="py-3 px-4">Pending</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                {filteredPurchases.map((p) => (
                  <tr key={p.meta.recordKey}>
                    <td className="py-3 px-4 text-xs">{p.data.purchaseDate}</td>
                    <td className="py-3 px-3 font-mono text-xs">{p.data.purchaseNumber}</td>
                    <td className="py-3 px-3 font-medium">{p.data.supplierName}</td>
                    <td className="py-3 px-3">{formatInr(p.data.totalAmount)}</td>
                    <td className="py-3 px-3 text-emerald-700 dark:text-emerald-300">{formatInr(p.data.paidAmount)}</td>
                    <td className="py-3 px-4 font-bold text-amber-700 dark:text-amber-300">{formatInr(p.data.pendingAmount)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          ))}

        {tab === 'sales' &&
          (filteredOrders.length === 0 ? (
            <div className="p-6"><EmptyState title={orders.length === 0 ? 'No feed sales recorded' : 'No sales match search'} /></div>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                  <th className="py-3 px-4">Date</th>
                  <th className="py-3 px-3">Order #</th>
                  <th className="py-3 px-3">Producer</th>
                  <th className="py-3 px-3">Total</th>
                  <th className="py-3 px-3">Pending Due</th>
                  <th className="py-3 px-4">Mode</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                {filteredOrders.map((o) => (
                  <tr key={o.meta.recordKey}>
                    <td className="py-3 px-4 text-xs">{o.data.saleDate}</td>
                    <td className="py-3 px-3 font-mono text-xs">{o.data.orderNumber}</td>
                    <td className="py-3 px-3">{o.data.customerNameSnapshot}</td>
                    <td className="py-3 px-3 font-semibold">{formatInr(o.data.totalAmount)}</td>
                    <td className="py-3 px-3 font-bold text-amber-700 dark:text-amber-300">{formatInr(o.data.pendingDueAmount)}</td>
                    <td className="py-3 px-4"><Badge tone="neutral">{o.data.settlementMode}</Badge></td>
                  </tr>
                ))}
              </tbody>
            </table>
          ))}

        {tab === 'payments' &&
          (filteredPayments.length === 0 ? (
            <div className="p-6"><EmptyState title={payments.length === 0 ? 'No feed payments recorded' : 'No payments match search'} /></div>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                  <th className="py-3 px-4">Date</th>
                  <th className="py-3 px-3">Payment #</th>
                  <th className="py-3 px-3">Producer</th>
                  <th className="py-3 px-3">Amount</th>
                  <th className="py-3 px-4">Mode</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                {filteredPayments.map((p) => (
                  <tr key={p.meta.recordKey}>
                    <td className="py-3 px-4 text-xs">{p.data.paymentDate}</td>
                    <td className="py-3 px-3 font-mono text-xs">{p.data.paymentNumber}</td>
                    <td className="py-3 px-3">{p.data.customerNameSnapshot}</td>
                    <td className="py-3 px-3 font-bold text-emerald-700 dark:text-emerald-300">{formatInr(p.data.amount)}</td>
                    <td className="py-3 px-4"><Badge tone="neutral">{p.data.paymentMode}</Badge></td>
                  </tr>
                ))}
              </tbody>
            </table>
          ))}
      </div>

      <Modal open={productModal} title="Add Feed Product" onClose={() => setProductModal(false)}>
        <form onSubmit={handleAddProduct} className="space-y-3">
          <input required placeholder="Product Name *" value={pForm.productName} onChange={(e) => setPForm({ ...pForm, productName: e.target.value })} className="ds-input" />
          <div className="grid grid-cols-2 gap-3">
            <select value={pForm.unit} onChange={(e) => setPForm({ ...pForm, unit: e.target.value })} className="ds-input">
              <option value="BAG">BAG</option>
              <option value="KG">KG</option>
              <option value="PACK">PACK</option>
            </select>
            <input type="number" min="0" placeholder="Low Stock Threshold" value={pForm.lowStockThreshold} onChange={(e) => setPForm({ ...pForm, lowStockThreshold: e.target.value })} className="ds-input" />
            <input type="number" step="0.01" required placeholder="Purchase Price (₹)" value={pForm.purchasePrice} onChange={(e) => setPForm({ ...pForm, purchasePrice: e.target.value })} className="ds-input" />
            <input type="number" step="0.01" required placeholder="Selling Price (₹)" value={pForm.sellingPrice} onChange={(e) => setPForm({ ...pForm, sellingPrice: e.target.value })} className="ds-input" />
          </div>
          <input placeholder="Supplier Name (optional)" value={pForm.supplierName} onChange={(e) => setPForm({ ...pForm, supplierName: e.target.value })} className="ds-input" />
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setProductModal(false)} className="ds-btn-secondary">Cancel</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">{saving && <Loader2 className="h-4 w-4 animate-spin" />} Save</button>
          </div>
        </form>
      </Modal>

      <Modal open={purchaseModal} title="Record Stock Purchase" onClose={() => setPurchaseModal(false)}>
        <form onSubmit={handlePurchase} className="space-y-3">
          <select required value={purForm.productUuid} onChange={(e) => setPurForm({ ...purForm, productUuid: e.target.value })} className="ds-input">
            <option value="">Select product...</option>
            {products.map((p) => (
              <option key={p.meta.syncUuid} value={p.meta.syncUuid}>{p.data.productName} (Stock: {p.data.stockQuantity})</option>
            ))}
          </select>
          <div className="grid grid-cols-2 gap-3">
            <input placeholder="Supplier Name *" required value={purForm.supplierName} onChange={(e) => setPurForm({ ...purForm, supplierName: e.target.value })} className="ds-input" />
            <input placeholder="Invoice # (optional)" value={purForm.invoiceNumber} onChange={(e) => setPurForm({ ...purForm, invoiceNumber: e.target.value })} className="ds-input" />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <input type="number" step="0.01" min="0.01" required placeholder="Quantity" value={purForm.quantity} onChange={(e) => setPurForm({ ...purForm, quantity: e.target.value })} className="ds-input" />
            <input type="number" step="0.01" min="0.01" required placeholder="Unit Cost (₹)" value={purForm.unitCost} onChange={(e) => setPurForm({ ...purForm, unitCost: e.target.value })} className="ds-input" />
            <input type="number" step="0.01" min="0" placeholder="Paid Now (₹)" value={purForm.paidAmount} onChange={(e) => setPurForm({ ...purForm, paidAmount: e.target.value })} className="ds-input" />
            <select value={purForm.paymentMode} onChange={(e) => setPurForm({ ...purForm, paymentMode: e.target.value })} className="ds-input">
              <option value="CASH">CASH</option><option value="UPI">UPI</option><option value="BANK">BANK</option>
            </select>
          </div>
          <input placeholder="Remarks (optional)" value={purForm.remarks} onChange={(e) => setPurForm({ ...purForm, remarks: e.target.value })} className="ds-input" />
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setPurchaseModal(false)} className="ds-btn-secondary">Cancel</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">{saving && <Loader2 className="h-4 w-4 animate-spin" />} Save Purchase</button>
          </div>
        </form>
      </Modal>

      <Modal open={saleModal} title="Sell Feed to Producer" onClose={() => setSaleModal(false)}>
        <form onSubmit={handleSale} className="space-y-3">
          <select required value={saleForm.customerUuid} onChange={(e) => setSaleForm({ ...saleForm, customerUuid: e.target.value })} className="ds-input">
            <option value="">Select producer...</option>
            {activeCustomers.map((c) => <option key={c.meta.syncUuid} value={c.meta.syncUuid}>{c.data.customerCode} — {c.data.customerName}</option>)}
          </select>
          <select required value={saleForm.productUuid} onChange={(e) => setSaleForm({ ...saleForm, productUuid: e.target.value })} className="ds-input">
            <option value="">Select product...</option>
            {products.map((p) => <option key={p.meta.syncUuid} value={p.meta.syncUuid}>{p.data.productName} — ₹{p.data.sellingPrice} (Avail: {p.data.stockQuantity})</option>)}
          </select>
          <div className="grid grid-cols-2 gap-3">
            <input type="number" step="0.01" min="0.01" required placeholder="Quantity" value={saleForm.quantity} onChange={(e) => setSaleForm({ ...saleForm, quantity: e.target.value })} className="ds-input" />
            <select value={saleForm.settlementMode} onChange={(e) => setSaleForm({ ...saleForm, settlementMode: e.target.value })} className="ds-input">
              <option value="CREDIT">CREDIT</option><option value="CASH">CASH</option><option value="BILL_DEDUCTION">BILL DEDUCTION</option>
            </select>
          </div>
          {saleForm.settlementMode !== 'CASH' && (
            <input type="number" step="0.01" min="0" placeholder="Paid at sale (₹)" value={saleForm.paidAtSale} onChange={(e) => setSaleForm({ ...saleForm, paidAtSale: e.target.value })} className="ds-input" />
          )}
          <input placeholder="Remarks (optional)" value={saleForm.remarks} onChange={(e) => setSaleForm({ ...saleForm, remarks: e.target.value })} className="ds-input" />
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setSaleModal(false)} className="ds-btn-secondary">Cancel</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">{saving && <Loader2 className="h-4 w-4 animate-spin" />} Record Sale</button>
          </div>
        </form>
      </Modal>

      <Modal open={paymentModal} title="Receive Feed Payment" onClose={() => setPaymentModal(false)}>
        <form onSubmit={handlePayment} className="space-y-3">
          <select required value={payForm.customerUuid} onChange={(e) => setPayForm({ ...payForm, customerUuid: e.target.value })} className="ds-input">
            <option value="">Select producer...</option>
            {activeCustomers.map((c) => <option key={c.meta.syncUuid} value={c.meta.syncUuid}>{c.data.customerCode} — {c.data.customerName}</option>)}
          </select>
          <div className="grid grid-cols-2 gap-3">
            <input type="number" step="0.01" min="0.01" required placeholder="Amount (₹)" value={payForm.amount} onChange={(e) => setPayForm({ ...payForm, amount: e.target.value })} className="ds-input" />
            <select value={payForm.paymentMode} onChange={(e) => setPayForm({ ...payForm, paymentMode: e.target.value })} className="ds-input">
              <option value="CASH">CASH</option><option value="UPI">UPI</option><option value="BANK">BANK</option>
            </select>
          </div>
          <input placeholder="Reference / UTR # (optional)" value={payForm.referenceNumber} onChange={(e) => setPayForm({ ...payForm, referenceNumber: e.target.value })} className="ds-input" />
          <input placeholder="Remarks (optional)" value={payForm.remarks} onChange={(e) => setPayForm({ ...payForm, remarks: e.target.value })} className="ds-input" />
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setPaymentModal(false)} className="ds-btn-secondary">Cancel</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">{saving && <Loader2 className="h-4 w-4 animate-spin" />} Record Payment</button>
          </div>
        </form>
      </Modal>
    </div>
  );
}
