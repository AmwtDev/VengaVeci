package com.vengaveci.assistant.application.usecase;

import java.time.Instant;
import java.util.UUID;

import com.vengaveci.assistant.application.port.out.RecommendationStore;

/**
 * Records the owner's decision from Promotion Rules: PromotionApproved.v1 for a lot marks its pending
 * recommendations as accepted, with the price the owner approved (02 Automation, section 9).
 */
public class RecordDecisionUseCase {

	private final RecommendationStore store;

	public RecordDecisionUseCase(RecommendationStore store) {
		this.store = store;
	}

	public long promotionApproved(UUID tenantId, UUID lotId, UUID promotionId, long priceCents, Instant approvedAt) {
		return store.accept(tenantId, lotId, promotionId, priceCents, approvedAt);
	}
}
