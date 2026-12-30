import React, { useState } from 'react';
import {
  AlertTriangle,
  Eye,
  EyeOff,
  Info,
  Languages,
  Loader2,
  Moon,
  Phone,
  ShieldCheck,
  Store,
  Sun,
  UserCircle2,
} from 'lucide-react';
import type { AppLanguage, AuthSessionState, SessionRole, ThemeMode } from '../types';
import { t } from '../lib/i18n';
import { signInAdmin, signInCustomer, signInOwner } from '../services/authService';

interface LoginViewProps {
  lang: AppLanguage;
  onToggleLang: () => void;
  theme: ThemeMode;
  onToggleTheme: () => void;
  configMissing: boolean;
  configError?: string | null;
  helpline?: string | null;
  onAuthenticated: (session: AuthSessionState, customerDairyId?: string) => void;
}

export function LoginView({
  lang,
  onToggleLang,
  theme,
  onToggleTheme,
  configMissing,
  configError,
  helpline,
  onAuthenticated,
}: LoginViewProps) {
  const copy = t(lang);
  const [role, setRole] = useState<SessionRole>('OWNER');
  const [identifier, setIdentifier] = useState('');
  const [dairyId, setDairyId] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      if (role === 'OWNER') {
        const session = await signInOwner(identifier, password);
        onAuthenticated(session);
      } else if (role === 'ADMIN') {
        const session = await signInAdmin(identifier, password);
        onAuthenticated(session);
      } else {
        const session = await signInCustomer(identifier, password, dairyId);
        onAuthenticated(session, dairyId.trim());
      }
    } catch (err) {
      const message =
        err instanceof Error
          ? err.message
          : lang === 'mr'
            ? 'लॉगिन अयशस्वी झाले. कृपया माहिती तपासा.'
            : 'Sign-in failed. Please verify your credentials.';
      setError(
        message === 'FIREBASE_CONFIG_MISSING' || message.startsWith('FIREBASE_CONFIG_MISSING:')
          ? 'Firebase staging configuration is incomplete. Add the VITE_FIREBASE_* values for dairysphere-staging in web/.env.local (with VITE_FIRESTORE_DATABASE_ID=(default) and VITE_FIREBASE_STORAGE_ENABLED=false).'
          : message
      );
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="min-h-screen flex flex-col bg-surface-muted">
      <div className="flex items-center justify-between px-4 sm:px-8 py-4">
        <div className="flex items-center gap-2.5">
          <img
            src="/logo.png"
            alt="DairySphere Logo"
            className="h-9 w-9 rounded-xl object-cover border border-slate-200 dark:border-slate-700"
          />
          <span className="font-bold text-primary-dark dark:text-primary-light">
            DairySphere Web
          </span>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={onToggleLang}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 bg-surface text-xs font-semibold cursor-pointer"
          >
            <Languages className="h-4 w-4 text-primary" />
            <span>{lang === 'mr' ? 'EN' : 'मराठी'}</span>
          </button>
          <button
            type="button"
            onClick={onToggleTheme}
            className="p-2 rounded-lg border border-slate-200 dark:border-slate-700 bg-surface cursor-pointer"
            aria-label="Toggle theme"
          >
            {theme === 'dark' ? <Sun className="h-4 w-4 text-amber-400" /> : <Moon className="h-4 w-4" />}
          </button>
        </div>
      </div>

      <div className="flex-1 flex items-center justify-center p-4 sm:p-6">
        <div className="w-full max-w-5xl grid grid-cols-1 lg:grid-cols-12 gap-6 items-stretch">
          {/* Brand showcase column */}
          <div className="lg:col-span-5 rounded-3xl p-7 sm:p-9 text-white bg-gradient-to-br from-primary-dark via-primary to-emerald-600 shadow-xl flex flex-col justify-between">
            <div>
              <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-white/15 text-xs font-semibold">
                <span>Spark Free Cloud Edition</span>
              </div>
              <h1 className="mt-5 text-2xl sm:text-3xl font-extrabold leading-tight">
                {copy.appName}
              </h1>
              <p className="mt-2.5 text-sm text-emerald-50/90 leading-relaxed">{copy.tagline}</p>

              <ul className="mt-8 space-y-3 text-sm text-emerald-50">
                <li className="flex items-start gap-2.5">
                  <Store className="h-4 w-4 shrink-0 mt-0.5" />
                  <span>
                    {lang === 'mr'
                      ? 'डेअरी मालक: दूध संकलन, दरपत्रक, बिल, पशुखाद्य आणि रिअल-टाइम सिंक.'
                      : 'Dairy Owners: Collection, Rate Charts, 10-Day Bills, Feed & live cloud sync.'}
                  </span>
                </li>
                <li className="flex items-start gap-2.5">
                  <ShieldCheck className="h-4 w-4 shrink-0 mt-0.5" />
                  <span>
                    {lang === 'mr'
                      ? 'ग्लोबल अॅडमिन: मालक नोंदणी, खाते नियंत्रण, सत्रे आणि हेल्पलाईन.'
                      : 'Global Admin: Owner provisioning, account status, sessions & helpline.'}
                  </span>
                </li>
                <li className="flex items-start gap-2.5">
                  <UserCircle2 className="h-4 w-4 shrink-0 mt-0.5" />
                  <span>
                    {lang === 'mr'
                      ? 'ग्राहक: क्लाउड स्लिप्स, थकबाकी आणि एकूण दूध सारांश.'
                      : 'Customers: Cloud slips, outstanding balance & milk summary.'}
                  </span>
                </li>
              </ul>
            </div>

            {helpline && (
              <div className="mt-8 pt-5 border-t border-white/20 flex items-center gap-2 text-sm font-semibold">
                <Phone className="h-4 w-4" />
                <span>Support Helpline: {helpline}</span>
              </div>
            )}
          </div>

          {/* Login form column */}
          <div className="lg:col-span-7 ds-card p-6 sm:p-8 shadow-xl flex flex-col justify-center">
            <h2 className="text-xl sm:text-2xl font-bold text-slate-900 dark:text-white">
              {copy.loginTitle}
            </h2>
            <p className="mt-1 text-xs sm:text-sm text-muted">
              {lang === 'mr'
                ? 'तुमचा विभाग निवडा आणि सुरक्षित Firebase खात्याने लॉगिन करा.'
                : 'Select your role and sign in with your existing Firebase account.'}
            </p>

            {configMissing && (
              <div className="mt-4 p-3.5 rounded-xl border border-amber-300 bg-amber-50 dark:bg-amber-950/40 dark:border-amber-800 text-amber-900 dark:text-amber-100 text-xs flex gap-2.5">
                <AlertTriangle className="h-5 w-5 shrink-0 text-amber-600" />
                <div className="space-y-1">
                  <p className="font-bold">Firebase Staging Configuration Required</p>
                  <p>
                    Copy <code className="font-mono">web/.env.example</code> to{' '}
                    <code className="font-mono">web/.env.local</code> and fill the Web App values
                    for staging project <code className="font-mono">dairysphere-staging</code>{' '}
                    (Firestore database <code className="font-mono">(default)</code> in{' '}
                    <code className="font-mono">asia-south1</code>; Firebase Storage disabled on Spark).
                  </p>
                  {configError && (
                    <p className="font-mono text-[11px] break-words opacity-90">{configError}</p>
                  )}
                </div>
              </div>
            )}

            {/* Role selector tabs */}
            <div className="mt-5 grid grid-cols-3 gap-2 p-1 rounded-xl bg-slate-100 dark:bg-slate-800/80">
              {(
                [
                  { id: 'OWNER', label: copy.roleOwner, icon: Store },
                  { id: 'ADMIN', label: copy.roleAdmin, icon: ShieldCheck },
                  { id: 'CUSTOMER', label: copy.roleCustomer, icon: UserCircle2 },
                ] as const
              ).map((tab) => {
                const Icon = tab.icon;
                const active = role === tab.id;
                return (
                  <button
                    key={tab.id}
                    type="button"
                    onClick={() => {
                      setRole(tab.id);
                      setError(null);
                      setPassword('');
                    }}
                    className={`flex flex-col sm:flex-row items-center justify-center gap-1.5 py-2.5 px-2 rounded-lg text-xs sm:text-sm font-semibold transition cursor-pointer ${
                      active
                        ? 'bg-surface text-primary-dark dark:text-primary-light shadow-sm'
                        : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-white'
                    }`}
                  >
                    <Icon className="h-4 w-4 shrink-0" />
                    <span className="truncate">{tab.label}</span>
                  </button>
                );
              })}
            </div>

            {role === 'CUSTOMER' && (
              <div className="mt-4 p-3 rounded-xl border border-blue-200 bg-blue-50 dark:bg-blue-950/40 dark:border-blue-800 text-blue-900 dark:text-blue-100 text-xs flex gap-2">
                <Info className="h-4 w-4 shrink-0 mt-0.5" />
                <p>
                  {lang === 'mr'
                    ? 'टीप: सार्वजनिक ग्राहक नोंदणी उपलब्ध नाही. Android मधील Room-only ग्राहक लॉगिन व पासवर्ड बदललेले नाहीत. फक्त डेअरी मालकाने सत्यापित Firebase Auth खात्याशी जोडलेले ग्राहक येथे लॉगिन करू शकतात.'
                    : 'Note: Public Customer self-registration is disabled. Existing Android Room-only logins and passwords remain unchanged. Only customers verified and linked to a Firebase Auth account by their Dairy Owner can sign in here.'}
                </p>
              </div>
            )}

            <form onSubmit={handleSubmit} className="mt-5 space-y-4">
              {role === 'CUSTOMER' && (
                <div>
                  <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1.5">
                    Dairy ID
                  </label>
                  <input
                    type="text"
                    required
                    value={dairyId}
                    onChange={(e) => setDairyId(e.target.value)}
                    placeholder="e.g. dairy_own001_..."
                    className="ds-input"
                  />
                </div>
              )}

              <div>
                <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1.5">
                  {role === 'OWNER'
                    ? lang === 'mr'
                      ? 'मालक कोड किंवा १० अंकी मोबाईल नंबर'
                      : 'Owner Code or 10-digit Mobile Number'
                    : role === 'ADMIN'
                      ? 'Admin Email'
                      : 'Customer Email'}
                </label>
                <input
                  type={role === 'OWNER' ? 'text' : 'email'}
                  required
                  autoComplete={role === 'OWNER' ? 'username' : 'email'}
                  value={identifier}
                  onChange={(e) => setIdentifier(e.target.value)}
                  placeholder={
                    role === 'OWNER'
                      ? 'OWN-001 or 98XXXXXXXX'
                      : role === 'ADMIN'
                        ? 'admin@example.com'
                        : 'customer@example.com'
                  }
                  className="ds-input"
                />
              </div>

              <div>
                <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1.5">
                  {lang === 'mr' ? 'पासवर्ड' : 'Password'}
                </label>
                <div className="relative">
                  <input
                    type={showPassword ? 'text' : 'password'}
                    required
                    autoComplete="current-password"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="••••••••"
                    className="ds-input pr-11"
                  />
                  <button
                    type="button"
                    onClick={() => setShowPassword((v) => !v)}
                    aria-label={showPassword ? 'Hide password' : 'Show password'}
                    className="absolute right-2.5 top-1/2 -translate-y-1/2 p-1.5 text-slate-500 hover:text-slate-700 dark:hover:text-slate-200 cursor-pointer"
                  >
                    {showPassword ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
                  </button>
                </div>
              </div>

              {error && (
                <div className="p-3 rounded-xl bg-red-50 border border-red-200 text-red-800 dark:bg-red-950/50 dark:border-red-800 dark:text-red-200 text-xs font-medium">
                  {error}
                </div>
              )}

              <button
                type="submit"
                disabled={submitting || configMissing}
                className="ds-btn-primary w-full py-3"
              >
                {submitting && <Loader2 className="h-4 w-4 animate-spin" />}
                <span>
                  {submitting
                    ? copy.loading
                    : lang === 'mr'
                      ? 'लॉगिन करा आणि पुढे जा'
                      : 'Sign In & Continue'}
                </span>
              </button>
            </form>
          </div>
        </div>
      </div>
    </div>
  );
}
