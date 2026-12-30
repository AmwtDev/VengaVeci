package com.vengaveci.assistant.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A rescue basket recommendation with everything needed to audit it (02 Automation with n8n and AI Assistant,
 * section 9): which model produced it, the prompt version and hash, the guardrail result, whether the rule-based
 * fallback was used and why, and the owner's decision.
 */
public record Recommendation(
		UUID id,
		UUID tenantId,
		UUID signalEventId,
		UUID lotId,
		UUID productId,
		RecommendationStatus status,
		Source source,
		Proposal proposal,
		long costCents,
		long minimumPriceCents,
		String modelId,
		String modelVersion,
		String promptVersion,
		String promptHash,
		String fallbackReason,
		List<String> modelViolations,
		Instant createdAt,
		Instant validUntil,
		Instant decidedAt,
		String decidedBy,
		UUID acceptedPromotionId,
		Long acceptedPriceCents,
		Instant notifiedAt) {

	public enum Source {
		MODEL,
		RULES
	}

	public Recommendation {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(tenantId, "tenantId");
		Objects.requireNonNull(status, "status");
		modelViolations = modelViolations == null ? List.of() : List.copyOf(modelViolations);
	}

	public RecommendationStatus statusAt(Instant now) {
		return status == RecommendationStatus.PENDING_REVIEW && !now.isBefore(validUntil)
				? RecommendationStatus.EXPIRED : status;
	}
}
