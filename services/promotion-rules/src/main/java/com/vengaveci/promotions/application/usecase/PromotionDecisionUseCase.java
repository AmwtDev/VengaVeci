package com.vengaveci.promotions.application.usecase;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.vengaveci.promotions.application.exception.ConcurrentChangeException;
import com.vengaveci.promotions.application.exception.PromotionNotFoundException;
import com.vengaveci.promotions.application.port.out.PromotionsRepository;
import com.vengaveci.promotions.domain.Promotion;

/**
 * The owner's decisions on a rescue promotion (Flow B, steps 3 and 4). Approval and publication each write
 * their event to the outbox in the same transaction as the new state (ADR-005); rejection emits nothing.
 */
public class PromotionDecisionUseCase {

	public static final String APPROVED_EVENT = "PromotionApproved.v1";
	public static final String PUBLISHED_EVENT = "PromotionPublished.v1";
	public static final String PRODUCER = "promotion-rules";

	private final PromotionsRepository repository;
	private final Clock clock;

	public PromotionDecisionUseCase(PromotionsRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	public record Approval(UUID storeId, Long priceCents, String title, String clearanceReason) {
	}

	public Promotion approve(UUID tenantId, UUID promotionId, Approval approval, String caller,
			String correlationId) {
		Instant now = clock.instant();
		Promotion approved = load(tenantId, promotionId).approve(approval.storeId(), approval.priceCents(),
				approval.title(), approval.clearanceReason(), caller, now);
		Map<String, Object> payload = basePayload(approved);
		payload.put("approvedAt", now.toString());
		return save(approved, envelope(APPROVED_EVENT, approved, payload, now, correlationId));
	}

	public Promotion reject(UUID tenantId, UUID promotionId, String reason, String caller) {
		Promotion rejected = load(tenantId, promotionId).reject(reason, caller, clock.instant());
		return save(rejected, null);
	}

	public Promotion publish(UUID tenantId, UUID promotionId, String caller, String correlationId) {
		Instant now = clock.instant();
		Promotion published = load(tenantId, promotionId).publish(caller, now);
		Map<String, Object> payload = basePayload(published);
		payload.put("publishedAt", now.toString());
		return save(published, envelope(PUBLISHED_EVENT, published, payload, now, correlationId));
	}

	private Promotion load(UUID tenantId, UUID promotionId) {
		return repository.find(tenantId, promotionId).orElseThrow(PromotionNotFoundException::new);
	}

	private Promotion save(Promotion updated, Map<String, Object> envelope) {
		if (!repository.saveDecision(updated, envelope)) {
			throw new ConcurrentChangeException();
		}
		return updated;
	}

	/** The fields of 03 Event Catalog, section 6, shared by both events. */
	static Map<String, Object> basePayload(Promotion promotion) {
		Map<String, Object> item = new LinkedHashMap<>();
		item.put("productId", promotion.productId().toString());
		item.put("quantity", promotion.quantity().toPlainString());
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("promotionId", promotion.id().toString());
		payload.put("storeId", promotion.storeId().toString());
		payload.put("title", promotion.title());
		payload.put("items", List.of(item));
		payload.put("priceCents", promotion.priceCents());
		payload.put("minimumMarginCents", promotion.minimumMarginCents());
		payload.put("minimumPriceCents", promotion.minimumPriceCents());
		payload.put("clearance", promotion.clearanceReason() != null);
		payload.put("lotId", promotion.lotId().toString());
		payload.put("validFrom", promotion.validFrom().toString());
		payload.put("validUntil", promotion.validUntil().toString());
		payload.put("pickupOnly", true);
		return payload;
	}

	static Map<String, Object> envelope(String eventType, Promotion promotion, Map<String, Object> payload,
			Instant now, String correlationId) {
		Map<String, Object> envelope = new LinkedHashMap<>();
		envelope.put("eventId", UUID.randomUUID().toString());
		envelope.put("eventType", eventType);
		envelope.put("schemaVersion", 1);
		envelope.put("occurredAt", now.toString());
		envelope.put("tenantId", promotion.tenantId().toString());
		envelope.put("aggregateType", "Promotion");
		envelope.put("aggregateId", promotion.id().toString());
		envelope.put("correlationId", correlationId);
		envelope.put("causationId", promotion.sourceEventId().toString());
		envelope.put("producer", PRODUCER);
		envelope.put("payload", payload);
		return envelope;
	}
}
