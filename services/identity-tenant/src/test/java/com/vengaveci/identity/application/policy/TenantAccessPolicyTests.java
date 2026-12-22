package com.vengaveci.identity.application.policy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TenantAccessPolicyTests {

	@Test
	void adminSaasCreatesTenantsOnlyWithoutATenantOfItsOwn() {
		assertTrue(TenantAccessPolicy.canCreateTenant(List.of("ADMIN_SAAS"), false));
		assertFalse(TenantAccessPolicy.canCreateTenant(List.of("ADMIN_SAAS"), true));
	}

	@ParameterizedTest
	@ValueSource(strings = {"OWNER", "CASHIER", "CUSTOMER", "COURIER", "admin_saas", "UNKNOWN"})
	void otherRolesCannotCreateTenants(String role) {
		assertFalse(TenantAccessPolicy.canCreateTenant(List.of(role), false));
	}

	@Test
	void callerWithoutRolesCannotCreateTenants() {
		assertFalse(TenantAccessPolicy.canCreateTenant(List.of(), false));
	}
}
