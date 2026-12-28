import { useState } from 'react';
import { Awning, Brand } from '../../../app/AppShell.tsx';
import { Icon } from '../../../shared/ui/Icon.tsx';
import { Notice } from '../../../shared/ui/States.tsx';
import { formatCents } from '../../../shared/lib/money.ts';

const demoShops = [
  { name: 'Víveres La Esquina de Ana', neighborhood: 'La Floresta, Quito', offer: '2 jugos por $1.50', hue: 'lime' },
  { name: 'Panadería San José', neighborhood: 'Centro Norte, Quito', offer: 'Pan de yuca calientito', hue: 'maize' },
  { name: 'Frutas Don Luis', neighborhood: 'Urdesa, Guayaquil', offer: '15% en frutas de temporada', hue: 'coral' },
] as const;

/** Public front page, plus the clearly labelled demo views for customers and the platform admin. */
export function LandingPage({ bffDown, loginError, signedInAs, onLogout }: {
  bffDown: boolean; loginError: boolean; signedInAs?: { name: string; role: 'CUSTOMER' | 'ADMIN_SAAS' }; onLogout?: () => void;
}) {
  const [demo, setDemo] = useState<'CUSTOMER' | 'ADMIN_SAAS' | null>(signedInAs?.role ?? null);
  return <div className="public">
    <Awning />
    <header className="public-bar">
      <Brand />
      <div className="public-actions">
        {signedInAs ? <><span className="text-muted">Hola, {signedInAs.name}</span><button className="button button-quiet button-small" type="button" onClick={onLogout}>Salir</button></>
          : <a className="button button-quiet button-small" href="/auth/login">Iniciar sesión</a>}
      </div>
    </header>

    {!demo && <section className="hero">
      <div className="hero-copy">
        <p className="kicker">Tiendas de barrio del Ecuador</p>
        <h1>Lo bueno del barrio, <span>a un toque.</span></h1>
        <p className="page-lead">La caja, la bodega y el catálogo de tu tienda en un solo lugar. Y tus vecinos ven tus ofertas desde el celular.</p>
        <div className="hero-actions">
          <a className="button button-primary button-large" href="/auth/login">Entrar a mi tienda</a>
          <a className="button button-accent button-large" href="/auth/register?persona=owner">Registrar mi negocio</a>
          <a className="button button-outline button-large" href="/auth/register?persona=customer">Soy cliente</a>
        </div>
        {loginError && <Notice tone="danger">No se pudo terminar el acceso. Revisa tu correo y contraseña e inténtalo de nuevo.</Notice>}
        {bffDown && <Notice tone="warning">El servidor local no responde. Inicia el BFF con <code>npm run dev:bff --workspace apps/web</code>.</Notice>}
      </div>
      <div className="hero-art" aria-hidden="true">
        <div className="shopfront">
          <div className="shopfront-sign">Víveres<br /><span>La Esquina</span></div>
          <div className="shopfront-shelf">
            {['Leche', 'Pan', 'Huevos', 'Arroz', 'Queso', 'Café'].map((item) => <span key={item}>{item}</span>)}
          </div>
          <div className="shopfront-tag">{formatCents(110)} <small>la leche</small></div>
        </div>
      </div>
    </section>}

    {!demo && <section className="demo-strip">
      <div><h2>¿Quieres ver cómo se ve antes de entrar?</h2><p>Vistas de muestra con datos inventados; no tocan ningún servicio.</p></div>
      <div className="chips">
        <button className="chip" type="button" onClick={() => setDemo('CUSTOMER')}>Como cliente</button>
        <button className="chip" type="button" onClick={() => setDemo('ADMIN_SAAS')}>Como administrador de la plataforma</button>
      </div>
    </section>}

    {demo === 'CUSTOMER' && <section className="public-section">
      <DemoBanner onBack={signedInAs ? undefined : () => setDemo(null)} />
      <h1>Encuentra algo bueno cerca</h1>
      <label className="search-field search-field-large"><Icon name="search" /><input placeholder="Buscar tiendas, productos o barrio" aria-label="Buscar" /></label>
      <div className="tile-grid">
        {demoShops.map((shop) => <article className="tile shop-tile" key={shop.name}>
          <span className={`product-avatar hue-${shop.hue}`} aria-hidden="true"><Icon name="store" /></span>
          <h3>{shop.name}</h3>
          <p className="tile-meta">{shop.neighborhood} · abierto ahora</p>
          <span className="price-tag">{shop.offer}</span>
        </article>)}
      </div>
    </section>}

    {demo === 'ADMIN_SAAS' && <section className="public-section">
      <DemoBanner onBack={signedInAs ? undefined : () => setDemo(null)} />
      <h1>Tiendas en la plataforma</h1>
      <div className="metric-grid">
        {[['Tiendas activas', '24'], ['Solicitudes nuevas', '3'], ['Usuarios', '138']].map(([label, value]) => <div className="card metric" key={label}>
          <span className="metric-label">{label}</span><strong className="metric-value">{value}</strong><span className="metric-detail">Datos de muestra</span>
        </div>)}
      </div>
      <Notice tone="info">La aprobación real de negocios creará el tenant y la membresía de dueño en Identity; este panel todavía no la hace.</Notice>
    </section>}

    <footer className="public-foot"><span>VengaVeci</span><span>Un buen vecino siempre suma.</span></footer>
  </div>;
}

function DemoBanner({ onBack }: { onBack?: () => void }) {
  return <div className="notice notice-info demo-banner">
    <Icon name="sparkle" />
    <div><strong>Vista de muestra.</strong> Datos inventados; no concede permisos ni llama a los servicios.</div>
    {onBack && <button className="button button-quiet button-small" type="button" onClick={onBack}>Volver</button>}
  </div>;
}
