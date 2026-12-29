package com.vengaveci.promotions.application.usecase;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.vengaveci.promotions.application.exception.PromotionNotFoundException;
import com.vengaveci.promotions.application.port.out.PromotionsRepository;
import com.vengaveci.promotions.domain.Promotion;
import com.vengaveci.promotions.domain.PromotionStatus;

/** Reads the tenant's promotions; the status filter uses the status at the time of the read. */
public class PromotionQueryUseCase {

	public static final int MAX_RESULTS = 100;

	private final PromotionsRepository repository;
	private final Clock clock;

	public PromotionQueryUseCase(PromotionsRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	public Instant now() {
		return clock.instant();
	}

	/** The newest {@value #MAX_RESULTS} promotions, optionally only those in {@code status}. */
	public List<Promotion> list(UUID tenantId, PromotionStatus status) {
		Instant now = clock.instant();
		return repository.findRecent(tenantId, MAX_RESULTS).stream()
				.filter(promotion -> status == null || promotion.statusAt(now) == status)
				.toList();
	}

	public Promotion get(UUID tenantId, UUID promotionId) {
		return repository.find(tenantId, promotionId).orElseThrow(PromotionNotFoundException::new);
	}
}
