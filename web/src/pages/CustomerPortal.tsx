import { useEffect, useState } from 'react';
import {
  Download,
  Droplets,
  FileText,
  Info,
  Loader2,
  Phone,
  ShoppingBag,
  Wallet,
} from 'lucide-react';
import type {
  AppLanguage,
  CustomerCloudSlip,
  CustomerPortalSummary,
  ThemeMode,
} from '../types';
import { BrandShell, type NavItem } from '../components/BrandShell';
import { Badge, EmptyState, StatCard, type ToastMessage } from '../components/UiKit';
import { formatInr, formatLiters, formatShortDateTime } from '../lib/format';
import type { DocumentData, QueryDocumentSnapshot } from 'firebase/firestore';
import { mergePaginatedItems } from '../lib/quotaPolicy';
import { isFirebaseStorageEnabled, STORAGE_DISABLED_MESSAGE } from '../lib/firebase';
import {
  fetchCustomerPortal,
  fetchCustomerSlipsPage,
  getSafeSlipDownloadUrl,
  subscribeCustomerPortalGuard,
} from '../services/authService';

interface CustomerPortalProps {
  customerUid: string;
  customerEmail: string;
  dairyId: string;
  lang: AppLanguage;
  onToggleLang: () => void;
  theme: ThemeMode;
  onToggleTheme: () => void;
  helpline: string | null;
  onLogout: () => void;
  onForceSignOut: (reason: string) => void;
  onToast: (toast: Omit<ToastMessage, 'id'>) => void;
}

export function CustomerPortal({
  customerUid,
  customerEmail,
  dairyId,
  lang,
  onToggleLang,
  theme,
  onToggleTheme,
  helpline,
  onLogout,
  onForceSignOut,
  onToast,
}: CustomerPortalProps) {
  const [nav, setNav] = useState<'summary' | 'slips'>('summary');
  const [summary, setSummary] = useState<CustomerPortalSummary | null>(null);
  const [slips, setSlips] = useState<CustomerCloudSlip[]>([]);
  const [slipsHasMore, setSlipsHasMore] = useState(false);
  const [slipsCursor, setSlipsCursor] = useState<QueryDocumentSnapshot<DocumentData> | null>(null);
  const [loadingMoreSlips, setLoadingMoreSlips] = useState(false);
  const [loading, setLoading] = useState(true);
  const [downloadingId, setDownloadingId] = useState<string | null>(null);
  const storageEnabled = isFirebaseStorageEnabled();

  useEffect(() => {
    let active = true;
    let unsubGuard: (() => void) | null = null;
    let revoked = false;

    const triggerRevoke = (reason: string) => {
      if (!active || revoked) return;
      revoked = true;
      onForceSignOut(reason);
    };

    subscribeCustomerPortalGuard(dairyId, customerUid, triggerRevoke)
      .then((fn) => {
        if (!active) fn();
        else unsubGuard = fn;
      })
      .catch(() => {
        // Initial fetch below also verifies membership server-side
      });

    (async () => {
      setLoading(true);
      try {
        const [p, s] = await Promise.all([
          fetchCustomerPortal(dairyId, customerUid),
          fetchCustomerSlipsPage(dairyId, customerUid),
        ]);
        if (!active) return;
        if (!p || p.dairyId.trim() !== dairyId.trim() || p.customerUid.trim() !== customerUid.trim()) {
          triggerRevoke('Your Customer Web Portal membership is inactive, revoked, or mismatched.');
          return;
        }
        setSummary(p);
        setSlips(s.items);
        setSlipsHasMore(s.hasMore);
        setSlipsCursor(s.cursor);
      } catch (err) {
        if (active) {
          onToast({
            kind: 'error',
            text: err instanceof Error ? err.message : 'Unable to load customer portal data.',
          });
        }
      } finally {
        if (active) setLoading(false);
      }
    })();
    return () => {
      active = false;
      if (unsubGuard) unsubGuard();
    };
  }, [dairyId, customerUid, onForceSignOut, onToast]);

  const handleLoadMoreSlips = async () => {
    if (!slipsHasMore || !slipsCursor || loadingMoreSlips) return;
    setLoadingMoreSlips(true);
    try {
      const res = await fetchCustomerSlipsPage(dairyId, customerUid, { cursor: slipsCursor });
      setSlips((prev) =>
        mergePaginatedItems(
          prev,
          res.items,
          (s) => s.slipId,
          (a, b) =>
            (b.periodEndDate || b.collectionDate || '').localeCompare(
              a.periodEndDate || a.collectionDate || ''
            )
        )
      );
      setSlipsHasMore(res.hasMore);
      setSlipsCursor(res.cursor);
    } catch (err) {
      onToast({
        kind: 'error',
        text: err instanceof Error ? err.message : 'Unable to load more slips.',
      });
    } finally {
      setLoadingMoreSlips(false);
    }
  };

  const handleDownload = async (slip: CustomerCloudSlip) => {
    if (!storageEnabled) {
      onToast({ kind: 'info', text: STORAGE_DISABLED_MESSAGE });
      return;
    }
    if (!summary) {
      onToast({ kind: 'error', text: 'Customer portal session is not verified.' });
      return;
    }
    if (
      slip.dairyId.trim() !== dairyId.trim() ||
      slip.ownerUid.trim() !== summary.ownerUid.trim() ||
      (slip.customerUid || '').trim() !== customerUid.trim()
    ) {
      onToast({
        kind: 'error',
        text: 'This slip does not belong to your authorized account and cannot be downloaded.',
      });
      return;
    }
    setDownloadingId(slip.slipId);
    try {
      const url = await getSafeSlipDownloadUrl(slip.storagePath, {
        expectedOwnerUid: summary.ownerUid,
        expectedCustomerUid: customerUid,
      });
      window.open(url, '_blank', 'noopener,noreferrer');
    } catch (err) {
      onToast({
        kind: 'error',
        text: err instanceof Error ? err.message : 'Could not download slip PDF.',
      });
    } finally {
      setDownloadingId(null);
    }
  };

  const navItems: NavItem[] = [
    { id: 'summary', label: lang === 'mr' ? 'खाते सारांश' : 'Account Summary', icon: <Droplets className="h-4 w-4" /> },
    { id: 'slips', label: lang === 'mr' ? 'क्लाउड स्लिप्स' : 'Cloud Slips & Bills', icon: <FileText className="h-4 w-4" />, badge: slips.length },
  ];

  return (
    <BrandShell
      lang={lang}
      onToggleLang={onToggleLang}
      theme={theme}
      onToggleTheme={onToggleTheme}
      roleLabel={lang === 'mr' ? 'ग्राहक पोर्टल (Read-Only)' : 'Customer Portal (Read-Only)'}
      userName={summary?.customerCode || 'Customer'}
      userSubtitle={customerEmail}
      navItems={navItems}
      activeNav={nav}
      onSelectNav={(id) => setNav(id as typeof nav)}
      onLogout={onLogout}
      syncStatus={{ label: 'Read-Only Cloud View', ok: true }}
      helpline={helpline}
    >
      {loading ? (
        <div className="flex items-center justify-center py-20 gap-2 text-sm text-muted">
          <Loader2 className="h-5 w-5 animate-spin" /> Loading customer account...
        </div>
      ) : nav === 'summary' ? (
        <div className="space-y-6">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h1 className="text-xl sm:text-2xl font-bold text-slate-900 dark:text-white">
                {lang === 'mr' ? 'माझे दूध खाते' : 'My Dairy Account'}
              </h1>
              <p className="text-sm text-muted">
                Dairy ID: <span className="font-mono">{dairyId}</span> · Code:{' '}
                <span className="font-mono">{summary?.customerCode || '—'}</span>
              </p>
            </div>
            <Badge tone="info">Read-Only</Badge>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
            <StatCard
              label={lang === 'mr' ? 'एकूण दूध (लिटर)' : 'Total Milk'}
              value={formatLiters(summary?.totalMilkLiters)}
              icon={<Droplets className="h-5 w-5" />}
              accent="cow"
            />
            <StatCard
              label={lang === 'mr' ? 'प्रलंबित रक्कम' : 'Outstanding Balance'}
              value={formatInr(summary?.outstandingBalance)}
              icon={<Wallet className="h-5 w-5" />}
              accent="primary"
            />
            <StatCard
              label={lang === 'mr' ? 'पशुखाद्य बाकी' : 'Feed Outstanding'}
              value={formatInr(summary?.feedOutstanding)}
              icon={<ShoppingBag className="h-5 w-5" />}
              accent="warning"
            />
          </div>

          <div className="ds-card p-5 space-y-3">
            <div className="flex items-start gap-2.5 text-sm text-slate-700 dark:text-slate-300">
              <Info className="h-5 w-5 text-primary shrink-0 mt-0.5" />
              <div className="space-y-1">
                <p className="font-semibold">
                  {lang === 'mr' ? 'माहिती अद्ययावत वेळ:' : 'Last updated by dairy:'}{' '}
                  {formatShortDateTime(summary?.updatedAtMillis)}
                </p>
                <p className="text-xs text-muted">
                  {lang === 'mr'
                    ? 'सध्याच्या सुरक्षित Firestore नियमांनुसार येथे फक्त तुमचा खाते सारांश व डेअरी मालकाने पाठवलेल्या PDF स्लिप्स दिसतात. सविस्तर दूध संकलन, लेजर व बिल तपशील फक्त मंजूर सुरक्षा नियम अद्यतनानंतर उपलब्ध होतील.'
                    : 'Under current Firestore security rules, this portal shows your account summary and published PDF slips only. Detailed milk collection, ledger, and bill rows require an approved security rules update.'}
                </p>
              </div>
            </div>
            {helpline && (
              <div className="pt-3 border-t border-slate-200 dark:border-slate-700 flex items-center gap-2 text-sm font-semibold text-primary-dark dark:text-primary-light">
                <Phone className="h-4 w-4" />
                <span>Support Helpline: {helpline}</span>
              </div>
            )}
          </div>
        </div>
      ) : (
        <div className="space-y-4">
          <h2 className="text-lg font-bold">
            {lang === 'mr' ? 'उपलब्ध PDF स्लिप्स व बिले' : 'Available Cloud PDF Slips'}
          </h2>
          {!storageEnabled && (
            <div className="p-3.5 rounded-xl border border-amber-300 bg-amber-50 dark:bg-amber-950/40 dark:border-amber-800 text-amber-900 dark:text-amber-100 text-xs flex gap-2.5">
              <Info className="h-4 w-4 shrink-0 mt-0.5 text-amber-600" />
              <p>
                {lang === 'mr'
                  ? 'या Spark Free Plan स्टेजिंग प्रकल्पावर Firebase Storage अक्षम आहे. फाईल अपलोड आणि क्लाउड PDF स्लिप डाउनलोड सध्या उपलब्ध नाहीत.'
                  : STORAGE_DISABLED_MESSAGE}
              </p>
            </div>
          )}
          {slips.length === 0 ? (
            <EmptyState
              title="No cloud slips published yet"
              description={
                storageEnabled
                  ? 'Once your dairy owner uploads slips to Firebase Storage, they will appear here automatically.'
                  : 'File uploads and cloud PDF slip storage are disabled on this Spark Free Plan environment.'
              }
              icon={<FileText className="h-8 w-8" />}
            />
          ) : (
            <div className="ds-card overflow-x-auto">
              <table className="w-full text-sm">
                <thead>
                  <tr className="text-left text-xs uppercase text-muted border-b border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-800/60">
                    <th className="py-3 px-4">Type</th>
                    <th className="py-3 px-3">Date / Period</th>
                    <th className="py-3 px-3">Milk / Session</th>
                    <th className="py-3 px-3">File</th>
                    <th className="py-3 px-4 text-right">Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                  {slips.map((slip) => (
                    <tr key={slip.slipId}>
                      <td className="py-3 px-4 font-semibold">{slip.slipType.replace(/_/g, ' ')}</td>
                      <td className="py-3 px-3 text-xs text-muted">
                        {slip.periodStartDate && slip.periodEndDate
                          ? `${slip.periodStartDate} → ${slip.periodEndDate}`
                          : slip.collectionDate || '—'}
                      </td>
                      <td className="py-3 px-3">
                        <Badge tone={slip.milkType === 'BUFFALO' ? 'buffalo' : 'cow'}>
                          {slip.milkType}
                        </Badge>{' '}
                        <span className="text-xs text-muted">{slip.session}</span>
                      </td>
                      <td className="py-3 px-3 font-mono text-xs">{slip.fileName}</td>
                      <td className="py-3 px-4 text-right">
                        <button
                          type="button"
                          disabled={!storageEnabled || downloadingId === slip.slipId}
                          onClick={() => handleDownload(slip)}
                          title={storageEnabled ? 'Download PDF slip' : STORAGE_DISABLED_MESSAGE}
                          className="ds-btn-secondary py-1.5 px-3 text-xs disabled:opacity-50"
                        >
                          {downloadingId === slip.slipId ? (
                            <Loader2 className="h-3.5 w-3.5 animate-spin" />
                          ) : (
                            <Download className="h-3.5 w-3.5" />
                          )}
                          <span>{storageEnabled ? 'PDF' : 'Unavailable'}</span>
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              {slipsHasMore && (
                <div className="p-3 border-t border-slate-200 dark:border-slate-700 flex items-center justify-between gap-2 text-xs text-muted">
                  <span>Showing {slips.length} published slip(s). Older slips available.</span>
                  <button
                    type="button"
                    disabled={loadingMoreSlips}
                    onClick={handleLoadMoreSlips}
                    className="ds-btn-secondary py-1.5 px-3 text-xs"
                  >
                    {loadingMoreSlips && <Loader2 className="h-3 w-3 animate-spin" />}
                    <span>Load More Slips</span>
                  </button>
                </div>
              )}
            </div>
          )}
        </div>
      )}
    </BrandShell>
  );
}
