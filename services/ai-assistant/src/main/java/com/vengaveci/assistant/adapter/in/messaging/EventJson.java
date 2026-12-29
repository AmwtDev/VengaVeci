package com.vengaveci.assistant.adapter.in.messaging;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.application.exception.InvalidEventException;

/** Strict readers for the Event Catalog envelope. Anything malformed is not retryable. */
final class EventJson {

	private EventJson() {
	}

	static JsonNode envelope(ObjectMapper objectMapper, String value, String eventType) {
		JsonNode envelope;
		try {
			envelope = value == null ? null : objectMapper.readTree(value);
		} catch (Exception exception) {
			throw new InvalidEventException("The event is not JSON.", exception);
		}
		if (envelope == null || !envelope.isObject()) {
			throw new InvalidEventException("The event is not a JSON object.");
		}
		if (!eventType.equals(text(envelope, "eventType")) || envelope.path("schemaVersion").asInt() != 1) {
			throw new InvalidEventException("The event is not " + eventType + " with schemaVersion 1.");
		}
		if (!envelope.path("payload").isObject()) {
			throw new InvalidEventException("The payload is missing.");
		}
		return envelope;
	}

	static String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return value == null || value.isNull() ? null : value.asText();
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

	static LocalDate date(JsonNode node, String field) {
		try {
			return LocalDate.parse(text(node, field));
		} catch (RuntimeException exception) {
			throw new InvalidEventException(field + " is not a date.", exception);
		}
	}

	static Instant instant(JsonNode node, String field) {
		try {
			return Instant.parse(text(node, field));
		} catch (RuntimeException exception) {
			throw new InvalidEventException(field + " is not an instant.", exception);
		}
	}

	static BigDecimal decimal(JsonNode node, String field, BigDecimal max, boolean positive) {
		try {
			BigDecimal value = new BigDecimal(text(node, field)).setScale(3, RoundingMode.UNNECESSARY);
			if ((positive ? value.signum() <= 0 : value.signum() < 0) || value.compareTo(max) > 0) {
				throw new InvalidEventException(field + " is out of range.");
			}
			return value;
		} catch (NullPointerException | NumberFormatException | ArithmeticException exception) {
			throw new InvalidEventException(field + " is not a decimal with up to three places.", exception);
		}
	}

	static long cents(JsonNode node, String field, long max) {
		JsonNode value = node.get(field);
		if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()
				|| value.asLong() < 0 || value.asLong() > max) {
			throw new InvalidEventException(field + " is not a whole number of cents in range.");
		}
		return value.asLong();
	}

	static int whole(JsonNode node, String field, int min, int max) {
		JsonNode value = node.get(field);
		if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()
				|| value.asInt() < min || value.asInt() > max) {
			throw new InvalidEventException(field + " is not a whole number in range.");
		}
		return value.asInt();
	}
}
