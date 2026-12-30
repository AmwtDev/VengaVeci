import { useEffect } from 'react';
import { CatalogPage } from '../features/catalog/ui/CatalogPage.tsx';
import { DashboardPage } from '../features/dashboard/ui/DashboardPage.tsx';
import { StockPage } from '../features/inventory/ui/StockPage.tsx';
import { PosPage } from '../features/pos/ui/PosPage.tsx';
import { SalesHistoryPage } from '../features/pos/ui/SalesHistoryPage.tsx';
import { LandingPage } from '../features/public/ui/LandingPage.tsx';
import { StorePage } from '../features/store/ui/StorePage.tsx';
import { ExpensesPage } from '../features/waste/ui/ExpensesPage.tsx';
import { WastePage } from '../features/waste/ui/WastePage.tsx';
import { Skeleton } from '../shared/ui/Skeleton.tsx';
import { ToastProvider } from '../shared/ui/Toast.tsx';
import { AppShell, Awning } from './AppShell.tsx';
import { homeFor, itemsFor } from './navigation.ts';
import { navigate, usePath } from './router.ts';
import { useSession, type Role, type UserSession } from './session.ts';

export function App() {
  const { state, logout } = useSession();
  const path = usePath();
  const params = new URLSearchParams(window.location.search);
  const loginError = params.has('loginError');

  useEffect(() => {
    if (params.has('flow') || loginError) window.history.replaceState({}, '', window.location.pathname);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  if (state.status === 'loading') return <BootSkeleton />;
  if (state.status === 'anonymous') return <LandingPage bffDown={state.bffDown} loginError={loginError} />;
  if (state.role === 'CUSTOMER' || state.role === 'ADMIN_SAAS') {
    return <LandingPage bffDown={false} loginError={false} signedInAs={{ name: state.user.givenName || state.user.username, role: state.role }} onLogout={() => void logout()} />;
  }
  return <ToastProvider>
    <AppShell user={state.user} role={state.role} path={path} onLogout={() => void logout()}>
      <ShopRoutes path={path} role={state.role} user={state.user} />
    </AppShell>
  </ToastProvider>;
}

function ShopRoutes({ path, role, user }: { path: string; role: Role; user: UserSession }) {
  const allowed = itemsFor(role).some((item) => item.path === path);
  useEffect(() => { if (!allowed) navigate(homeFor(role)); }, [allowed, role]);
  if (!allowed) return null;
  const owner = role === 'OWNER';
  switch (path) {
    case '/': return <DashboardPage name={user.givenName || user.username} />;
    case '/caja': return <PosPage canManageCatalog={owner} />;
    case '/ventas': return <SalesHistoryPage />;
    case '/catalogo': return <CatalogPage />;
    case '/bodega': return <StockPage isOwner={owner} />;
    case '/mermas': return <WastePage />;
    case '/gastos': return <ExpensesPage />;
    case '/mi-tienda': return <StorePage user={user} />;
    default: return null;
  }
}

function BootSkeleton() {
  return <div className="boot" role="status" aria-label="Cargando VengaVeci">
    <Awning />
    <div className="boot-inner">
      <Skeleton width={160} height={32} radius={10} />
      <Skeleton width="55%" height={40} radius={10} />
      <div className="metric-grid">{[0, 1, 2].map((index) => <Skeleton key={index} height={120} radius={18} />)}</div>
    </div>
  </div>;
}
