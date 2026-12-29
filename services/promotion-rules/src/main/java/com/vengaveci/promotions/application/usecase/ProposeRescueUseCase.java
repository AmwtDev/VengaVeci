package com.vengaveci.promotions.application.usecase;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import com.vengaveci.promotions.application.port.out.PromotionsRepository;
import com.vengaveci.promotions.domain.Promotion;
import com.vengaveci.promotions.domain.PromotionIds;
import com.vengaveci.promotions.domain.RescuePricing;

/**
 * Flow B, step 2: turns a lot at risk into a PROPOSED rescue basket for the owner to review. One promotion per
 * lot: a redelivered event, or the next day's signal for the same lot, changes nothing. The promotion is valid
 * until the end of the lot's expiry day in the store's time zone. Nothing is published here (BR-03).
 */
public class ProposeRescueUseCase {

	public static final ZoneId STORE_ZONE = ZoneId.of("America/Guayaquil");

	public enum Outcome {
		PROPOSED,
		ALREADY_PROPOSED,
		ALREADY_EXPIRED
	}

	private final PromotionsRepository repository;
	private final RescuePricing pricing;
	private final Clock clock;

	public ProposeRescueUseCase(PromotionsRepository repository, RescuePricing pricing, Clock clock) {
		this.repository = repository;
		this.pricing = pricing;
		this.clock = clock;
	}

	public Outcome propose(StockRiskSignal signal) {
		Instant now = clock.instant();
		Instant validUntil = signal.expiresOn().plusDays(1).atStartOfDay(STORE_ZONE).toInstant();
		if (!now.isBefore(validUntil)) {
			return Outcome.ALREADY_EXPIRED;
		}
		Promotion promotion = Promotion.propose(
				PromotionIds.next(now),
				signal.tenantId(),
				signal.eventId(),
				signal.lotId(),
				signal.productId(),
				signal.expiresOn(),
				signal.quantityAtRisk(),
				signal.unitCostCents(),
				pricing.price(signal.quantityAtRisk(), signal.unitCostCents()),
				now,
				validUntil);
		return repository.saveProposal(promotion) ? Outcome.PROPOSED : Outcome.ALREADY_PROPOSED;
	}
}
