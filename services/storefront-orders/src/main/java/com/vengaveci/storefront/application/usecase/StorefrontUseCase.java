package com.vengaveci.storefront.application.usecase;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.storefront.application.port.out.PromotionProjection;
import com.vengaveci.storefront.domain.PublishedPromotion;

/** The public portal reads (S7-02): projected promotions that a customer can order right now. */
@Service
public class StorefrontUseCase {

	private final PromotionProjection promotions;
	private final Clock clock;

	public StorefrontUseCase(PromotionProjection promotions, Clock clock) {
		this.promotions = promotions;
		this.clock = clock;
	}

	/** Records a published promotion once per event id. Returns false for a duplicate event. */
	@Transactional
	public boolean project(UUID eventId, String eventType, PublishedPromotion promotion) {
		return promotions.apply(eventId, eventType, promotion);
	}

	@Transactional(readOnly = true)
	public List<PublishedPromotion> availablePromotions(UUID storeId) {
		Instant now = clock.instant();
		return promotions.findCurrentByStore(storeId, now).stream()
				.filter(promotion -> promotion.availableAt(now))
				.toList();
	}
}
