package com.vengaveci.promotions.adapter.in.messaging;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.promotions.application.exception.InvalidEventException;
import com.vengaveci.promotions.application.usecase.StockRiskSignal;

/**
 * Reads a StockRiskDetected.v1 envelope from Inventory (AM-74). The tenant comes from the envelope that Inventory
 * wrote, never from the payload. Anything malformed is not retryable.
 */
final class StockRiskDetectedParser {

	static final String EVENT_TYPE = "StockRiskDetected.v1";
	private static final BigDecimal MAX_QUANTITY = new BigDecimal("1000000");
	private static final long MAX_UNIT_COST_CENTS = 100_000_000L;

	private final ObjectMapper objectMapper;

	StockRiskDetectedParser(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	StockRiskSignal parse(String value) {
		JsonNode envelope;
		try {
			envelope = objectMapper.readTree(value);
		} catch (Exception exception) {
			throw new InvalidEventException("The event is not JSON.", exception);
		}
		if (envelope == null || !envelope.isObject()) {
			throw new InvalidEventException("The event is not a JSON object.");
		}
		if (!EVENT_TYPE.equals(text(envelope, "eventType")) || envelope.path("schemaVersion").asInt() != 1) {
			throw new InvalidEventException("The event is not " + EVENT_TYPE + " with schemaVersion 1.");
		}
		JsonNode payload = envelope.path("payload");
		UUID lotId = uuid(payload, "lotId");
		if (!lotId.toString().equals(text(envelope, "aggregateId"))) {
			throw new InvalidEventException("aggregateId does not match the lot.");
		}
		return new StockRiskSignal(
				uuid(envelope, "eventId"),
				uuid(envelope, "tenantId"),
				lotId,
				uuid(payload, "productId"),
				date(payload, "expiresOn"),
				quantity(payload, "quantityAtRisk"),
				unitCost(payload),
				text(envelope, "correlationId") == null ? "" : text(envelope, "correlationId"));
	}

	private static BigDecimal quantity(JsonNode node, String field) {
		String value = text(node, field);
		try {
			BigDecimal quantity = new BigDecimal(value).setScale(3, RoundingMode.UNNECESSARY);
			if (quantity.signum() <= 0 || quantity.compareTo(MAX_QUANTITY) > 0) {
				throw new InvalidEventException(field + " is out of range.");
			}
			return quantity;
		} catch (NullPointerException | NumberFormatException | ArithmeticException exception) {
			throw new InvalidEventException(field + " is not a decimal with up to three places.", exception);
		}
	}

	private static long unitCost(JsonNode payload) {
		JsonNode value = payload.get("unitCostCents");
		if (value == null || !value.canConvertToLong() || !value.isIntegralNumber()
				|| value.asLong() < 0 || value.asLong() > MAX_UNIT_COST_CENTS) {
			throw new InvalidEventException("unitCostCents is not a whole number of cents in range.");
		}
		return value.asLong();
	}

	private static LocalDate date(JsonNode node, String field) {
		try {
			return LocalDate.parse(text(node, field));
		} catch (RuntimeException exception) {
			throw new InvalidEventException(field + " is not a date.", exception);
		}
	}

	private static UUID uuid(JsonNode node, String field) {
		String value = text(node, field);
		try {
			UUID parsed = UUID.fromString(value);
			if (!parsed.toString().equalsIgnoreCase(value)) {
				throw new InvalidEventException(field + " is not a UUID.");
			}
			return parsed;
		} catch (NullPointerException | IllegalArgumentException exception) {
			throw new InvalidEventException(field + " is not a UUID.", exception);
		}
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return value == null || value.isNull() ? null : value.asText();
	}
}
