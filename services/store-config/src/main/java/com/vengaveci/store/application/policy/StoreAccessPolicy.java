package com.vengaveci.store.application.policy;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.vengaveci.store.domain.Store;
import com.vengaveci.store.domain.StoreOperation;

/**
 * Store rows of the matrix in "02 RBAC and Identity". Anything not listed is denied, including reads by
 * CASHIER (DEC-34) and ADMIN_SAAS support access, which needs a justification flow that does not exist yet.
 */
public final class StoreAccessPolicy {

	private static final Map<StoreOperation, Set<String>> PERMITTED_ROLES = Map.of(
			StoreOperation.CREATE_STORE, Set.of("OWNER"),
			StoreOperation.READ_STORE, Set.of("OWNER"),
			StoreOperation.UPDATE_STORE, Set.of("OWNER"),
			StoreOperation.ACTIVATE_STORE, Set.of("OWNER"));

	private StoreAccessPolicy() {
	}

	public static boolean permits(Collection<String> callerRoles, StoreOperation operation) {
		return PERMITTED_ROLES.getOrDefault(operation, Set.of()).stream().anyMatch(callerRoles::contains);
	}

	public static boolean belongsToTenant(Store store, UUID callerTenantId) {
		return store.tenantId().equals(callerTenantId);
	}
}
