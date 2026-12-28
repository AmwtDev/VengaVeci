package com.vengaveci.inventory.adapter.in.messaging;

import static com.vengaveci.inventory.adapter.in.messaging.EnvelopeFields.instant;
import static com.vengaveci.inventory.adapter.in.messaging.EnvelopeFields.quantity;
import static com.vengaveci.inventory.adapter.in.messaging.EnvelopeFields.text;
import static com.vengaveci.inventory.adapter.in.messaging.EnvelopeFields.uuid;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.inventory.application.exception.InvalidEventException;
import com.vengaveci.inventory.application.usecase.WasteRecordedEvent;

/**
 * Reads a WasteRecorded.v1 envelope from Expenses and Waste (AM-67). The movement takes the time the waste
 * happened ({@code payload.occurredAt}), not the time it was recorded. Anything malformed is not retryable.
 */
final class WasteRecordedParser {

	private static final BigDecimal MAX_ITEM_QUANTITY = new BigDecimal("1000000");
	private static final int MAX_ITEMS = 100;

	private final ObjectMapper objectMapper;

	WasteRecordedParser(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	WasteRecordedEvent parse(String value) {
		JsonNode envelope = EnvelopeFields.envelope(objectMapper, value, "WasteRecorded.v1");
		JsonNode payload = envelope.path("payload");
		JsonNode items = payload.path("items");
		if (!items.isArray() || items.isEmpty() || items.size() > MAX_ITEMS) {
			throw new InvalidEventException("The waste record has no items or too many.");
		}
		List<WasteRecordedEvent.Item> parsed = new ArrayList<>();
		for (JsonNode item : items) {
			parsed.add(new WasteRecordedEvent.Item(uuid(item, "productId"), quantity(item, MAX_ITEM_QUANTITY)));
		}
		UUID wasteId = uuid(payload, "wasteId");
		if (!wasteId.toString().equals(text(envelope, "aggregateId"))) {
			throw new InvalidEventException("aggregateId does not match the waste record.");
		}
		return new WasteRecordedEvent(
				uuid(envelope, "eventId"),
				uuid(envelope, "tenantId"),
				wasteId,
				text(envelope, "correlationId") == null ? "" : text(envelope, "correlationId"),
				instant(payload, "occurredAt"),
				parsed);
	}
}
