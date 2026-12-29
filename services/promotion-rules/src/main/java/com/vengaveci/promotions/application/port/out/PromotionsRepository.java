package com.vengaveci.promotions.application.port.out;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.promotions.domain.Promotion;

/** Promotions of one tenant at a time: every read and write names the tenant from the caller's token. */
public interface PromotionsRepository {

	/** Stores a new proposal. Returns false when the tenant already has a promotion for that lot. */
	boolean saveProposal(Promotion promotion);

	Optional<Promotion> find(UUID tenantId, UUID promotionId);

	/** Newest first, at most {@code limit}. */
	List<Promotion> findRecent(UUID tenantId, int limit);

	/**
	 * Replaces the promotion if its stored version is {@code updated.version() - 1}, together with the outbox
	 * event, in one transaction. Returns false when another request changed it first.
	 */
	boolean saveDecision(Promotion updated, Map<String, Object> outboxEnvelope);
}
