import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { createRoot } from 'react-dom/client';
import '../styles.css';

type Role = 'CUSTOMER' | 'OWNER' | 'CASHIER' | 'ADMIN_SAAS';
type UserSession = {
  username: string;
  email: string | null;
  givenName?: string | null;
  familyName?: string | null;
  tenantId: string | null;
  roles: string[];
};
type Identity = { sub: string; tenant_id: string; roles: string[]; membership: { role: string; status: string } };
type Store = {
  id: string;
  commercialName: string;
  city: string;
  neighborhood: string;
  pickupEnabled: boolean;
  status: 'DRAFT' | 'ACTIVE' | string;
};
type ApiError = Error & { status?: number; code?: string };

async function requestJson<T>(path: string, options: RequestInit = {}): Promise<T> {
  const response = await fetch(path, {
    credentials: 'same-origin',
    headers: { accept: 'application/json', ...(options.body ? { 'content-type': 'application/json' } : {}), ...options.headers },
    ...options,
  });
  const text = await response.text();
  let data: Record<string, unknown> = {};
  try { data = text ? JSON.parse(text) as Record<string, unknown> : {}; } catch { /* handled by status */ }
  if (!response.ok) {
    const error = new Error(String(data.message || data.detail || `La API respondió ${response.status}.`)) as ApiError;
    error.status = response.status;
    error.code = typeof data.code === 'string' ? data.code : undefined;
    throw error;
  }
  return data as T;
}

const demoBusinesses = [
  { name: 'La Esquina de Ana', neighborhood: 'La Floresta', offer: '2 jugos por $1.50', tag: 'OFERTA DE HOY' },
  { name: 'Panadería San José', neighborhood: 'Centro Norte', offer: 'Pan de yuca recién hecho', tag: 'A 4 MIN' },
  { name: 'Frutas Don Luis', neighborhood: 'La Mariscal', offer: '15% en frutas de temporada', tag: 'NUEVO' },
];
const demoProducts = [
  { name: 'Leche entera 1L', price: 1.1 }, { name: 'Pan de yuca (unidad)', price: 0.25 },
  { name: 'Huevos (cubeta x 12)', price: 2.4 }, { name: 'Arroz (libra)', price: 0.65 },
];

function readApplications(): Array<{ name: string; neighborhood: string; email: string; status: string }> {
  try { return JSON.parse(localStorage.getItem('vengaveci.ownerApplications') || '[]') as Array<{ name: string; neighborhood: string; email: string; status: string }>; }
  catch { return []; }
}

function App() {
  const [session, setSession] = useState<UserSession | null>(null);
  const [identity, setIdentity] = useState<Identity | null>(null);
  const [identityMessage, setIdentityMessage] = useState('Consultando Identity…');
  const [identityKind, setIdentityKind] = useState<'ok' | 'wait' | 'error'>('wait');
  const [store, setStore] = useState<Store | null>(null);
  const [storeMessage, setStoreMessage] = useState('Listo para conectar');
  const [storeKind, setStoreKind] = useState<'ok' | 'wait' | 'error'>('wait');
  const [health, setHealth] = useState({ identity: '…', stores: '…' });
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [demoRole, setDemoRole] = useState<Role | null>(null);
  const [signupPersona, setSignupPersona] = useState<'customer' | 'owner' | null>(() => {
    const params = new URLSearchParams(window.location.search);
    if (params.get('flow') === 'registration' && params.get('persona') === 'owner') return 'owner';
    return sessionStorage.getItem('vengaveci.signupPersona') === 'owner' ? 'owner' : null;
  });
  const [ownerForm, setOwnerForm] = useState({ name: '', city: '', neighborhood: '' });
  const [ownerSubmitted, setOwnerSubmitted] = useState(false);
  const [inviteEmail, setInviteEmail] = useState('');
  const [inviteLink, setInviteLink] = useState('');
  const [eventMessage, setEventMessage] = useState('');
  const [cartCount, setCartCount] = useState(0);
  const [mockSales, setMockSales] = useState(12);
  const [applications, setApplications] = useState(readApplications);
  const [newProduct, setNewProduct] = useState(false);
  const [storeForm, setStoreForm] = useState({ commercialName: '', city: '', neighborhood: '', pickupEnabled: true });

  const refreshHealth = useCallback(async () => {
    const check = async (service: 'identity' | 'stores') => {
      try {
        const result = await requestJson<{ status: string }>(`/api/${service}/actuator/health`);
        return result.status === 'UP' ? 'UP' : 'DOWN';
      } catch { return 'sin conexión'; }
    };
    const [identityStatus, storesStatus] = await Promise.all([check('identity'), check('stores')]);
    setHealth({ identity: identityStatus, stores: storesStatus });
  }, []);

  const refreshStore = useCallback(async (storeId: string) => {
    const current = await requestJson<Store>(`/api/stores/api/v1/stores/${encodeURIComponent(storeId)}`);
    setStore(current);
    setStoreForm({ commercialName: current.commercialName, city: current.city, neighborhood: current.neighborhood, pickupEnabled: current.pickupEnabled });
  }, []);

  useEffect(() => {
    void refreshHealth();
    const params = new URLSearchParams(window.location.search);
    const flow = params.get('flow');
    const persona = params.get('persona');
    if (flow === 'registration' && persona === 'customer') { setSignupPersona('customer'); sessionStorage.setItem('vengaveci.signupPersona', 'customer'); }
    if (flow === 'registration' && persona === 'owner') { setSignupPersona('owner'); sessionStorage.setItem('vengaveci.signupPersona', 'owner'); }
    if (flow) window.history.replaceState({}, '', window.location.pathname);
    const loginError = params.get('loginError');
    if (loginError) setError('No se pudo terminar el acceso con Keycloak. Verifica el correo y contraseña e inténtalo de nuevo.');

    void requestJson<{ authenticated: boolean; user: UserSession | null }>('/auth/session')
      .then(async (result) => {
        if (!result.authenticated || !result.user) return;
        setSession(result.user);
        if (result.user.email && readApplications().some((application) => application.email === result.user?.email && application.status === 'PENDING')) {
          setSignupPersona('owner');
          setOwnerSubmitted(true);
        }
        if (result.user.roles.includes('OWNER') && result.user.tenantId) {
          try {
            const current = await requestJson<Identity>('/api/identity/api/v1/auth/me');
            setIdentity(current);
            setIdentityMessage('Identidad y membresía validadas por Identity');
            setIdentityKind('ok');
          } catch (cause) {
            const apiError = cause as ApiError;
            setIdentityKind(apiError.status === 401 ? 'error' : 'wait');
            setIdentityMessage(apiError.status === 401 ? 'Token rechazado' : 'Membresía pendiente');
            setError(apiError.code === 'MEMBERSHIP_NOT_FOUND'
              ? 'El usuario está en Keycloak, pero Identity todavía no registra una membresía activa para este tenant.'
              : `Identity no pudo devolver la membresía: ${apiError.message}`);
          }
          const storedId = sessionStorage.getItem('vengaveci.storeId');
          if (storedId) {
            try { await refreshStore(storedId); }
            catch { sessionStorage.removeItem('vengaveci.storeId'); }
          }
        }
      })
      .catch(() => setError('El BFF local no responde. Inicia también npm run dev:bff --workspace apps/web.'));
  }, [refreshHealth, refreshStore]);

  async function saveStore(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setError('');
    try {
      const body = { ...storeForm, commercialName: storeForm.commercialName.trim(), city: storeForm.city.trim(), neighborhood: storeForm.neighborhood.trim(), openingHours: [{ dayOfWeek: 'MONDAY', opensAt: '09:00:00', closesAt: '18:00:00' }] };
      const path = store ? `/api/stores/api/v1/stores/${encodeURIComponent(store.id)}` : '/api/stores/api/v1/stores';
      const saved = await requestJson<Store>(path, { method: store ? 'PUT' : 'POST', body: JSON.stringify(body) });
      setStore(saved); sessionStorage.setItem('vengaveci.storeId', saved.id);
      setStoreMessage(`${saved.commercialName} · ${saved.status}`); setStoreKind(saved.status === 'ACTIVE' ? 'ok' : 'wait');
    } catch (cause) {
      const apiError = cause as ApiError;
      setError(apiError.status === 409 ? 'Ya existe una tienda para este tenant. La API actual todavía no permite descubrir su identificador.' : `No se pudo guardar en Stores: ${apiError.message}`);
      setStoreKind('error');
    } finally { setBusy(false); }
  }

  async function activateStore() {
    if (!store) return; setBusy(true); setError('');
    try {
      const active = await requestJson<Store>(`/api/stores/api/v1/stores/${encodeURIComponent(store.id)}/activate`, { method: 'POST' });
      setStore(active); setStoreMessage(`${active.commercialName} · ${active.status}`); setStoreKind('ok');
    } catch (cause) { setError(`No se pudo activar en Stores: ${(cause as Error).message}`); setStoreKind('error'); }
    finally { setBusy(false); }
  }

  async function sendMockEvent(payload: Record<string, unknown>) {
    try {
      const result = await requestJson<{ notificationSentToN8n: boolean }>('/auth/events', { method: 'POST', body: JSON.stringify(payload) });
      setEventMessage(result.notificationSentToN8n ? 'Notificación entregada a n8n.' : 'Evento guardado en esta vista demo; conecta n8n para recibir el correo.');
      return result.notificationSentToN8n;
    } catch (cause) { setEventMessage((cause as Error).message); return false; }
  }

  async function submitOwnerRequest(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setEventMessage('');
    const application = { name: ownerForm.name.trim(), city: ownerForm.city.trim(), neighborhood: ownerForm.neighborhood.trim(), email: session?.email || '', status: 'PENDING' };
    const next = [...readApplications(), application];
    localStorage.setItem('vengaveci.ownerApplications', JSON.stringify(next));
    setApplications(next); setOwnerSubmitted(true);
    if (session) await sendMockEvent({ event: 'owner.registration_request', storeName: application.name });
    else setEventMessage('Solicitud guardada solo en esta vista demo; inicia sesión para notificarla a n8n.');
    setBusy(false);
  }

  async function inviteEmployee(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setEventMessage('');
    const url = `${window.location.origin}/?invite=demo-${crypto.randomUUID()}`;
    setInviteLink(url);
    if (session?.roles.includes('OWNER')) await sendMockEvent({ event: 'employee.invitation', recipientEmail: inviteEmail.trim(), storeName: store?.commercialName || 'Tu tienda', invitationUrl: url });
    else setEventMessage('Enlace ficticio creado para la vista demo; se necesita una sesión OWNER real para notificar al empleado.');
    setBusy(false);
  }

  async function logout() {
    try {
      sessionStorage.removeItem('vengaveci.signupPersona');
      const result = await requestJson<{ logoutUrl: string }>('/auth/logout', { method: 'POST' });
      window.location.assign(result.logoutUrl);
    } catch (cause) { setError(`No se pudo cerrar sesión: ${(cause as Error).message}`); }
  }

  function approveDemoApplication(index: number) {
    const next = applications.map((application, itemIndex) => itemIndex === index ? { ...application, status: 'APROBADO · DEMO' } : application);
    setApplications(next); localStorage.setItem('vengaveci.ownerApplications', JSON.stringify(next));
  }

  const actualRole: Role = session?.roles.includes('ADMIN_SAAS') ? 'ADMIN_SAAS'
    : session?.roles.includes('OWNER') ? 'OWNER'
      : session?.roles.includes('CASHIER') ? 'CASHIER' : 'CUSTOMER';
  const activeRole = session && signupPersona === 'owner' && actualRole !== 'OWNER' ? 'OWNER' : session ? actualRole : demoRole;
  const realOwner = Boolean(session && actualRole === 'OWNER');
  const allUp = health.identity === 'UP' && health.stores === 'UP';
  const greeting = session?.givenName || session?.username || 'Veci';

  return <main className="shell">
    <header className="topbar">
      <a className="brand" href="/" aria-label="VengaVeci inicio"><span className="brand-mark">v</span><span>VengaVeci</span></a>
      <div className="session">
        <span className="session-label">{session?.username || (demoRole ? 'Vista de muestra' : 'Explora tu barrio')}</span>
        {session && <button className="button button-quiet" type="button" onClick={logout}>Salir</button>}
        {!session && demoRole && <button className="button button-quiet" type="button" onClick={() => setDemoRole(null)}>Inicio</button>}
      </div>
    </header>

    {!activeRole && <>
      <section className="hero">
        <p className="eyebrow">TIENDAS DE TU BARRIO, MÁS CERCA</p>
        <h1>Lo bueno del barrio,<br /><span>a un toque.</span></h1>
        <p className="hero-copy">Descubre tiendas, encuentra ofertas y apoya a los negocios que tienes cerca.</p>
        <div className="actions auth-actions">
          <a className="button button-primary" href="/auth/login">Iniciar sesión</a>
          <a className="button button-secondary" href="/auth/register?persona=customer">Crear cuenta de cliente</a>
          <a className="button button-outline" href="/auth/register?persona=owner">Registrar mi negocio</a>
        </div>
        <p className="hint">El acceso seguro usa Keycloak. Para registrar tu negocio se crea la cuenta y luego se envía una solicitud de alta a la plataforma.</p>
      </section>
      <section className="demo-picker">
        <div><p className="eyebrow">RECORRIDO DE DEMOSTRACIÓN</p><h2>Ver el esqueleto por tipo de usuario</h2><p>Estas vistas usan datos de muestra. No otorgan permisos ni modifican los microservicios.</p></div>
        <div className="role-options">
          <button onClick={() => setDemoRole('CUSTOMER')}>Cliente</button><button onClick={() => setDemoRole('OWNER')}>Propietario</button>
          <button onClick={() => setDemoRole('CASHIER')}>Empleado / POS</button><button onClick={() => setDemoRole('ADMIN_SAAS')}>Superadministrador</button>
        </div>
      </section>
    </>}

    {activeRole === 'CUSTOMER' && <section className="workspace">
      {demoRole && !session && <DemoBanner />}
      {signupPersona === 'customer' && session && <div className="notice success">Cuenta creada. Ya puedes explorar las ofertas de tu barrio.</div>}
      <div className="section-heading"><div><p className="eyebrow">HOLA, {greeting.toUpperCase()}</p><h2>Encuentra algo bueno cerca</h2></div><span className="role-chip">CLIENTE</span></div>
      <div className="market-tools"><input aria-label="Buscar por tienda o producto" placeholder="Buscar tiendas, productos o barrio…" /><button className="button button-primary" onClick={() => setCartCount((count) => count + 1)}>Mi pedido · {cartCount}</button></div>
      <div className="market-grid">{demoBusinesses.map((business) => <article className="card market-card" key={business.name}>
        <span className="market-art">⌂</span><p className="card-kicker">{business.tag}</p><h3>{business.name}</h3><p>{business.neighborhood} · abierto ahora</p><div className="offer-tag">{business.offer}</div><button className="button button-secondary" onClick={() => setCartCount((count) => count + 1)}>Ver tienda</button>
      </article>)}</div>
      {session && <ServiceStatus allUp={allUp} identity={health.identity} stores={health.stores} />}
    </section>}

    {activeRole === 'OWNER' && <section className="workspace">
      {demoRole && !session && <DemoBanner />}
      {signupPersona === 'owner' && !realOwner && !ownerSubmitted && <article className="card onboarding-card"><p className="eyebrow">ALTA DE NEGOCIO</p><h2>Cuéntanos de tu tienda</h2><p>Tu solicitud queda pendiente para revisión del superadministrador. La vista demo no asigna el rol OWNER ni crea un tenant en los servicios.</p>
        <form className="store-form" onSubmit={submitOwnerRequest}><label>Nombre comercial<input required maxLength={120} value={ownerForm.name} onChange={(e) => setOwnerForm({ ...ownerForm, name: e.target.value })} /></label><div className="form-row"><label>Ciudad<input required value={ownerForm.city} onChange={(e) => setOwnerForm({ ...ownerForm, city: e.target.value })} /></label><label>Barrio<input required value={ownerForm.neighborhood} onChange={(e) => setOwnerForm({ ...ownerForm, neighborhood: e.target.value })} /></label></div><button className="button button-primary" disabled={busy}>Enviar solicitud</button></form>{eventMessage && <p className="card-note">{eventMessage}</p>}
      </article>}
      {ownerSubmitted && <div className="notice success">Solicitud guardada para la demostración. Un superadministrador debe aprobarla y crear el tenant antes de habilitar el POS.</div>}
      <div className="section-heading"><div><p className="eyebrow">{realOwner ? 'PANEL DEL NEGOCIO' : 'VISTA DEL PROPIETARIO'}</p><h2>{realOwner ? `Hola, ${greeting}` : 'Administra tu tienda'}</h2></div><span className="role-chip">OWNER{!realOwner ? ' · DEMO' : ''}</span></div>
      <div className="overview-grid">
        <article className="card identity-card"><div className="card-heading"><span className="icon icon-person">◎</span><div><p className="card-kicker">IDENTITY &amp; TENANTS</p><h3>Tu identidad y negocio</h3></div></div>
          {realOwner ? <><StatusLine message={identityMessage} kind={identityKind} /><dl className="details"><dt>Usuario</dt><dd>{identity?.sub || session?.username}</dd><dt>Tenant</dt><dd>{identity?.tenant_id || session?.tenantId || 'Sin tenant'}</dd><dt>Rol</dt><dd>{identity?.membership?.role || 'OWNER'}</dd><dt>Membresía</dt><dd>{identity?.membership?.status || 'Por validar'}</dd></dl><p className="card-note">Identity verifica que el usuario pertenece al tenant del negocio.</p></>
            : <><StatusLine message="Datos de ejemplo · APIs protegidas" kind="wait"/><p className="card-note">En una cuenta real, Identity comprobará la membresía antes de permitir administrar el tenant.</p></>}
        </article>
        <article className="card store-card"><div className="card-heading"><span className="icon icon-store">⌂</span><div><p className="card-kicker">STORES &amp; CONFIGURATION</p><h3>Perfil de tienda</h3></div></div>
          {realOwner ? <><StatusLine message={store ? `${store.commercialName} · ${store.status}` : storeMessage} kind={storeKind}/><form className="store-form" onSubmit={saveStore}><label>Nombre comercial<input maxLength={120} placeholder="Ej. Tienda La Esquina" required value={storeForm.commercialName} onChange={(e) => setStoreForm({ ...storeForm, commercialName: e.target.value })}/></label><div className="form-row"><label>Ciudad<input maxLength={100} placeholder="Quito" required value={storeForm.city} onChange={(e) => setStoreForm({ ...storeForm, city: e.target.value })}/></label><label>Barrio<input maxLength={100} placeholder="La Floresta" required value={storeForm.neighborhood} onChange={(e) => setStoreForm({ ...storeForm, neighborhood: e.target.value })}/></label></div><label className="toggle-row"><span><strong>Pedidos para recoger</strong><small>Permite que tus clientes reserven y recojan en tienda.</small></span><input type="checkbox" checked={storeForm.pickupEnabled} onChange={(e) => setStoreForm({ ...storeForm, pickupEnabled: e.target.checked })}/></label><div className="actions"><button className="button button-primary" type="submit" disabled={busy}>{store ? 'Actualizar perfil' : 'Crear perfil de tienda'}</button>{store?.status === 'DRAFT' && <button className="button button-secondary" type="button" onClick={activateStore} disabled={busy}>Activar tienda</button>}</div></form></>
            : <div className="mock-row"><strong>{store?.commercialName || 'Tienda La Esquina'}</strong><span>Quito · La Floresta</span><button onClick={() => setNewProduct(true)}>+ Registrar producto</button>{newProduct && <div className="offer-tag">Producto demo agregado al catálogo</div>}</div>}
        </article>
      </div>
      <div className="feature-grid"><Metric title="Ventas de hoy" value="$ 86.40" detail="12 ventas · datos simulados"/><article className="card feature-card"><p className="card-kicker">CATÁLOGO Y OFERTAS</p><h3>Productos de tu tienda</h3><p>Leche · Pan de yuca · Huevos</p><button onClick={() => setNewProduct(true)}>Administrar catálogo demo</button></article><article className="card feature-card ai-card"><p className="card-kicker">ASISTENTE DE IA · MOCK</p><h3>Una sugerencia para hoy</h3><p>El arroz se vende más los fines de semana. Revisa existencias antes del viernes.</p></article></div>
      <article className="card invite-card"><div><p className="card-kicker">EQUIPO DEL NEGOCIO</p><h3>Invita a alguien al POS</h3><p>La invitación real deberá crear una membresía CASHIER asociada a este tenant. En esta vista el enlace es de demostración.</p></div><form className="inline-form" onSubmit={inviteEmployee}><input type="email" required placeholder="correo@ejemplo.com" value={inviteEmail} onChange={(e) => setInviteEmail(e.target.value)}/><button className="button button-primary" disabled={busy}>Crear invitación demo</button></form>{inviteLink && <p className="card-note invite-link">Enlace de muestra: <a href={inviteLink}>{inviteLink}</a></p>}{eventMessage && <p className="card-note">{eventMessage}</p>}</article>
      {error && <div className="notice" role="status">{error}</div>}
      {realOwner && <ServiceStatus allUp={allUp} identity={health.identity} stores={health.stores}/>}
    </section>}

    {activeRole === 'CASHIER' && <section className="workspace">
      {demoRole && !session && <DemoBanner/>}
      <div className="section-heading"><div><p className="eyebrow">PUNTO DE VENTA</p><h2>Venta rápida</h2></div><span className="role-chip">CAJERO</span></div>
      <div className="pos-layout"><article className="card"><p className="card-kicker">PRODUCTOS DE MUESTRA · {mockSales} VENTAS DEMO HOY</p>{demoProducts.map((item) => <div className="pos-product" key={item.name}><span>{item.name}</span><strong>${item.price.toFixed(2)}</strong><button onClick={() => setCartCount((count) => count + 1)}>Agregar</button></div>)}</article><article className="card pos-cart"><p className="card-kicker">CARRITO</p><h3>{cartCount} artículos</h3><p>Total de demostración: ${(cartCount * 1.1).toFixed(2)}</p><button className="button button-primary" onClick={() => { setMockSales((count) => count + 1); setCartCount(0); setEventMessage('Venta de muestra registrada en pantalla; el microservicio POS aún no existe.'); }}>Cobrar venta demo</button><p className="card-note">El registro real de ventas llegará con el servicio POS; este botón solo modifica la vista.</p>{eventMessage}</article></div>
    </section>}

    {activeRole === 'ADMIN_SAAS' && <section className="workspace">
      {demoRole && !session && <DemoBanner/>}
      <div className="section-heading"><div><p className="eyebrow">ADMINISTRACIÓN DE LA PLATAFORMA</p><h2>Tiendas registradas</h2></div><span className="role-chip">SUPERADMIN</span></div>
      <div className="feature-grid"><Metric title="Tiendas activas" value="24" detail="datos simulados"/><Metric title="Solicitudes nuevas" value={String(applications.filter((item) => item.status === 'PENDING').length)} detail="registro de propietarios"/><Metric title="Usuarios" value="138" detail="datos simulados"/></div>
      <article className="card admin-list"><p className="card-kicker">SOLICITUDES DE NEGOCIO</p>{applications.length === 0 ? <p>No hay solicitudes locales. Prueba “Registrar mi negocio” para crear una solicitud demo.</p> : applications.map((application, index) => <div className="admin-row" key={`${application.name}-${index}`}><div><strong>{application.name}</strong><span>{application.neighborhood} · {application.email}</span></div><span className="role-chip">{application.status}</span>{application.status === 'PENDING' && <button onClick={() => approveDemoApplication(index)}>Aprobar en demo</button>}</div>)}<p className="card-note">La aprobación real creará el tenant y la membresía OWNER en Identity; este panel todavía no ejecuta esa operación.</p></article>
    </section>}

    {!session && !demoRole && <ServiceStatus allUp={allUp} identity={health.identity} stores={health.stores}/>}
    {error && !session && <div className="notice" role="status">{error}</div>}
    <footer><span>VengaVeci · demo local</span><span>Un buen vecino siempre suma.</span></footer>
  </main>;
}

function DemoBanner() {
  return <div className="demo-banner"><strong>Modo muestra</strong><span>Información simulada; este selector no concede permisos ni llama a operaciones protegidas.</span></div>;
}
function Metric({ title, value, detail }: { title: string; value: string; detail: string }) {
  return <article className="card metric-card"><p className="card-kicker">{title.toUpperCase()}</p><strong>{value}</strong><span>{detail}</span></article>;
}
function ServiceStatus({ allUp, identity, stores }: { allUp: boolean; identity: string; stores: string }) {
  return <div className="connection-strip"><span className={`pulse ${allUp ? '' : 'pulse-down'}`}/><span>{allUp ? 'Microservicios locales disponibles mediante el BFF' : 'Uno o más microservicios no están disponibles'}</span><span className={`service-pill ${identity === 'UP' ? '' : 'health-down'}`}>Identity · {identity}</span><span className={`service-pill ${stores === 'UP' ? '' : 'health-down'}`}>Stores · {stores}</span></div>;
}
function StatusLine({ message, kind }: { message: string; kind: 'ok' | 'wait' | 'error' }) {
  return <div className="status-line"><span className={`status-dot status-${kind}`}/>{message}</div>;
}

createRoot(document.getElementById('root')!).render(<App/>);
