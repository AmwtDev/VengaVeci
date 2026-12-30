package com.vengaveci.promotions.application.usecase;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.promotions.application.port.out.PromotionsRepository;
import com.vengaveci.promotions.domain.Promotion;

/** Keeps promotions per tenant, with the same lot and version rules as the DynamoDB adapter. */
class InMemoryPromotions implements PromotionsRepository {

	final Map<String, Promotion> promotions = new HashMap<>();
	final Map<String, UUID> lots = new HashMap<>();
	final List<Map<String, Object>> outbox = new ArrayList<>();
	boolean failNextDecision;

	@Override
	public boolean saveProposal(Promotion promotion) {
		String lotKey = promotion.tenantId() + "|" + promotion.lotId();
		if (lots.containsKey(lotKey)) {
			return false;
		}
		lots.put(lotKey, promotion.id());
		promotions.put(key(promotion.tenantId(), promotion.id()), promotion);
		return true;
	}

	@Override
	public Optional<Promotion> find(UUID tenantId, UUID promotionId) {
		return Optional.ofNullable(promotions.get(key(tenantId, promotionId)));
	}

	@Override
	public List<Promotion> findRecent(UUID tenantId, int limit) {
		return promotions.values().stream()
				.filter(promotion -> promotion.tenantId().equals(tenantId))
				.sorted(Comparator.comparing((Promotion promotion) -> promotion.id().toString()).reversed())
				.limit(limit)
				.toList();
	}

	@Override
	public boolean saveDecision(Promotion updated, Map<String, Object> outboxEnvelope) {
		Promotion stored = promotions.get(key(updated.tenantId(), updated.id()));
		if (failNextDecision || stored == null || stored.version() != updated.version() - 1) {
			failNextDecision = false;
			return false;
		}
		promotions.put(key(updated.tenantId(), updated.id()), updated);
		if (outboxEnvelope != null) {
			outbox.add(outboxEnvelope);
		}
		return true;
	}

	private static String key(UUID tenantId, UUID promotionId) {
		return tenantId + "|" + promotionId;
	}
}
