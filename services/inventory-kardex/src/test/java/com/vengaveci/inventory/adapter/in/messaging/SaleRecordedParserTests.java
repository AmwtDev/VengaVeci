package com.vengaveci.inventory.adapter.in.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.inventory.application.exception.InvalidEventException;
import com.vengaveci.inventory.application.usecase.SaleRecordedEvent;

class SaleRecordedParserTests {

	private static final UUID EVENT = UUID.randomUUID();
	private static final UUID TENANT = UUID.randomUUID();
	private static final UUID SALE = UUID.randomUUID();
	private static final UUID PRODUCT = UUID.randomUUID();

	private final SaleRecordedParser parser = new SaleRecordedParser(new ObjectMapper());

	private static String envelope(String eventType, String aggregateId, String lines) {
		return """
				{"eventId":"%s","eventType":"%s","schemaVersion":1,"occurredAt":"2026-12-28T16:00:00Z",
				 "tenantId":"%s","aggregateType":"Sale","aggregateId":"%s","correlationId":"c1","causationId":null,
				 "producer":"pos-sales","payload":{"saleId":"%s","totalCents":250,"lines":%s}}
				""".formatted(EVENT, eventType, TENANT, aggregateId, SALE, lines);
	}

	@Test
	void readsTheFieldsThatChangeStock() {
		SaleRecordedEvent event = parser.parse(envelope("SaleRecorded.v1", SALE.toString(),
				"[{\"productId\":\"" + PRODUCT + "\",\"quantity\":\"2.5\",\"unitPriceCents\":100}]"));
		assertEquals(new SaleRecordedEvent(EVENT, TENANT, SALE, "c1", Instant.parse("2026-12-28T16:00:00Z"),
				List.of(new SaleRecordedEvent.Line(PRODUCT, new BigDecimal("2.500")))), event);
	}

	@Test
	void malformedEventsAreNotRetryable() {
		String good = "[{\"productId\":\"" + PRODUCT + "\",\"quantity\":\"1\"}]";
		for (String bad : List.of(
				"not json",
				"[]",
				envelope("StockReceived.v1", SALE.toString(), good),
				envelope("SaleRecorded.v1", UUID.randomUUID().toString(), good),
				envelope("SaleRecorded.v1", SALE.toString(), "[]"),
				envelope("SaleRecorded.v1", SALE.toString(), "[{\"productId\":\"nope\",\"quantity\":\"1\"}]"),
				envelope("SaleRecorded.v1", SALE.toString(), "[{\"productId\":\"" + PRODUCT + "\",\"quantity\":\"0\"}]"),
				envelope("SaleRecorded.v1", SALE.toString(),
						"[{\"productId\":\"" + PRODUCT + "\",\"quantity\":\"1.0001\"}]"))) {
			assertThrows(InvalidEventException.class, () -> parser.parse(bad), bad);
		}
	}
}
