package com.vengaveci.inventory.adapter.in.messaging;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.inventory.application.exception.InvalidEventException;
import com.vengaveci.inventory.domain.Quantities;

/** Reads fields of an event envelope (03 Event Catalog, section 4). Anything malformed is not retryable. */
final class EnvelopeFields {

	private EnvelopeFields() {
	}

	/** Parses the JSON and checks the event type and schema version. */
	static JsonNode envelope(ObjectMapper objectMapper, String value, String eventType) {
		JsonNode envelope;
		try {
			envelope = objectMapper.readTree(value);
		} catch (Exception exception) {
			throw new InvalidEventException("The event is not JSON.", exception);
		}
		if (envelope == null || !envelope.isObject()) {
			throw new InvalidEventException("The event is not a JSON object.");
		}
		if (!eventType.equals(text(envelope, "eventType")) || envelope.path("schemaVersion").asInt() != 1) {
			throw new InvalidEventException("The event is not " + eventType + " with schemaVersion 1.");
		}
		return envelope;
	}

	/** A decimal string with up to three places, above zero and at most {@code max}. */
	static BigDecimal quantity(JsonNode line, BigDecimal max) {
		String value = text(line, "quantity");
		try {
			BigDecimal quantity = new BigDecimal(value).setScale(Quantities.SCALE, RoundingMode.UNNECESSARY);
			if (quantity.signum() <= 0 || quantity.compareTo(max) > 0) {
				throw new InvalidEventException("A line quantity is out of range.");
			}
			return quantity;
		} catch (NullPointerException | NumberFormatException | ArithmeticException exception) {
			throw new InvalidEventException("A line quantity is not a decimal with up to three places.", exception);
		}
	}

	static UUID uuid(JsonNode node, String field) {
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

	static Instant instant(JsonNode node, String field) {
		try {
			return Instant.parse(text(node, field));
		} catch (RuntimeException exception) {
			throw new InvalidEventException(field + " is not a timestamp.", exception);
		}
	}

	static String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return value == null || value.isNull() ? null : value.asText();
	}
}
