package com.vengaveci.catalog.application.policy;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.vengaveci.catalog.domain.CatalogOperation;
import com.vengaveci.catalog.domain.Product;

/**
 * Catalog rows of the matrix in "02 RBAC and Identity": only OWNER edits the catalog. CASHIER reads the
 * tenant's products and categories because the POS sells them. Anything not listed is denied, including
 * ADMIN_SAAS moderation, which needs a justification flow that does not exist yet.
 */
public final class CatalogAccessPolicy {

	private static final Set<String> STAFF = Set.of("OWNER", "CASHIER");
	private static final Set<String> OWNER = Set.of("OWNER");

	private static final Map<CatalogOperation, Set<String>> PERMITTED_ROLES = Map.of(
			CatalogOperation.LIST_CATEGORIES, STAFF,
			CatalogOperation.LIST_TEMPLATES, OWNER,
			CatalogOperation.CREATE_PRODUCT, OWNER,
			CatalogOperation.LIST_PRODUCTS, STAFF,
			CatalogOperation.READ_PRODUCT, STAFF,
			CatalogOperation.UPDATE_PRODUCT, OWNER,
			CatalogOperation.PUBLISH_PRODUCT, OWNER,
			CatalogOperation.WITHDRAW_PRODUCT, OWNER);

	private CatalogAccessPolicy() {
	}

	public static boolean permits(Collection<String> callerRoles, CatalogOperation operation) {
		return PERMITTED_ROLES.getOrDefault(operation, Set.of()).stream().anyMatch(callerRoles::contains);
	}

	public static boolean belongsToTenant(Product product, UUID callerTenantId) {
		return product.tenantId().equals(callerTenantId);
	}
}
