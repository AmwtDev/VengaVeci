package com.vengaveci.waste.application.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.vengaveci.waste.domain.WasteOperation;

class WasteAccessPolicyTests {

	@Test
	void ownerDoesEverythingCashierOnlyWasteAndOthersNothing() {
		assertEquals(EnumSet.allOf(WasteOperation.class), permitted("OWNER"));
		assertEquals(EnumSet.of(WasteOperation.RECORD_WASTE, WasteOperation.READ_WASTE), permitted("CASHIER"));
		for (String role : List.of("ADMIN_SAAS", "CUSTOMER", "owner", "")) {
			assertEquals(Set.of(), permitted(role), role);
		}
	}

	private static Set<WasteOperation> permitted(String role) {
		Set<WasteOperation> permitted = EnumSet.noneOf(WasteOperation.class);
		for (WasteOperation operation : WasteOperation.values()) {
			if (WasteAccessPolicy.permits(List.of(role), operation)) {
				permitted.add(operation);
			}
		}
		return permitted;
	}
}
