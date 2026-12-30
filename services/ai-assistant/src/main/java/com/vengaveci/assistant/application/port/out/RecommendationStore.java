package com.vengaveci.assistant.application.port.out;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.assistant.domain.Page;
import com.vengaveci.assistant.domain.Recommendation;
import com.vengaveci.assistant.domain.RecommendationStatus;

/** Recommendations by tenant. Every read and change names the tenant. */
public interface RecommendationStore {

	Optional<Recommendation> findBySignal(UUID signalEventId);

	/** Inserts the recommendation; returns the one already stored when its signal was recorded first. */
	Recommendation insert(Recommendation recommendation);

	void markNotified(UUID id, Instant at);

	Optional<Recommendation> find(UUID tenantId, UUID id);

	/** Newest first. A status of PENDING_REVIEW or EXPIRED compares the validity with {@code now}. */
	Page<Recommendation> list(UUID tenantId, RecommendationStatus status, Instant now, String cursor, int limit);

	/** Moves a pending, still valid recommendation to DISMISSED; false when it is not pending. */
	boolean dismiss(UUID tenantId, UUID id, String actor, Instant now);

	/** Marks the tenant's pending recommendations for the lot as ACCEPTED; returns how many changed. */
	long accept(UUID tenantId, UUID lotId, UUID promotionId, long priceCents, Instant at);
}
