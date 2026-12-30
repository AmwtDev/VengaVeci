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
import com.vengaveci.inventory.application.usecase.SaleRecordedEvent;

/** Reads a SaleRecorded.v1 envelope (03 Event Catalog, section 4). Anything malformed is not retryable. */
final class SaleRecordedParser {

	private static final BigDecimal MAX_LINE_QUANTITY = new BigDecimal("10000");

	private final ObjectMapper objectMapper;

	SaleRecordedParser(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	SaleRecordedEvent parse(String value) {
		JsonNode envelope = EnvelopeFields.envelope(objectMapper, value, "SaleRecorded.v1");
		JsonNode payload = envelope.path("payload");
		JsonNode lines = payload.path("lines");
		if (!lines.isArray() || lines.isEmpty()) {
			throw new InvalidEventException("The sale has no lines.");
		}
		List<SaleRecordedEvent.Line> parsed = new ArrayList<>();
		for (JsonNode line : lines) {
			parsed.add(new SaleRecordedEvent.Line(uuid(line, "productId"), quantity(line, MAX_LINE_QUANTITY)));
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
}
