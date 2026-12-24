package com.vengaveci.identity.application.policy;

import java.util.Collection;

/**
 * Tenant rows of the matrix in "02 RBAC and Identity". Creating a tenant is a platform operation, so the
 * caller must be ADMIN_SAAS and must not carry a tenant.
 */
public final class TenantAccessPolicy {

	private TenantAccessPolicy() {
	}

	public static boolean canCreateTenant(Collection<String> callerRoles, boolean callerHasTenant) {
		return !callerHasTenant && callerRoles.contains("ADMIN_SAAS");
	}
}
