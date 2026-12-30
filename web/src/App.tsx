import { useCallback, useEffect, useState } from 'react';
import { onAuthStateChanged, signOut } from 'firebase/auth';
import { Loader2 } from 'lucide-react';
import type { AppLanguage, AuthSessionState, ThemeMode } from './types';
import { getFirebaseBundle } from './lib/firebase';
import { evaluateCustomerPortalAccess } from './lib/authPolicy';
import {
  fetchCustomerPortal,
  fetchHelplineNumber,
  getSavedOwnerSessionId,
  heartbeatOwnerSession,
  signOutWeb,
  verifyCurrentAdmin,
  verifyCurrentOwner,
  verifyCurrentOwnerSession,
} from './services/authService';
import { LoginView } from './components/LoginView';
import { ToastBanner, type ToastMessage } from './components/UiKit';
import { AdminPortal } from './pages/AdminPortal';
import { CustomerPortal } from './pages/CustomerPortal';
import { OwnerPortal } from './pages/owner/OwnerPortal';

const LANG_KEY = 'dairysphere_web_lang';
const THEME_KEY = 'dairysphere_web_theme';
const CUSTOMER_DAIRY_KEY = 'dairysphere_web_customer_dairy_id';

function readPref<T extends string>(key: string, allowed: readonly T[], fallback: T): T {
  try {
    const val = window.localStorage.getItem(key) as T | null;
    return val && allowed.includes(val) ? val : fallback;
  } catch {
    return fallback;
  }
}

export default function App() {
  const [lang, setLang] = useState<AppLanguage>(() => readPref(LANG_KEY, ['en', 'mr'] as const, 'en'));
  const [theme, setTheme] = useState<ThemeMode>(() => readPref(THEME_KEY, ['light', 'dark'] as const, 'light'));
  const [booting, setBooting] = useState(true);
  const [configMissing, setConfigMissing] = useState(false);
  const [configError, setConfigError] = useState<string | null>(null);
  const [session, setSession] = useState<AuthSessionState | null>(null);
  const [customerDairyId, setCustomerDairyId] = useState<string>(() => {
    try {
      return window.sessionStorage.getItem(CUSTOMER_DAIRY_KEY) || '';
    } catch {
      return '';
    }
  });
  const [helpline, setHelpline] = useState<string | null>(null);
  const [toast, setToast] = useState<ToastMessage | null>(null);

  const showToast = useCallback((next: Omit<ToastMessage, 'id'>) => {
    setToast({ ...next, id: Date.now() });
  }, []);

  useEffect(() => {
    if (!toast) return;
    const timer = window.setTimeout(() => setToast(null), 5000);
    return () => window.clearTimeout(timer);
  }, [toast]);

  useEffect(() => {
    document.documentElement.classList.toggle('dark', theme === 'dark');
    try {
      window.localStorage.setItem(THEME_KEY, theme);
    } catch {
      // ignore storage failures
    }
  }, [theme]);

  useEffect(() => {
    try {
      window.localStorage.setItem(LANG_KEY, lang);
    } catch {
      // ignore storage failures
    }
  }, [lang]);

  useEffect(() => {
    let unsub: (() => void) | null = null;
    let active = true;

    (async () => {
      try {
        const bundle = await getFirebaseBundle();
        if (!active) return;

        fetchHelplineNumber()
          .then((num) => {
            if (active) setHelpline(num);
          })
          .catch(() => {
            // non-fatal
          });

        unsub = onAuthStateChanged(bundle.auth, async (user) => {
          if (!active) return;
          if (!user) {
            setSession(null);
            setBooting(false);
            return;
          }
          try {
            // Strict fail-closed verification matching Android roles
            const admin = await verifyCurrentAdmin(user);
            if (admin) {
              if (active) {
                setSession({ role: 'ADMIN', admin });
                setBooting(false);
              }
              return;
            }
            const owner = await verifyCurrentOwner(user);
            if (owner) {
              const savedSess = getSavedOwnerSessionId() || undefined;
              if (savedSess) {
                const sessCheck = await verifyCurrentOwnerSession(owner, savedSess);
                if (!sessCheck.active) {
                  await signOutWeb(null);
                  if (active) {
                    setSession(null);
                    setBooting(false);
                    showToast({ kind: 'error', text: sessCheck.reason });
                  }
                  return;
                }
                heartbeatOwnerSession(owner.tenantDairyId, savedSess).catch(() => {
                  // ignore non-critical heartbeat failure
                });
              }
              if (active) {
                setSession({ role: 'OWNER', owner, ownerSessionId: savedSess });
                setBooting(false);
              }
              return;
            }
            // Existing customer session requires stored dairyId AND live server-side membership verification
            const storedDairyId = (() => {
              try {
                return window.sessionStorage.getItem(CUSTOMER_DAIRY_KEY) || '';
              } catch {
                return '';
              }
            })();
            if (storedDairyId) {
              const portal = await fetchCustomerPortal(storedDairyId, user.uid);
              const allowed = evaluateCustomerPortalAccess(
                Boolean(portal),
                portal as unknown as Record<string, unknown> | null,
                storedDairyId,
                user.uid
              );
              if (allowed && portal) {
                if (active) {
                  setCustomerDairyId(storedDairyId);
                  setSession({
                    role: 'CUSTOMER',
                    customerUid: user.uid,
                    customerEmail: user.email || '',
                  });
                  setBooting(false);
                }
                return;
              }
              // Membership revoked or missing: clear stale dairy key and sign out cleanly
              try {
                window.sessionStorage.removeItem(CUSTOMER_DAIRY_KEY);
              } catch {
                // ignore
              }
              await signOut(bundle.auth);
              if (active) {
                setCustomerDairyId('');
                setSession(null);
                setBooting(false);
                showToast({
                  kind: 'error',
                  text: 'Customer portal access could not be verified for this Dairy ID. Please sign in again.',
                });
              }
              return;
            }
            // Unmapped user with no stored Customer dairyId: sign out cleanly to prevent dangling auth session.
            await signOut(bundle.auth);
            if (active) {
              setCustomerDairyId('');
              setSession(null);
              setBooting(false);
            }
          } catch {
            if (active) {
              setSession(null);
              setBooting(false);
            }
          }
        });
      } catch (err) {
        if (!active) return;
        const msg = err instanceof Error ? err.message : '';
        if (
          msg === 'FIREBASE_CONFIG_MISSING' ||
          msg.startsWith('FIREBASE_CONFIG_MISSING:') ||
          msg.startsWith('FIREBASE_CONFIG_INVALID:') ||
          msg.startsWith('FIREBASE_STAGING_PRODUCTION_BLOCKED:') ||
          msg.startsWith('FIREBASE_STORAGE_DISABLED_IN_STAGING:')
        ) {
          setConfigMissing(true);
          setConfigError(msg === 'FIREBASE_CONFIG_MISSING' ? null : msg);
        } else {
          showToast({ kind: 'error', text: msg || 'Failed to initialize Firebase Web SDK.' });
        }
        setBooting(false);
      }
    })();

    return () => {
      active = false;
      if (unsub) unsub();
    };
  }, [showToast]);

  const handleAuthenticated = useCallback((nextSession: AuthSessionState, dairyId?: string) => {
    if (nextSession.role === 'CUSTOMER' && dairyId) {
      setCustomerDairyId(dairyId);
      try {
        window.sessionStorage.setItem(CUSTOMER_DAIRY_KEY, dairyId);
      } catch {
        // ignore
      }
    }
    setSession(nextSession);
  }, []);

  const handleLogout = useCallback(async () => {
    try {
      await signOutWeb(session);
      try {
        window.sessionStorage.removeItem(CUSTOMER_DAIRY_KEY);
      } catch {
        // ignore
      }
      setSession(null);
      setCustomerDairyId('');
      showToast({ kind: 'info', text: lang === 'mr' ? 'तुम्ही सुरक्षितपणे लॉगआऊट झाले आहात.' : 'Signed out safely.' });
    } catch (err) {
      showToast({ kind: 'error', text: err instanceof Error ? err.message : 'Logout failed.' });
    }
  }, [session, showToast, lang]);

  const handleForceSignOut = useCallback(
    async (reason: string) => {
      try {
        await signOutWeb(null);
      } catch {
        // always clear client state even if network sign-out fails
      }
      try {
        window.sessionStorage.removeItem(CUSTOMER_DAIRY_KEY);
      } catch {
        // ignore
      }
      setSession(null);
      setCustomerDairyId('');
      showToast({ kind: 'error', text: reason });
    },
    [showToast]
  );

  const toggleLang = useCallback(() => setLang((l) => (l === 'en' ? 'mr' : 'en')), []);
  const toggleTheme = useCallback(() => setTheme((th) => (th === 'light' ? 'dark' : 'light')), []);

  if (booting) {
    return (
      <div className="min-h-screen flex flex-col items-center justify-center bg-surface-muted gap-3">
        <img src="/logo.png" alt="DairySphere" className="h-14 w-14 rounded-2xl object-cover shadow-md" />
        <div className="flex items-center gap-2 text-sm text-muted">
          <Loader2 className="h-4 w-4 animate-spin text-primary" />
          <span>Starting DairySphere Web...</span>
        </div>
      </div>
    );
  }

  return (
    <>
      {!session ? (
        <LoginView
          lang={lang}
          onToggleLang={toggleLang}
          theme={theme}
          onToggleTheme={toggleTheme}
          configMissing={configMissing}
          configError={configError}
          helpline={helpline}
          onAuthenticated={handleAuthenticated}
        />
      ) : session.role === 'ADMIN' && session.admin ? (
        <AdminPortal
          admin={session.admin}
          lang={lang}
          onToggleLang={toggleLang}
          theme={theme}
          onToggleTheme={toggleTheme}
          helpline={helpline}
          onHelplineUpdated={setHelpline}
          onLogout={handleLogout}
          onToast={showToast}
        />
      ) : session.role === 'OWNER' && session.owner ? (
        <OwnerPortal
          owner={session.owner}
          currentSessionId={session.ownerSessionId}
          lang={lang}
          onToggleLang={toggleLang}
          theme={theme}
          onToggleTheme={toggleTheme}
          helpline={helpline}
          onLogout={handleLogout}
          onForceSignOut={handleForceSignOut}
          onToast={showToast}
        />
      ) : session.role === 'CUSTOMER' && session.customerUid && customerDairyId ? (
        <CustomerPortal
          customerUid={session.customerUid}
          customerEmail={session.customerEmail || ''}
          dairyId={customerDairyId}
          lang={lang}
          onToggleLang={toggleLang}
          theme={theme}
          onToggleTheme={toggleTheme}
          helpline={helpline}
          onLogout={handleLogout}
          onForceSignOut={handleForceSignOut}
          onToast={showToast}
        />
      ) : (
        <LoginView
          lang={lang}
          onToggleLang={toggleLang}
          theme={theme}
          onToggleTheme={toggleTheme}
          configMissing={configMissing}
          configError={configError}
          helpline={helpline}
          onAuthenticated={handleAuthenticated}
        />
      )}

      <ToastBanner toast={toast} onDismiss={() => setToast(null)} />
    </>
  );
}
