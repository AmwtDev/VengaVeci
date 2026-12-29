package com.vengaveci.storefront.adapter.in.messaging;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.storefront.application.exception.InvalidEventException;
import com.vengaveci.storefront.domain.PublishedPromotion;

/**
 * Reads PromotionPublished.v1 from Promotion Rules (AM-75; 03 Event Catalog, section 6). The tenant comes from the
 * envelope. Anything malformed is not retryable.
 */
final class PromotionPublishedParser {

	static final String EVENT_TYPE = "PromotionPublished.v1";
	private static final int MAX_ITEMS = 50;
	private static final int MAX_TITLE = 80;
	private static final long MAX_PRICE_CENTS = 100_000_000L;
	private static final BigDecimal MAX_QUANTITY = new BigDecimal("1000000");

	private final ObjectMapper objectMapper;

	PromotionPublishedParser(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	record Parsed(UUID eventId, PublishedPromotion promotion) {
	}

	Parsed parse(String value) {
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
		UUID promotionId = uuid(payload, "promotionId");
		if (!promotionId.toString().equals(text(envelope, "aggregateId"))) {
			throw new InvalidEventException("aggregateId does not match the promotion.");
		}
		String title = text(payload, "title");
		if (title == null || title.isBlank() || title.length() > MAX_TITLE) {
			throw new InvalidEventException("title is missing or too long.");
		}
		JsonNode items = payload.path("items");
		if (!items.isArray() || items.isEmpty() || items.size() > MAX_ITEMS) {
			throw new InvalidEventException("The promotion has no items or too many.");
		}
		List<PublishedPromotion.Item> parsed = new ArrayList<>();
		for (JsonNode item : items) {
			parsed.add(new PublishedPromotion.Item(uuid(item, "productId"), quantity(item)));
		}
		JsonNode price = payload.get("priceCents");
		if (price == null || !price.isIntegralNumber() || price.asLong() <= 0 || price.asLong() > MAX_PRICE_CENTS) {
			throw new InvalidEventException("priceCents is not a positive whole number of cents.");
		}
		Instant validFrom = instant(payload, "validFrom");
		Instant validUntil = instant(payload, "validUntil");
		if (!validUntil.isAfter(validFrom)) {
			throw new InvalidEventException("validUntil is not after validFrom.");
		}
		Instant publishedAt = payload.hasNonNull("publishedAt")
				? instant(payload, "publishedAt")
				: instant(envelope, "occurredAt");
		return new Parsed(uuid(envelope, "eventId"), new PublishedPromotion(promotionId, uuid(envelope, "tenantId"),
				uuid(payload, "storeId"), title.strip(), parsed, price.asLong(), validFrom, validUntil, publishedAt,
				null));
	}

	private static BigDecimal quantity(JsonNode item) {
		String value = text(item, "quantity");
		try {
			BigDecimal quantity = new BigDecimal(value).setScale(3, RoundingMode.UNNECESSARY);
			if (quantity.signum() <= 0 || quantity.compareTo(MAX_QUANTITY) > 0) {
				throw new InvalidEventException("An item quantity is out of range.");
			}
			return quantity;
		} catch (NullPointerException | NumberFormatException | ArithmeticException exception) {
			throw new InvalidEventException("An item quantity is not a decimal with up to three places.", exception);
		}
	}

	private static Instant instant(JsonNode node, String field) {
		try {
			return Instant.parse(text(node, field));
		} catch (RuntimeException exception) {
			throw new InvalidEventException(field + " is not a timestamp.", exception);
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
