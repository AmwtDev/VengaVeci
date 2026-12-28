package com.vengaveci.sales.application.policy;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

import com.vengaveci.sales.domain.SalesOperation;

/**
 * Sales rows of the matrix in "02 RBAC and Identity": OWNER and CASHIER of the tenant record and read sales and
 * check stock availability for the POS.
 * ADMIN_SAAS and CUSTOMER have no access; anything not listed is denied.
 */
public final class SalesAccessPolicy {

	private static final Set<String> STAFF = Set.of("OWNER", "CASHIER");
	private static final Map<SalesOperation, Set<String>> PERMITTED_ROLES = Map.of(
			SalesOperation.RECORD_SALE, STAFF,
			SalesOperation.READ_SALE, STAFF,
			SalesOperation.LIST_SALES, STAFF,
			SalesOperation.CHECK_AVAILABILITY, STAFF);

	private SalesAccessPolicy() {
	}

	public static boolean permits(Collection<String> callerRoles, SalesOperation operation) {
		return PERMITTED_ROLES.getOrDefault(operation, Set.of()).stream().anyMatch(callerRoles::contains);
	}
}
