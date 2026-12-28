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
import com.vengaveci.inventory.application.usecase.WasteRecordedEvent;

class WasteRecordedParserTests {

	private static final UUID EVENT = UUID.randomUUID();
	private static final UUID TENANT = UUID.randomUUID();
	private static final UUID WASTE = UUID.randomUUID();
	private static final UUID PRODUCT = UUID.randomUUID();

	private final WasteRecordedParser parser = new WasteRecordedParser(new ObjectMapper());

	private static String envelope(String eventType, String aggregateId, String items) {
		return """
				{"eventId":"%s","eventType":"%s","schemaVersion":1,"occurredAt":"2026-12-28T21:00:00Z",
				 "tenantId":"%s","aggregateType":"WasteRecord","aggregateId":"%s","correlationId":"c1",
				 "causationId":null,"producer":"expenses-waste",
				 "payload":{"wasteId":"%s","storeId":null,"occurredAt":"2026-12-28T15:00:00Z","items":%s}}
				""".formatted(EVENT, eventType, TENANT, aggregateId, WASTE, items);
	}

	private static String item(String productId, String quantity) {
		return "{\"lineNumber\":1,\"productId\":\"" + productId + "\",\"quantity\":\"" + quantity
				+ "\",\"reason\":\"EXPIRED\"}";
	}

	@Test
	void readsTheFieldsThatChangeStockAndTheTimeTheWasteHappened() {
		WasteRecordedEvent event = parser.parse(envelope("WasteRecorded.v1", WASTE.toString(),
				"[" + item(PRODUCT.toString(), "3.000") + "]"));
		assertEquals(new WasteRecordedEvent(EVENT, TENANT, WASTE, "c1", Instant.parse("2026-12-28T15:00:00Z"),
				List.of(new WasteRecordedEvent.Item(PRODUCT, new BigDecimal("3.000")))), event);
	}

	@Test
	void malformedEventsAreNotRetryable() {
		String good = "[" + item(PRODUCT.toString(), "1") + "]";
		for (String bad : List.of(
				"not json",
				envelope("SaleRecorded.v1", WASTE.toString(), good),
				envelope("WasteRecorded.v1", UUID.randomUUID().toString(), good),
				envelope("WasteRecorded.v1", WASTE.toString(), "[]"),
				envelope("WasteRecorded.v1", WASTE.toString(), "[" + item("nope", "1") + "]"),
				envelope("WasteRecorded.v1", WASTE.toString(), "[" + item(PRODUCT.toString(), "0") + "]"),
				envelope("WasteRecorded.v1", WASTE.toString(), "[" + item(PRODUCT.toString(), "1000000.001") + "]"),
				envelope("WasteRecorded.v1", WASTE.toString(), "[" + item(PRODUCT.toString(), "1.0001") + "]"))) {
			assertThrows(InvalidEventException.class, () -> parser.parse(bad), bad);
		}
	}
}
