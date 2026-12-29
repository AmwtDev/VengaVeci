package com.vengaveci.assistant.adapter.in.messaging;

import java.math.BigDecimal;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.application.exception.InvalidEventException;
import com.vengaveci.assistant.domain.RiskSignal;

/** Reads StockRiskDetected.v1 from Inventory (AM-74). The tenant is the envelope's, never the payload's. */
final class StockRiskDetectedParser {

	static final String EVENT_TYPE = "StockRiskDetected.v1";
	private static final BigDecimal MAX_QUANTITY = new BigDecimal("1000000");
	private static final long MAX_UNIT_COST_CENTS = 100_000_000L;

	private final ObjectMapper objectMapper;

	StockRiskDetectedParser(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	RiskSignal parse(String value) {
		JsonNode envelope = EventJson.envelope(objectMapper, value, EVENT_TYPE);
		JsonNode payload = envelope.path("payload");
		UUID lotId = EventJson.uuid(payload, "lotId");
		if (!lotId.toString().equals(EventJson.text(envelope, "aggregateId"))) {
			throw new InvalidEventException("aggregateId does not match the lot.");
		}
		return new RiskSignal(
				EventJson.uuid(envelope, "eventId"),
				EventJson.uuid(envelope, "tenantId"),
				lotId,
				EventJson.uuid(payload, "productId"),
				EventJson.date(payload, "expiresOn"),
				EventJson.whole(payload, "daysToExpiry", -3650, 3650),
				EventJson.decimal(payload, "quantityAtRisk", MAX_QUANTITY, true),
				EventJson.decimal(payload, "averageDailySales", MAX_QUANTITY, false),
				EventJson.cents(payload, "unitCostCents", MAX_UNIT_COST_CENTS),
				EventJson.text(envelope, "correlationId"));
	}
}
