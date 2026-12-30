package com.vengaveci.sales.application.policy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.vengaveci.sales.domain.SalesOperation;

class SalesAccessPolicyTests {

	@Test
	void ownerAndCashierMayRecordAndReadSales() {
		for (SalesOperation operation : SalesOperation.values()) {
			assertTrue(SalesAccessPolicy.permits(List.of("OWNER"), operation), operation.name());
			assertTrue(SalesAccessPolicy.permits(List.of("CASHIER"), operation), operation.name());
		}
	}

	@Test
	void otherRolesAndNoRoleAreDenied() {
		for (SalesOperation operation : SalesOperation.values()) {
			for (List<String> roles : List.of(
					List.of("ADMIN_SAAS"), List.of("CUSTOMER"), List.of("COURIER"), List.<String>of())) {
				assertFalse(SalesAccessPolicy.permits(roles, operation), roles + " " + operation);
			}
		}
	}
}
