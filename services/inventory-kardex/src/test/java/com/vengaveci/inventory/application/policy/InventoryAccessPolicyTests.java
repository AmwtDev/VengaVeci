package com.vengaveci.inventory.application.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.vengaveci.inventory.domain.InventoryOperation;

class InventoryAccessPolicyTests {

	@Test
	void ownerMayDoEveryInventoryOperation() {
		for (InventoryOperation operation : InventoryOperation.values()) {
			assertTrue(InventoryAccessPolicy.permits(List.of("OWNER"), operation), operation.name());
		}
	}

	@Test
	void cashierOnlyReadsBalancesUntilTheOwnerCanGrantMore() {
		for (InventoryOperation operation : InventoryOperation.values()) {
			assertEquals(
					operation == InventoryOperation.READ_BALANCES,
					InventoryAccessPolicy.permits(List.of("CASHIER"), operation),
					operation.name());
		}
	}

	@Test
	void otherRolesAndNoRoleAreDenied() {
		for (InventoryOperation operation : InventoryOperation.values()) {
			for (List<String> roles : List.of(
					List.of("ADMIN_SAAS"), List.of("CUSTOMER"), List.of("COURIER"), List.<String>of())) {
				assertFalse(InventoryAccessPolicy.permits(roles, operation), roles + " " + operation);
			}
		}
	}
}
