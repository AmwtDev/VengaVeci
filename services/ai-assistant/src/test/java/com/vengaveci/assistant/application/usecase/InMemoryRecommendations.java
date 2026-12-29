package com.vengaveci.assistant.application.usecase;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.assistant.application.port.out.RecommendationStore;
import com.vengaveci.assistant.domain.Page;
import com.vengaveci.assistant.domain.Recommendation;
import com.vengaveci.assistant.domain.RecommendationStatus;

/** A RecommendationStore in a map, with the same rules as the MongoDB adapter. */
final class InMemoryRecommendations implements RecommendationStore {

	final Map<UUID, Recommendation> byId = new LinkedHashMap<>();

	@Override
	public Optional<Recommendation> findBySignal(UUID signalEventId) {
		return byId.values().stream().filter(r -> r.signalEventId().equals(signalEventId)).findFirst();
	}

	@Override
	public Recommendation insert(Recommendation recommendation) {
		Optional<Recommendation> existing = findBySignal(recommendation.signalEventId());
		if (existing.isPresent()) {
			return existing.get();
		}
		byId.put(recommendation.id(), recommendation);
		return recommendation;
	}

	@Override
	public void markNotified(UUID id, Instant at) {
		replace(id, at, null, null, null, null, null);
	}

	@Override
	public Optional<Recommendation> find(UUID tenantId, UUID id) {
		return Optional.ofNullable(byId.get(id)).filter(r -> r.tenantId().equals(tenantId));
	}

	@Override
	public Page<Recommendation> list(UUID tenantId, RecommendationStatus status, Instant now, String cursor,
			int limit) {
		List<Recommendation> rows = new ArrayList<>(byId.values().stream()
				.filter(r -> r.tenantId().equals(tenantId))
				.filter(r -> status == null || r.statusAt(now) == status)
				.sorted(Comparator.comparing(Recommendation::createdAt).reversed())
				.toList());
		return new Page<>(rows.subList(0, Math.min(limit, rows.size())), null);
	}

	@Override
	public boolean dismiss(UUID tenantId, UUID id, String actor, Instant now) {
		Optional<Recommendation> current = find(tenantId, id);
		if (current.isEmpty() || current.get().statusAt(now) != RecommendationStatus.PENDING_REVIEW) {
			return false;
		}
		replace(id, null, RecommendationStatus.DISMISSED, now, actor, null, null);
		return true;
	}

	@Override
	public long accept(UUID tenantId, UUID lotId, UUID promotionId, long priceCents, Instant at) {
		List<UUID> ids = byId.values().stream()
				.filter(r -> r.tenantId().equals(tenantId) && r.lotId().equals(lotId)
						&& r.status() == RecommendationStatus.PENDING_REVIEW)
				.map(Recommendation::id).toList();
		ids.forEach(id -> replace(id, null, RecommendationStatus.ACCEPTED, at, "promotion-rules", promotionId,
				priceCents));
		return ids.size();
	}

	private void replace(UUID id, Instant notifiedAt, RecommendationStatus status, Instant decidedAt, String by,
			UUID promotionId, Long price) {
		Recommendation r = byId.get(id);
		byId.put(id, new Recommendation(r.id(), r.tenantId(), r.signalEventId(), r.lotId(), r.productId(),
				status == null ? r.status() : status, r.source(), r.proposal(), r.costCents(), r.minimumPriceCents(),
				r.modelId(), r.modelVersion(), r.promptVersion(), r.promptHash(), r.fallbackReason(),
				r.modelViolations(), r.createdAt(), r.validUntil(), decidedAt == null ? r.decidedAt() : decidedAt,
				by == null ? r.decidedBy() : by, promotionId == null ? r.acceptedPromotionId() : promotionId,
				price == null ? r.acceptedPriceCents() : price, notifiedAt == null ? r.notifiedAt() : notifiedAt));
	}
}
