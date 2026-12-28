package com.vengaveci.inventory.adapter.in.messaging;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.inventory.application.exception.InvalidEventException;
import com.vengaveci.inventory.application.usecase.SaleRecordedEvent;
import com.vengaveci.inventory.domain.Quantities;

/** Reads a SaleRecorded.v1 envelope (03 Event Catalog, section 4). Anything malformed is not retryable. */
final class SaleRecordedParser {

	private static final BigDecimal MAX_LINE_QUANTITY = new BigDecimal("10000");

	private final ObjectMapper objectMapper;

	SaleRecordedParser(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	SaleRecordedEvent parse(String value) {
		JsonNode envelope;
		try {
			envelope = objectMapper.readTree(value);
		} catch (Exception exception) {
			throw new InvalidEventException("The event is not JSON.", exception);
		}
		if (envelope == null || !envelope.isObject()) {
			throw new InvalidEventException("The event is not a JSON object.");
		}
		if (!"SaleRecorded.v1".equals(text(envelope, "eventType")) || envelope.path("schemaVersion").asInt() != 1) {
			throw new InvalidEventException("The event is not SaleRecorded.v1 with schemaVersion 1.");
		}
		JsonNode payload = envelope.path("payload");
		JsonNode lines = payload.path("lines");
		if (!lines.isArray() || lines.isEmpty()) {
			throw new InvalidEventException("The sale has no lines.");
		}
		List<SaleRecordedEvent.Line> parsed = new ArrayList<>();
		for (JsonNode line : lines) {
			parsed.add(new SaleRecordedEvent.Line(uuid(line, "productId"), quantity(line)));
		}
		UUID saleId = uuid(payload, "saleId");
		if (!saleId.toString().equals(text(envelope, "aggregateId"))) {
			throw new InvalidEventException("aggregateId does not match the sale.");
		}
		return new SaleRecordedEvent(
				uuid(envelope, "eventId"),
				uuid(envelope, "tenantId"),
				saleId,
				text(envelope, "correlationId") == null ? "" : text(envelope, "correlationId"),
				instant(envelope, "occurredAt"),
				parsed);
	}

	private static BigDecimal quantity(JsonNode line) {
		String value = text(line, "quantity");
		try {
			BigDecimal quantity = new BigDecimal(value).setScale(Quantities.SCALE, RoundingMode.UNNECESSARY);
			if (quantity.signum() <= 0 || quantity.compareTo(MAX_LINE_QUANTITY) > 0) {
				throw new InvalidEventException("A line quantity is out of range.");
			}
			return quantity;
		} catch (NullPointerException | NumberFormatException | ArithmeticException exception) {
			throw new InvalidEventException("A line quantity is not a decimal with up to three places.", exception);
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

	private static Instant instant(JsonNode node, String field) {
		try {
			return Instant.parse(text(node, field));
		} catch (RuntimeException exception) {
			throw new InvalidEventException(field + " is not a timestamp.", exception);
		}
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return value == null || value.isNull() ? null : value.asText();
	}
}
