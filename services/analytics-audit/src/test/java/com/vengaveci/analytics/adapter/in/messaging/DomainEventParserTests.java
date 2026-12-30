package com.vengaveci.analytics.adapter.in.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.analytics.application.exception.InvalidEventException;
import com.vengaveci.analytics.domain.ReceivedEvent;

class DomainEventParserTests {

	private static final UUID EVENT = UUID.randomUUID();
	private static final UUID TENANT = UUID.randomUUID();

	private final DomainEventParser parser = new DomainEventParser(new ObjectMapper());

	private static String event(String type, String occurredAt, String payload) {
		return """
				{"eventId":"%s","eventType":"%s","schemaVersion":1,"occurredAt":"%s","tenantId":"%s",
				 "aggregateType":"PickupOrder","aggregateId":"%s","correlationId":"c-1","causationId":null,
				 "producer":"storefront-orders","payload":%s}
				""".formatted(EVENT, type, occurredAt, TENANT, UUID.randomUUID(), payload);
	}

	@Test
	void readsTheEnvelopeDropsTheCustomerAndCountsTheDayInGuayaquil() {
		ReceivedEvent event = parser.parse(event("OrderPickedUp.v1", "2026-12-30T03:30:00Z",
				"{\"orderId\":\"o-1\",\"customerId\":\"kc-subject\",\"totalCents\":1065}"));

		assertEquals(EVENT, event.eventId());
		assertEquals(TENANT, event.tenantId());
		assertEquals("OrderPickedUp.v1", event.eventType());
		assertEquals("c-1", event.correlationId());
		assertEquals(LocalDate.parse("2026-12-29"), event.businessDate(), "22:30 in Guayaquil is still the 29th.");
		assertFalse(event.envelope().contains("customerId"));
		assertFalse(event.envelope().contains("kc-subject"));
		assertTrue(event.envelope().contains("\"totalCents\":1065"));
	}

	@Test
	void keepsEventTypesThatNoIndicatorReads() {
		ReceivedEvent event = parser.parse(event("StockReceived.v1", "2026-12-29T15:00:00Z", "{\"lotId\":\"l-1\"}"));
		assertEquals("StockReceived.v1", event.eventType());
	}

	@Test
	void allowsAMissingCorrelationId() {
		String value = event("PromotionPublished.v1", "2026-12-29T15:00:00Z", "{}")
				.replace("\"correlationId\":\"c-1\",", "");
		assertNull(parser.parse(value).correlationId());
	}

	@Test
	void rejectsWhatCannotBeStoredOrCounted() {
		String sale = event("SaleRecorded.v1", "2026-12-29T15:00:00Z", "{\"totalCents\":250}");
		for (String invalid : new String[] {
				"not json",
				"[]",
				sale.replace("\"eventType\":\"SaleRecorded.v1\"", "\"eventType\":\"sale recorded\""),
				sale.replace("\"schemaVersion\":1", "\"schemaVersion\":0"),
				sale.replace("\"tenantId\":\"" + TENANT + "\"", "\"tenantId\":\"tenant-a\""),
				sale.replace("2026-12-29T15:00:00Z", "yesterday"),
				sale.replace("\"producer\":\"storefront-orders\",", ""),
				sale.replace("{\"totalCents\":250}", "{\"totalCents\":\"250\"}"),
				sale.replace("{\"totalCents\":250}", "{\"totalCents\":-1}"),
				sale.replace("{\"totalCents\":250}", "null"),
				event("WasteRecorded.v1", "2026-12-29T15:00:00Z", "{\"items\":{}}"),
				event("OrderStatusChanged.v1", "2026-12-29T15:00:00Z", "{\"fromStatus\":\"CREATED\"}")}) {
			assertThrows(InvalidEventException.class, () -> parser.parse(invalid), invalid);
		}
	}
}
