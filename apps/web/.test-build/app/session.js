import { useCallback, useEffect, useState } from 'react';
import { requestJson } from "../shared/api/client.js";
/** The strongest role decides the workspace: a shop owner who is also a customer sees the shop. */
export function primaryRole(roles) {
    if (roles.includes('ADMIN_SAAS'))
        return 'ADMIN_SAAS';
    if (roles.includes('OWNER'))
        return 'OWNER';
    if (roles.includes('CASHIER'))
        return 'CASHIER';
    return 'CUSTOMER';
}
export function useSession() {
    const [state, setState] = useState({ status: 'loading' });
    useEffect(() => {
        requestJson('/auth/session')
            .then((result) => setState(result.authenticated && result.user
            ? { status: 'signed-in', user: result.user, role: primaryRole(result.user.roles) }
            : { status: 'anonymous', bffDown: false }))
            .catch(() => setState({ status: 'anonymous', bffDown: true }));
    }, []);
    const logout = useCallback(async () => {
        sessionStorage.removeItem('vengaveci.signupPersona');
        const result = await requestJson('/auth/logout', { method: 'POST' });
        window.location.assign(result.logoutUrl);
    }, []);
    return { state, logout };
}
