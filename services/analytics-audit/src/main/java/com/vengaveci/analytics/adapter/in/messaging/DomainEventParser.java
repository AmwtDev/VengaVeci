package com.vengaveci.analytics.adapter.in.messaging;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vengaveci.analytics.application.exception.InvalidEventException;
import com.vengaveci.analytics.domain.ReceivedEvent;

/**
 * Reads any domain event in the envelope of the 03 Event Catalog, section 2. Events that feed the indicators must
 * carry the payload fields the read model sums; any other event type is kept in the audit trail as it is. Personal
 * fields that analytics does not need are removed before anything is stored or archived.
 */
final class DomainEventParser {

	private static final Pattern EVENT_TYPE = Pattern.compile("^[A-Z][A-Za-z]{1,50}\\.v[1-9][0-9]?$");
	/** The Keycloak subject of a customer: not needed for any indicator (01 Data Model by Service, 3.10). */
	private static final Set<String> PERSONAL_FIELDS = Set.of("customerId");

	private final ObjectMapper objectMapper;

	DomainEventParser(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	ReceivedEvent parse(String value) {
		JsonNode root;
		try {
			root = value == null ? null : objectMapper.readTree(value);
		} catch (JsonProcessingException exception) {
			throw new InvalidEventException("The event is not valid JSON.", exception);
		}
		if (root == null || !root.isObject()) {
			throw new InvalidEventException("The event is not a JSON object.");
		}
		String eventType = text(root, "eventType", 60);
		if (!EVENT_TYPE.matcher(eventType).matches()) {
			throw new InvalidEventException("The eventType is not a versioned event name.");
		}
		JsonNode version = root.get("schemaVersion");
		if (version == null || !version.canConvertToInt() || !version.isIntegralNumber() || version.asInt() < 1) {
			throw new InvalidEventException("The schemaVersion is missing or invalid.");
		}
		JsonNode payload = root.get("payload");
		if (payload == null || !payload.isObject()) {
			throw new InvalidEventException("The payload is missing.");
		}
		checkIndicatorFields(eventType, payload);
		PERSONAL_FIELDS.forEach(((ObjectNode) payload)::remove);
		JsonNode correlation = root.get("correlationId");
		String correlationId = correlation == null || correlation.isNull() ? null : text(root, "correlationId", 200);
		try {
			return new ReceivedEvent(
					uuid(root, "eventId"),
					uuid(root, "tenantId"),
					eventType,
					version.asInt(),
					text(root, "aggregateType", 60),
					text(root, "aggregateId", 100),
					text(root, "producer", 60),
					correlationId,
					instant(root, "occurredAt"),
					objectMapper.writeValueAsString(root));
		} catch (JsonProcessingException exception) {
			throw new InvalidEventException("The event cannot be written back.", exception);
		}
	}

	private static void checkIndicatorFields(String eventType, JsonNode payload) {
		switch (eventType) {
			case "SaleRecorded.v1", "OrderCreated.v1", "OrderPickedUp.v1" -> cents(payload, "totalCents");
			case "WasteRecorded.v1" -> {
				if (!payload.path("items").isArray()) {
					throw new InvalidEventException("A WasteRecorded.v1 payload needs its items.");
				}
			}
			case "OrderStatusChanged.v1" -> text(payload, "toStatus", 20);
			default -> {
				// Kept in the trail; no indicator reads it.
			}
		}
	}

	private static void cents(JsonNode node, String field) {
		JsonNode value = node.get(field);
		if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() < 0) {
			throw new InvalidEventException("The " + field + " is missing or invalid.");
		}
	}

	private static String text(JsonNode node, String field, int maxLength) {
		JsonNode value = node.get(field);
		if (value == null || !value.isTextual() || value.asText().isBlank() || value.asText().length() > maxLength) {
			throw new InvalidEventException("The " + field + " is missing or invalid.");
		}
		return value.asText();
	}

	private static UUID uuid(JsonNode node, String field) {
		String value = text(node, field, 36);
		try {
			return UUID.fromString(value);
		} catch (IllegalArgumentException exception) {
			throw new InvalidEventException("The " + field + " is not a UUID.", exception);
		}
	}

	private static Instant instant(JsonNode node, String field) {
		String value = text(node, field, 40);
		try {
			return Instant.parse(value);
		} catch (DateTimeParseException exception) {
			throw new InvalidEventException("The " + field + " is not an instant.", exception);
		}
	}
}
