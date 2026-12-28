package com.vengaveci.inventory.application.policy;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

import com.vengaveci.inventory.domain.InventoryOperation;

/**
 * Inventory rows of the matrix in "02 RBAC and Identity". OWNER records receipts and reads the ledger with its
 * costs. CASHIER reads on-hand quantities, which the POS needs and which carry no cost. The matrix gives CASHIER
 * "limited" receipts and ledger access, configured by the owner; that setting does not exist yet, so it is
 * denied. ADMIN_SAAS audit access needs a justification flow that does not exist yet either.
 */
public final class InventoryAccessPolicy {

	private static final Map<InventoryOperation, Set<String>> PERMITTED_ROLES = Map.of(
			InventoryOperation.RECORD_RECEIPT, Set.of("OWNER"),
			InventoryOperation.READ_KARDEX, Set.of("OWNER"),
			InventoryOperation.READ_BALANCES, Set.of("OWNER", "CASHIER"));

	private InventoryAccessPolicy() {
	}

	public static boolean permits(Collection<String> callerRoles, InventoryOperation operation) {
		return PERMITTED_ROLES.getOrDefault(operation, Set.of()).stream().anyMatch(callerRoles::contains);
	}
}
