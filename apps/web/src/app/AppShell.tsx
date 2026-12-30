import type { ReactNode } from 'react';
import { Icon } from '../shared/ui/Icon.tsx';
import { itemsFor } from './navigation.ts';
import { linkHandler } from './router.ts';
import type { Role, UserSession } from './session.ts';

const roleLabel: Record<Role, string> = { OWNER: 'Dueño', CASHIER: 'Caja', CUSTOMER: 'Cliente', ADMIN_SAAS: 'Plataforma' };

export function Brand({ inverted = false }: { inverted?: boolean }) {
  return <a className={`brand ${inverted ? 'brand-inverted' : ''}`} href="/" onClick={linkHandler('/')} aria-label="VengaVeci, inicio">
    <span className="brand-mark" aria-hidden="true">V</span>
    <span className="brand-word">Venga<span>Veci</span></span>
  </a>;
}

/** The striped awning of a corner shop, drawn with CSS. */
export function Awning() {
  return <div className="awning" aria-hidden="true" />;
}

export function AppShell({ user, role, path, onLogout, children }: {
  user: UserSession; role: Role; path: string; onLogout: () => void; children: ReactNode;
}) {
  const items = itemsFor(role);
  const name = user.givenName || user.username;
  const isActive = (itemPath: string) => itemPath === '/' ? path === '/' : path.startsWith(itemPath);
  return <div className="app">
    <aside className="sidebar">
      <Awning />
      <div className="sidebar-inner">
        <Brand inverted />
        <nav aria-label="Secciones">
          {items.map((item) => <a
            key={item.path}
            href={item.path}
            onClick={linkHandler(item.path)}
            className={`nav-link ${isActive(item.path) ? 'is-active' : ''}`}
            aria-current={isActive(item.path) ? 'page' : undefined}
          ><Icon name={item.icon} />{item.label}</a>)}
        </nav>
        <div className="sidebar-user">
          <span className="avatar" aria-hidden="true">{name.slice(0, 1).toUpperCase()}</span>
          <div><strong>{name}</strong><small>{roleLabel[role]}</small></div>
          <button className="icon-button icon-button-inverted" type="button" onClick={onLogout} aria-label="Cerrar sesión" title="Cerrar sesión"><Icon name="logout" /></button>
        </div>
      </div>
    </aside>
    <div className="main-column">
      <header className="mobile-bar">
        <Awning />
        <div className="mobile-bar-inner">
          <Brand />
          <button className="button button-quiet button-small" type="button" onClick={onLogout}><Icon name="logout" size={16} />Salir</button>
        </div>
      </header>
      <main className="content" id="contenido">{children}</main>
      <nav className="tabbar" aria-label="Secciones">
        {items.map((item) => <a
          key={item.path}
          href={item.path}
          onClick={linkHandler(item.path)}
          className={isActive(item.path) ? 'is-active' : ''}
          aria-current={isActive(item.path) ? 'page' : undefined}
        ><Icon name={item.icon} /><span>{item.label}</span></a>)}
      </nav>
    </div>
  </div>;
}
