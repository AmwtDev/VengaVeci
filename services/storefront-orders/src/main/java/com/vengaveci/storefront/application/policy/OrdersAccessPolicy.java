package com.vengaveci.storefront.application.policy;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

import com.vengaveci.storefront.domain.OrdersOperation;

/**
 * Order rows of the matrix in "02 RBAC and Identity" and API spec 3.3: a CUSTOMER places orders and reads their own;
 * OWNER and CASHIER read and move their tenant's orders. ADMIN_SAAS has no access; anything not listed is denied.
 * Browsing published promotions is public and needs no role.
 */
public final class OrdersAccessPolicy {

	private static final Set<String> STAFF = Set.of("OWNER", "CASHIER");
	private static final Map<OrdersOperation, Set<String>> PERMITTED_ROLES = Map.of(
			OrdersOperation.PLACE_ORDER, Set.of("CUSTOMER"),
			OrdersOperation.READ_ORDER, Set.of("CUSTOMER", "OWNER", "CASHIER"),
			OrdersOperation.LIST_ORDERS, Set.of("CUSTOMER", "OWNER", "CASHIER"),
			OrdersOperation.CHANGE_ORDER_STATUS, STAFF);

	private OrdersAccessPolicy() {
	}

	public static boolean permits(Collection<String> callerRoles, OrdersOperation operation) {
		return PERMITTED_ROLES.getOrDefault(operation, Set.of()).stream().anyMatch(callerRoles::contains);
	}

	/** Staff roles take precedence: a token with OWNER or CASHIER sees its tenant's orders. */
	public static boolean isStaff(Collection<String> callerRoles) {
		return callerRoles.stream().anyMatch(STAFF::contains);
	}
}
