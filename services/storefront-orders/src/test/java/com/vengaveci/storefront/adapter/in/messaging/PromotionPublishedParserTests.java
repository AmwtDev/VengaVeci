package com.vengaveci.storefront.adapter.in.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.storefront.application.exception.InvalidEventException;
import com.vengaveci.storefront.domain.PublishedPromotion;

class PromotionPublishedParserTests {

	private static final UUID EVENT = UUID.randomUUID();
	private static final UUID TENANT = UUID.randomUUID();
	private static final UUID PROMOTION = UUID.randomUUID();
	private static final UUID STORE = UUID.randomUUID();
	private static final UUID PRODUCT = UUID.randomUUID();

	private final PromotionPublishedParser parser = new PromotionPublishedParser(new ObjectMapper());

	/** The payload as Promotion Rules writes it (AM-75). */
	static String event(String aggregateId, String price, String quantity, String validUntil) {
		return """
				{"eventId":"%s","eventType":"PromotionPublished.v1","schemaVersion":1,
				 "occurredAt":"2026-12-29T15:00:00Z","tenantId":"%s","aggregateType":"Promotion","aggregateId":"%s",
				 "correlationId":"c1","causationId":"%s","producer":"promotion-rules",
				 "payload":{"promotionId":"%s","storeId":"%s","title":"Leche de rescate",
				  "items":[{"productId":"%s","quantity":%s}],"priceCents":%s,"minimumMarginCents":70,
				  "minimumPriceCents":764,"clearance":false,"lotId":"%s","validFrom":"2026-12-29T14:00:00Z",
				  "validUntil":"%s","pickupOnly":true,"publishedAt":"2026-12-29T15:00:00Z"}}
				""".formatted(EVENT, TENANT, aggregateId, UUID.randomUUID(), PROMOTION, STORE, PRODUCT, quantity, price,
				UUID.randomUUID(), validUntil);
	}

	@Test
	void readsThePublishedPromotion() {
		PromotionPublishedParser.Parsed parsed = parser.parse(event(PROMOTION.toString(), "765", "\"7.714\"",
				"2026-12-31T05:00:00Z"));
		PublishedPromotion promotion = parsed.promotion();
		assertEquals(EVENT, parsed.eventId());
		assertEquals(TENANT, promotion.tenantId());
		assertEquals(STORE, promotion.storeId());
		assertEquals("Leche de rescate", promotion.title());
		assertEquals(765, promotion.priceCents());
		assertEquals(new BigDecimal("7.714"), promotion.items().get(0).quantity());
		assertEquals(Instant.parse("2026-12-31T05:00:00Z"), promotion.validUntil());
		assertEquals(null, promotion.orderId());
	}

	@Test
	void malformedEventsAreNotRetryable() {
		String id = PROMOTION.toString();
		for (String bad : new String[] {
				"not json",
				event(UUID.randomUUID().toString(), "765", "\"1\"", "2026-12-31T05:00:00Z"),
				event(id, "0", "\"1\"", "2026-12-31T05:00:00Z"),
				event(id, "7.5", "\"1\"", "2026-12-31T05:00:00Z"),
				event(id, "765", "\"0\"", "2026-12-31T05:00:00Z"),
				event(id, "765", "\"1\"", "2026-12-29T13:00:00Z"),
				event(id, "765", "\"1\"", "mañana")}) {
			assertThrows(InvalidEventException.class, () -> parser.parse(bad), bad);
		}
	}
}
