import React from 'react';
import { AlertCircle, CheckCircle2, Info, X } from 'lucide-react';

export interface StatCardProps {
  label: string;
  value: string;
  subtitle?: string;
  icon: React.ReactNode;
  accent?: 'primary' | 'cow' | 'buffalo' | 'success' | 'warning' | 'danger' | 'neutral';
  onClick?: () => void;
}

const ACCENT_MAP: Record<NonNullable<StatCardProps['accent']>, string> = {
  primary: 'bg-primary-soft text-primary-dark dark:text-primary-light',
  cow: 'bg-emerald-50 text-emerald-700 dark:bg-emerald-950/60 dark:text-emerald-300',
  buffalo: 'bg-blue-50 text-blue-700 dark:bg-blue-950/60 dark:text-blue-300',
  success: 'bg-emerald-50 text-emerald-700 dark:bg-emerald-950/60 dark:text-emerald-300',
  warning: 'bg-amber-50 text-amber-800 dark:bg-amber-950/60 dark:text-amber-300',
  danger: 'bg-red-50 text-red-700 dark:bg-red-950/60 dark:text-red-300',
  neutral: 'bg-slate-100 text-slate-700 dark:bg-slate-800 dark:text-slate-200',
};

export function StatCard({ label, value, subtitle, icon, accent = 'primary', onClick }: StatCardProps) {
  const Tag = onClick ? 'button' : 'div';
  return (
    <Tag
      type={onClick ? 'button' : undefined}
      onClick={onClick}
      className={`ds-card p-4 text-left w-full flex items-start justify-between gap-3 ${
        onClick ? 'hover:border-primary/60 hover:shadow-md transition cursor-pointer' : ''
      }`}
    >
      <div className="min-w-0">
        <p className="text-xs font-medium uppercase tracking-wide text-muted truncate">{label}</p>
        <p className="mt-1.5 text-xl sm:text-2xl font-bold text-slate-900 dark:text-white truncate">
          {value}
        </p>
        {subtitle && <p className="mt-1 text-xs text-muted truncate">{subtitle}</p>}
      </div>
      <div className={`shrink-0 h-10 w-10 rounded-xl flex items-center justify-center ${ACCENT_MAP[accent]}`}>
        {icon}
      </div>
    </Tag>
  );
}

export function EmptyState({
  title,
  description,
  icon,
  action,
}: {
  title: string;
  description?: string;
  icon?: React.ReactNode;
  action?: React.ReactNode;
}) {
  return (
    <div className="flex flex-col items-center justify-center text-center py-10 px-4 rounded-xl border border-dashed border-slate-300 dark:border-slate-700">
      {icon && <div className="mb-3 text-slate-400 dark:text-slate-500">{icon}</div>}
      <p className="text-sm font-semibold text-slate-800 dark:text-slate-100">{title}</p>
      {description && <p className="mt-1 text-xs text-muted max-w-md">{description}</p>}
      {action && <div className="mt-4">{action}</div>}
    </div>
  );
}

export interface ToastMessage {
  id: number;
  kind: 'success' | 'error' | 'info';
  text: string;
}

export function ToastBanner({
  toast,
  onDismiss,
}: {
  toast: ToastMessage | null;
  onDismiss: () => void;
}) {
  if (!toast) return null;
  const styles =
    toast.kind === 'success'
      ? 'bg-emerald-50 border-emerald-200 text-emerald-900 dark:bg-emerald-950/90 dark:border-emerald-800 dark:text-emerald-100'
      : toast.kind === 'error'
        ? 'bg-red-50 border-red-200 text-red-900 dark:bg-red-950/90 dark:border-red-800 dark:text-red-100'
        : 'bg-blue-50 border-blue-200 text-blue-900 dark:bg-blue-950/90 dark:border-blue-800 dark:text-blue-100';
  const Icon = toast.kind === 'success' ? CheckCircle2 : toast.kind === 'error' ? AlertCircle : Info;
  return (
    <div className="fixed bottom-4 right-4 z-50 max-w-md w-[calc(100vw-2rem)] no-print" role="status">
      <div className={`flex items-start gap-2.5 p-3.5 rounded-xl border shadow-lg ${styles}`}>
        <Icon className="h-5 w-5 shrink-0 mt-0.5" />
        <p className="text-sm font-medium flex-1">{toast.text}</p>
        <button
          type="button"
          onClick={onDismiss}
          aria-label="Dismiss notification"
          className="p-0.5 rounded hover:bg-black/5 dark:hover:bg-white/10"
        >
          <X className="h-4 w-4" />
        </button>
      </div>
    </div>
  );
}

export function ConfirmDialog({
  open,
  title,
  message,
  confirmLabel = 'Confirm',
  cancelLabel = 'Cancel',
  danger = false,
  onConfirm,
  onCancel,
}: {
  open: boolean;
  title: string;
  message: string;
  confirmLabel?: string;
  cancelLabel?: string;
  danger?: boolean;
  onConfirm: () => void;
  onCancel: () => void;
}) {
  const titleId = React.useId();
  if (!open) return null;
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 backdrop-blur-xs p-4">
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        className="ds-card w-full max-w-md p-6 shadow-xl"
      >
        <h3 id={titleId} className="text-lg font-bold text-slate-900 dark:text-white">{title}</h3>
        <p className="mt-2 text-sm text-muted">{message}</p>
        <div className="mt-6 flex items-center justify-end gap-2">
          <button type="button" onClick={onCancel} className="ds-btn-secondary">
            {cancelLabel}
          </button>
          <button
            type="button"
            onClick={onConfirm}
            className={`inline-flex items-center justify-center gap-2 rounded-lg px-4 py-2.5 text-sm font-semibold text-white transition cursor-pointer ${
              danger ? 'bg-red-600 hover:bg-red-700' : 'bg-primary hover:bg-primary-dark'
            }`}
          >
            {confirmLabel}
          </button>
        </div>
      </div>
    </div>
  );
}

export function Badge({
  children,
  tone = 'neutral',
}: {
  children: React.ReactNode;
  tone?: 'neutral' | 'success' | 'warning' | 'danger' | 'info' | 'cow' | 'buffalo';
}) {
  const cls =
    tone === 'success' || tone === 'cow'
      ? 'bg-emerald-100 text-emerald-800 dark:bg-emerald-950/70 dark:text-emerald-300'
      : tone === 'warning'
        ? 'bg-amber-100 text-amber-800 dark:bg-amber-950/70 dark:text-amber-300'
        : tone === 'danger'
          ? 'bg-red-100 text-red-800 dark:bg-red-950/70 dark:text-red-300'
          : tone === 'info' || tone === 'buffalo'
            ? 'bg-blue-100 text-blue-800 dark:bg-blue-950/70 dark:text-blue-300'
            : 'bg-slate-100 text-slate-700 dark:bg-slate-800 dark:text-slate-300';
  return (
    <span className={`inline-flex items-center rounded-full px-2.5 py-0.5 text-xs font-semibold ${cls}`}>
      {children}
    </span>
  );
}

export function Modal({
  open,
  title,
  onClose,
  children,
  wide = false,
}: {
  open: boolean;
  title: string;
  onClose: () => void;
  children: React.ReactNode;
  wide?: boolean;
}) {
  const titleId = React.useId();
  if (!open) return null;
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 backdrop-blur-xs p-3 sm:p-4">
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        className={`ds-card w-full ${wide ? 'max-w-3xl' : 'max-w-lg'} max-h-[90vh] flex flex-col shadow-2xl`}
      >
        <div className="flex items-center justify-between px-5 py-4 border-b border-slate-200 dark:border-slate-700">
          <h3 id={titleId} className="text-base sm:text-lg font-bold text-slate-900 dark:text-white">{title}</h3>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close"
            className="p-1.5 rounded-lg text-slate-500 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
          >
            <X className="h-5 w-5" />
          </button>
        </div>
        <div className="overflow-y-auto p-5">{children}</div>
      </div>
    </div>
  );
}
