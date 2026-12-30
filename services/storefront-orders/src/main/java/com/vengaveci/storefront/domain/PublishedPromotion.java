package com.vengaveci.storefront.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The storefront's copy of a published rescue promotion (CQRS projection of PromotionPublished.v1). A basket is
 * taken by at most one open order; {@code orderId} names it.
 */
public record PublishedPromotion(
		UUID promotionId,
		UUID tenantId,
		UUID storeId,
		String title,
		List<Item> items,
		long priceCents,
		Instant validFrom,
		Instant validUntil,
		Instant publishedAt,
		UUID orderId) {

	public PublishedPromotion {
		items = List.copyOf(items);
	}

	/** Customers can order it: its validity has started and not ended, and no open order holds it. */
	public boolean availableAt(Instant now) {
		return orderId == null && !now.isBefore(validFrom) && now.isBefore(validUntil);
	}

	public record Item(UUID productId, BigDecimal quantity) {
	}
}
