package com.vengaveci.store.application.policy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.vengaveci.store.domain.Store;
import com.vengaveci.store.domain.StoreOperation;

class StoreAccessPolicyTests {

	@ParameterizedTest
	@EnumSource(StoreOperation.class)
	void onlyOwnerIsPermitted(StoreOperation operation) {
		assertTrue(StoreAccessPolicy.permits(List.of("OWNER"), operation));
		for (String role : List.of("CASHIER", "ADMIN_SAAS", "CUSTOMER", "COURIER", "owner", "UNKNOWN")) {
			assertFalse(StoreAccessPolicy.permits(List.of(role), operation), role);
		}
		assertFalse(StoreAccessPolicy.permits(List.of(), operation));
	}

	@Test
	void storeBelongsOnlyToItsOwnTenant() {
		UUID tenantId = UUID.randomUUID();
		Store store = Store.create(tenantId, "Tienda Centro", "Quito", "Centro", "09:00-17:00", false);

		assertTrue(StoreAccessPolicy.belongsToTenant(store, tenantId));
		assertFalse(StoreAccessPolicy.belongsToTenant(store, UUID.randomUUID()));
		assertFalse(StoreAccessPolicy.belongsToTenant(store, null));
	}
}
