package com.vengaveci.storefront.application.port.out;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.vengaveci.storefront.domain.PublishedPromotion;

/** The storefront's projection of published promotions, across tenants (the portal is a public marketplace). */
public interface PromotionProjection {

	/**
	 * Records the event id and stores the promotion, both in the caller's transaction. Returns false when the event
	 * was already applied.
	 */
	boolean apply(UUID eventId, String eventType, PublishedPromotion promotion);

	/** Promotions of a store whose validity has not ended, oldest first; the caller filters what is available. */
	List<PublishedPromotion> findCurrentByStore(UUID storeId, Instant now);

	/** Locks and returns the promotions that exist, by id, for the order being placed. */
	Map<UUID, PublishedPromotion> lockForOrder(Collection<UUID> promotionIds);

	void assignToOrder(Collection<UUID> promotionIds, UUID orderId);

	/** Frees the baskets of a cancelled order. */
	void releaseOrder(UUID orderId);
}
