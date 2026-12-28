package com.vengaveci.catalog.application.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vengaveci.catalog.domain.CatalogOperation;
import com.vengaveci.catalog.domain.Product;
import com.vengaveci.catalog.domain.UnitOfMeasure;

class CatalogAccessPolicyTests {

	private static final Set<CatalogOperation> CASHIER_OPERATIONS = EnumSet.of(
			CatalogOperation.LIST_CATEGORIES,
			CatalogOperation.LIST_PRODUCTS,
			CatalogOperation.READ_PRODUCT);

	@Test
	void ownerMayDoEveryCatalogOperation() {
		for (CatalogOperation operation : CatalogOperation.values()) {
			assertTrue(CatalogAccessPolicy.permits(List.of("OWNER"), operation), operation.name());
		}
	}

	@Test
	void cashierOnlyReadsTheCatalog() {
		for (CatalogOperation operation : CatalogOperation.values()) {
			assertEquals(
					CASHIER_OPERATIONS.contains(operation),
					CatalogAccessPolicy.permits(List.of("CASHIER"), operation),
					operation.name());
		}
	}

	@Test
	void otherRolesAndNoRoleAreDenied() {
		for (CatalogOperation operation : CatalogOperation.values()) {
			for (List<String> roles : List.of(
					List.of("ADMIN_SAAS"), List.of("CUSTOMER"), List.of("COURIER"), List.<String>of())) {
				assertFalse(CatalogAccessPolicy.permits(roles, operation), roles + " " + operation);
			}
		}
	}

	@Test
	void productBelongsOnlyToItsOwnTenant() {
		UUID tenantId = UUID.randomUUID();
		Product product = Product.create(
				tenantId, null, "BAKERY", "Pan", null, UnitOfMeasure.UNIT, 25);
		assertTrue(CatalogAccessPolicy.belongsToTenant(product, tenantId));
		assertFalse(CatalogAccessPolicy.belongsToTenant(product, UUID.randomUUID()));
	}
}
