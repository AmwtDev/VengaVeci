package com.vengaveci.promotions.application.policy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.vengaveci.promotions.domain.PromotionsOperation;

class PromotionsAccessPolicyTests {

	@Test
	void onlyTheOwnerReviewsApprovesAndPublishes() {
		for (PromotionsOperation operation : PromotionsOperation.values()) {
			assertTrue(PromotionsAccessPolicy.permits(List.of("OWNER"), operation), operation.name());
		}
	}

	@Test
	void cashierAiAndOtherRolesAreDenied() {
		for (PromotionsOperation operation : PromotionsOperation.values()) {
			for (List<String> roles : List.of(List.of("CASHIER"), List.of("ADMIN_SAAS"), List.of("CUSTOMER"),
					List.of("AI_ASSISTANT"), List.<String>of())) {
				assertFalse(PromotionsAccessPolicy.permits(roles, operation), roles + " " + operation);
			}
		}
	}
}
