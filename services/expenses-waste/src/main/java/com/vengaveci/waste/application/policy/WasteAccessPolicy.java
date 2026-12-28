package com.vengaveci.waste.application.policy;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

import com.vengaveci.waste.domain.WasteOperation;

/**
 * Expenses and Waste rows of the matrix in "02 RBAC and Identity". OWNER records and reads expenses, which are the
 * store's private costs. OWNER and CASHIER record and read waste, because the cashier finds damaged or expired
 * products at the counter (Sprint 4 plan: waste screen in the desktop POS). ADMIN_SAAS and CUSTOMER have no access.
 */
public final class WasteAccessPolicy {

	private static final Map<WasteOperation, Set<String>> PERMITTED_ROLES = Map.of(
			WasteOperation.RECORD_EXPENSE, Set.of("OWNER"),
			WasteOperation.READ_EXPENSES, Set.of("OWNER"),
			WasteOperation.RECORD_WASTE, Set.of("OWNER", "CASHIER"),
			WasteOperation.READ_WASTE, Set.of("OWNER", "CASHIER"));

	private WasteAccessPolicy() {
	}

	public static boolean permits(Collection<String> callerRoles, WasteOperation operation) {
		return PERMITTED_ROLES.getOrDefault(operation, Set.of()).stream().anyMatch(callerRoles::contains);
	}
}
