import React, { useState } from 'react';
import {
  AlertTriangle,
  Cloud,
  Download,
  Languages,
  LogOut,
  Menu,
  Moon,
  Phone,
  Sun,
  Trash2,
  X,
} from 'lucide-react';
import type { AppLanguage, SyncHealthStatus, ThemeMode } from '../types';
import { t } from '../lib/i18n';
import { ConfirmDialog } from './UiKit';

export interface LogoutQueueInfo {
  total: number;
  pending: number;
  failed: number;
  conflict: number;
  hasSensitivePii: boolean;
  onExportAndClearAndLogout: () => void;
  onClearAndLogout: () => void;
}

export interface NavItem {
  id: string;
  label: string;
  icon: React.ReactNode;
  badge?: number;
}

interface BrandShellProps {
  lang: AppLanguage;
  onToggleLang: () => void;
  theme: ThemeMode;
  onToggleTheme: () => void;
  roleLabel: string;
  userName: string;
  userSubtitle: string;
  navItems: NavItem[];
  activeNav: string;
  onSelectNav: (id: string) => void;
  onLogout: () => void;
  syncStatus?: { label: string; ok: boolean; status?: SyncHealthStatus };
  helpline?: string | null;
  logoutQueueInfo?: LogoutQueueInfo;
  children: React.ReactNode;
}

export function BrandShell({
  lang,
  onToggleLang,
  theme,
  onToggleTheme,
  roleLabel,
  userName,
  userSubtitle,
  navItems,
  activeNav,
  onSelectNav,
  onLogout,
  syncStatus,
  helpline,
  logoutQueueInfo,
  children,
}: BrandShellProps) {
  const copy = t(lang);
  const [mobileOpen, setMobileOpen] = useState(false);
  const [logoutOpen, setLogoutOpen] = useState(false);
  const logoutQueueTitleId = React.useId();

  const sidebarContent = (
    <div className="flex flex-col h-full bg-surface text-slate-900 dark:text-slate-100 border-r border-slate-200 dark:border-slate-700/80">
      <div className="p-4 flex items-center gap-3 border-b border-slate-200 dark:border-slate-700/80">
        <img
          src="/logo.png"
          alt="DairySphere Logo"
          className="h-10 w-10 rounded-xl object-cover shrink-0 border border-slate-200 dark:border-slate-700"
        />
        <div className="min-w-0">
          <p className="text-sm font-bold text-primary-dark dark:text-primary-light truncate">
            DairySphere
          </p>
          <p className="text-[11px] font-medium text-muted truncate">{roleLabel}</p>
        </div>
        <button
          type="button"
          onClick={() => setMobileOpen(false)}
          className="ml-auto lg:hidden p-1.5 rounded-lg hover:bg-slate-100 dark:hover:bg-slate-800"
          aria-label="Close menu"
        >
          <X className="h-5 w-5" />
        </button>
      </div>

      <nav className="flex-1 overflow-y-auto p-3 space-y-1">
        {navItems.map((item) => {
          const active = item.id === activeNav;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => {
                onSelectNav(item.id);
                setMobileOpen(false);
              }}
              className={`w-full flex items-center gap-3 px-3 py-2.5 rounded-xl text-sm font-medium transition cursor-pointer ${
                active
                  ? 'bg-primary text-white shadow-sm'
                  : 'text-slate-700 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800/80'
              }`}
            >
              <span className="shrink-0">{item.icon}</span>
              <span className="truncate flex-1 text-left">{item.label}</span>
              {typeof item.badge === 'number' && item.badge > 0 && (
                <span
                  className={`text-[11px] font-bold px-1.5 py-0.5 rounded-full ${
                    active ? 'bg-white/25 text-white' : 'bg-red-100 text-red-700 dark:bg-red-900/60 dark:text-red-200'
                  }`}
                >
                  {item.badge}
                </span>
              )}
            </button>
          );
        })}
      </nav>

      <div className="p-3 border-t border-slate-200 dark:border-slate-700/80 space-y-2">
        {helpline && (
          <div className="flex items-center gap-2 px-3 py-2 rounded-xl bg-primary-soft text-primary-dark dark:text-primary-light text-xs font-semibold">
            <Phone className="h-3.5 w-3.5 shrink-0" />
            <span className="truncate">Helpline: {helpline}</span>
          </div>
        )}
        <div className="px-3 py-2 rounded-xl bg-slate-50 dark:bg-slate-800/70">
          <p className="text-xs font-semibold truncate">{userName}</p>
          <p className="text-[11px] text-muted truncate">{userSubtitle}</p>
        </div>
        <button
          type="button"
          onClick={() => setLogoutOpen(true)}
          className="w-full flex items-center justify-center gap-2 px-3 py-2 rounded-xl text-sm font-semibold text-red-600 dark:text-red-400 hover:bg-red-50 dark:hover:bg-red-950/40 transition cursor-pointer"
        >
          <LogOut className="h-4 w-4" />
          <span>{copy.logout}</span>
        </button>
      </div>
    </div>
  );

  return (
    <div className="min-h-screen flex bg-surface-muted">
      {/* Desktop fixed sidebar */}
      <aside className="hidden lg:block w-64 shrink-0 sticky top-0 h-screen no-print">
        {sidebarContent}
      </aside>

      {/* Mobile drawer */}
      {mobileOpen && (
        <div className="fixed inset-0 z-40 lg:hidden flex no-print">
          <div
            className="fixed inset-0 bg-slate-900/45"
            onClick={() => setMobileOpen(false)}
          />
          <aside className="relative z-50 w-72 max-w-[85vw] h-full shadow-2xl">
            {sidebarContent}
          </aside>
        </div>
      )}

      {/* Main content area */}
      <div className="flex-1 min-w-0 flex flex-col">
        <header className="sticky top-0 z-30 h-16 bg-surface/95 backdrop-blur-sm border-b border-slate-200 dark:border-slate-700/80 px-4 sm:px-6 flex items-center justify-between gap-3 no-print">
          <div className="flex items-center gap-3 min-w-0">
            <button
              type="button"
              onClick={() => setMobileOpen(true)}
              className="lg:hidden p-2 rounded-lg text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800"
              aria-label="Open menu"
            >
              <Menu className="h-5 w-5" />
            </button>
            <div className="min-w-0">
              <p className="text-sm sm:text-base font-bold text-slate-900 dark:text-white truncate">
                {navItems.find((n) => n.id === activeNav)?.label || copy.appName}
              </p>
              <p className="text-[11px] text-muted truncate hidden sm:block">{copy.tagline}</p>
            </div>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            {syncStatus && (() => {
              const tone = syncStatus.status ?? (syncStatus.ok ? 'SYNCED' : 'FAILED');
              const toneClass =
                tone === 'SYNCED'
                  ? 'bg-emerald-50 text-emerald-700 dark:bg-emerald-950/60 dark:text-emerald-300'
                  : tone === 'PENDING'
                    ? 'bg-blue-50 text-blue-700 dark:bg-blue-950/60 dark:text-blue-300'
                    : tone === 'CONFLICT'
                      ? 'bg-red-50 text-red-700 dark:bg-red-950/60 dark:text-red-300'
                      : 'bg-amber-50 text-amber-800 dark:bg-amber-950/60 dark:text-amber-300';
              return (
                <div
                  className={`hidden sm:inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-xs font-semibold ${toneClass}`}
                >
                  <Cloud className="h-3.5 w-3.5" />
                  <span>{syncStatus.label}</span>
                </div>
              );
            })()}
            <button
              type="button"
              onClick={onToggleLang}
              className="inline-flex items-center gap-1.5 px-2.5 py-2 rounded-lg border border-slate-200 dark:border-slate-700 text-xs font-semibold hover:bg-slate-100 dark:hover:bg-slate-800 transition cursor-pointer"
              title="Switch Language"
            >
              <Languages className="h-4 w-4 text-primary" />
              <span>{lang === 'mr' ? 'EN' : 'मराठी'}</span>
            </button>
            <button
              type="button"
              onClick={onToggleTheme}
              className="p-2 rounded-lg border border-slate-200 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 transition cursor-pointer"
              aria-label="Toggle theme"
            >
              {theme === 'dark' ? (
                <Sun className="h-4 w-4 text-amber-400" />
              ) : (
                <Moon className="h-4 w-4 text-slate-600" />
              )}
            </button>
          </div>
        </header>

        <main className="flex-1 p-4 sm:p-6 max-w-7xl w-full mx-auto">{children}</main>
      </div>

      {logoutQueueInfo && logoutQueueInfo.total > 0 ? (
        logoutOpen ? (
          <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/55 backdrop-blur-xs p-4">
            <div
              role="dialog"
              aria-modal="true"
              aria-labelledby={logoutQueueTitleId}
              className="ds-card max-w-lg w-full p-6 shadow-2xl space-y-4"
            >
              <div className="flex items-start gap-3">
                <div className="p-2 rounded-xl bg-amber-100 text-amber-800 dark:bg-amber-950/60 dark:text-amber-300 shrink-0">
                  <AlertTriangle className="h-5 w-5" />
                </div>
                <div className="space-y-1">
                  <h3 id={logoutQueueTitleId} className="text-lg font-bold text-slate-900 dark:text-white">
                    {copy.logout} — Unsynced Queue Detected ({logoutQueueInfo.total})
                  </h3>
                  <p className="text-xs text-muted">
                    Pending: <strong>{logoutQueueInfo.pending}</strong> · Failed:{' '}
                    <strong>{logoutQueueInfo.failed}</strong> · Conflict:{' '}
                    <strong>{logoutQueueInfo.conflict}</strong>
                  </p>
                </div>
              </div>

              <div className="p-3 rounded-xl bg-amber-50 border border-amber-300 text-amber-950 dark:bg-amber-950/40 dark:border-amber-800 dark:text-amber-100 text-xs space-y-1">
                {logoutQueueInfo.hasSensitivePii && (
                  <p className="font-semibold">
                    Sensitive Customer &amp; financial records are queued in this browser&apos;s local storage.
                  </p>
                )}
                <p>
                  Browser offline queue data is <strong>not encrypted</strong>. On a shared or public computer,
                  export a recovery JSON backup and clear this browser&apos;s queue before signing out. Your
                  queued records are isolated to your Owner account inside this browser.
                </p>
              </div>

              <div className="space-y-2 pt-1">
                <button
                  type="button"
                  onClick={() => {
                    setLogoutOpen(false);
                    logoutQueueInfo.onExportAndClearAndLogout();
                  }}
                  className="w-full ds-btn-primary justify-center"
                >
                  <Download className="h-4 w-4" />
                  <span>Export Recovery JSON, Clear Queue &amp; Logout</span>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setLogoutOpen(false);
                    onLogout();
                  }}
                  className="w-full ds-btn-secondary justify-center"
                >
                  <LogOut className="h-4 w-4" />
                  <span>Keep Queue on This Device (Unencrypted) &amp; Logout</span>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setLogoutOpen(false);
                    logoutQueueInfo.onClearAndLogout();
                  }}
                  className="w-full inline-flex items-center justify-center gap-2 rounded-lg px-4 py-2.5 text-sm font-semibold text-white bg-red-600 hover:bg-red-700 transition cursor-pointer"
                >
                  <Trash2 className="h-4 w-4" />
                  <span>Clear Queue Without Exporting &amp; Logout</span>
                </button>
                <button
                  type="button"
                  onClick={() => setLogoutOpen(false)}
                  className="w-full ds-btn-secondary justify-center"
                >
                  {copy.cancel}
                </button>
              </div>
            </div>
          </div>
        ) : null
      ) : (
        <ConfirmDialog
          open={logoutOpen}
          title={copy.logout}
          message={copy.confirmLogout}
          confirmLabel={copy.logout}
          cancelLabel={copy.cancel}
          danger
          onCancel={() => setLogoutOpen(false)}
          onConfirm={() => {
            setLogoutOpen(false);
            onLogout();
          }}
        />
      )}
    </div>
  );
}
