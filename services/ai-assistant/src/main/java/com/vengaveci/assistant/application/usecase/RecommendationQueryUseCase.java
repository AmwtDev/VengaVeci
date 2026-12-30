package com.vengaveci.assistant.application.usecase;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.vengaveci.assistant.application.exception.RecommendationNotFoundException;
import com.vengaveci.assistant.application.exception.RecommendationNotPendingException;
import com.vengaveci.assistant.application.port.out.RecommendationStore;
import com.vengaveci.assistant.domain.Page;
import com.vengaveci.assistant.domain.Recommendation;
import com.vengaveci.assistant.domain.RecommendationStatus;

/**
 * The owner's recommendations, always of the caller's tenant. Approving a basket happens in Promotion Rules
 * (API spec 3.4); here the owner can only read a recommendation or set it aside.
 */
public class RecommendationQueryUseCase {

	private final RecommendationStore store;
	private final Clock clock;

	public RecommendationQueryUseCase(RecommendationStore store, Clock clock) {
		this.store = store;
		this.clock = clock;
	}

	public Instant now() {
		return clock.instant();
	}

	public Page<Recommendation> list(UUID tenantId, RecommendationStatus status, String cursor, int limit) {
		return store.list(tenantId, status, clock.instant(), cursor, limit);
	}

	public Recommendation get(UUID tenantId, UUID id) {
		return store.find(tenantId, id).orElseThrow(RecommendationNotFoundException::new);
	}

	public Recommendation dismiss(UUID tenantId, UUID id, String actor) {
		Recommendation current = get(tenantId, id);
		if (current.statusAt(clock.instant()) != RecommendationStatus.PENDING_REVIEW
				|| !store.dismiss(tenantId, id, actor, clock.instant())) {
			throw new RecommendationNotPendingException();
		}
		return get(tenantId, id);
	}
}
