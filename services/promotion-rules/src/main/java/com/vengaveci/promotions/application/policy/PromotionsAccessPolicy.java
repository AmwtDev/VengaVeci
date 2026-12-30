package com.vengaveci.promotions.application.policy;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

import com.vengaveci.promotions.domain.PromotionsOperation;

/**
 * Promotion rows of the matrix in "02 RBAC and Identity" and RF-15: only the OWNER of the tenant reviews,
 * approves, rejects, and publishes rescue promotions. The AI Assistant never publishes (BR-03), and CASHIER,
 * CUSTOMER, and ADMIN_SAAS have no access here; anything not listed is denied.
 */
public final class PromotionsAccessPolicy {

	private static final Set<String> OWNER = Set.of("OWNER");
	private static final Map<PromotionsOperation, Set<String>> PERMITTED_ROLES = Map.of(
			PromotionsOperation.LIST_PROMOTIONS, OWNER,
			PromotionsOperation.READ_PROMOTION, OWNER,
			PromotionsOperation.APPROVE_PROMOTION, OWNER,
			PromotionsOperation.REJECT_PROMOTION, OWNER,
			PromotionsOperation.PUBLISH_PROMOTION, OWNER);

	private PromotionsAccessPolicy() {
	}

	public static boolean permits(Collection<String> callerRoles, PromotionsOperation operation) {
		return PERMITTED_ROLES.getOrDefault(operation, Set.of()).stream().anyMatch(callerRoles::contains);
	}
}
