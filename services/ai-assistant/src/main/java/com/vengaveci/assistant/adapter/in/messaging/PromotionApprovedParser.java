package com.vengaveci.assistant.adapter.in.messaging;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Reads PromotionApproved.v1 from Promotion Rules (AM-75): the lot, the promotion and the approved price. */
final class PromotionApprovedParser {

	static final String EVENT_TYPE = "PromotionApproved.v1";
	private static final long MAX_PRICE_CENTS = 100_000_000_000L;

	private final ObjectMapper objectMapper;

	PromotionApprovedParser(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	Approved parse(String value) {
		JsonNode envelope = EventJson.envelope(objectMapper, value, EVENT_TYPE);
		JsonNode payload = envelope.path("payload");
		return new Approved(
				EventJson.uuid(envelope, "tenantId"),
				EventJson.uuid(payload, "lotId"),
				EventJson.uuid(payload, "promotionId"),
				EventJson.cents(payload, "priceCents", MAX_PRICE_CENTS),
				payload.hasNonNull("approvedAt") ? EventJson.instant(payload, "approvedAt")
						: EventJson.instant(envelope, "occurredAt"));
	}

	record Approved(UUID tenantId, UUID lotId, UUID promotionId, long priceCents, Instant approvedAt) {
	}
}
