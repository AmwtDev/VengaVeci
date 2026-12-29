import { useCallback, useEffect, useState } from 'react';
import { requestJson } from '../shared/api/client.ts';

export type Role = 'CUSTOMER' | 'OWNER' | 'CASHIER' | 'ADMIN_SAAS';

export type UserSession = {
  username: string;
  email: string | null;
  givenName?: string | null;
  familyName?: string | null;
  tenantId: string | null;
  roles: string[];
};

export type SessionState =
  | { status: 'loading' }
  | { status: 'anonymous'; bffDown: boolean }
  | { status: 'signed-in'; user: UserSession; role: Role };

/** The strongest role decides the workspace: a shop owner who is also a customer sees the shop. */
export function primaryRole(roles: ReadonlyArray<string>): Role {
  if (roles.includes('ADMIN_SAAS')) return 'ADMIN_SAAS';
  if (roles.includes('OWNER')) return 'OWNER';
  if (roles.includes('CASHIER')) return 'CASHIER';
  return 'CUSTOMER';
}

export function useSession() {
  const [state, setState] = useState<SessionState>({ status: 'loading' });
  useEffect(() => {
    requestJson<{ authenticated: boolean; user: UserSession | null }>('/auth/session')
      .then((result) => setState(result.authenticated && result.user
        ? { status: 'signed-in', user: result.user, role: primaryRole(result.user.roles) }
        : { status: 'anonymous', bffDown: false }))
      .catch(() => setState({ status: 'anonymous', bffDown: true }));
  }, []);
  const logout = useCallback(async () => {
    sessionStorage.removeItem('vengaveci.signupPersona');
    const result = await requestJson<{ logoutUrl: string }>('/auth/logout', { method: 'POST' });
    window.location.assign(result.logoutUrl);
  }, []);
  return { state, logout };
}
