import type { IconName } from '../shared/ui/Icon.tsx';
import type { Role } from './session.ts';

export type NavItem = { path: string; label: string; icon: IconName; roles: ReadonlyArray<Role> };

/** One list for the side bar and the phone bar; each role sees only what its API permissions allow. */
export const navItems: ReadonlyArray<NavItem> = [
  { path: '/', label: 'Inicio', icon: 'home', roles: ['OWNER'] },
  { path: '/caja', label: 'Caja', icon: 'register', roles: ['OWNER', 'CASHIER'] },
  { path: '/ventas', label: 'Ventas', icon: 'history', roles: ['OWNER', 'CASHIER'] },
  { path: '/catalogo', label: 'Catálogo', icon: 'tag', roles: ['OWNER'] },
  { path: '/bodega', label: 'Bodega', icon: 'box', roles: ['OWNER', 'CASHIER'] },
  { path: '/mermas', label: 'Mermas', icon: 'alert', roles: ['OWNER', 'CASHIER'] },
  { path: '/gastos', label: 'Gastos', icon: 'wallet', roles: ['OWNER'] },
  { path: '/mi-tienda', label: 'Mi tienda', icon: 'store', roles: ['OWNER'] },
];

export function itemsFor(role: Role): NavItem[] {
  return navItems.filter((item) => item.roles.includes(role));
}

/** Where a role lands when it opens a path it cannot use. */
export function homeFor(role: Role): string {
  return role === 'CASHIER' ? '/caja' : '/';
}
