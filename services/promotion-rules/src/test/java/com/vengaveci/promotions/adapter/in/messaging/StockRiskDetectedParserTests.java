package com.vengaveci.promotions.adapter.in.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.promotions.application.exception.InvalidEventException;
import com.vengaveci.promotions.application.usecase.StockRiskSignal;

class StockRiskDetectedParserTests {

	private static final UUID TENANT = UUID.randomUUID();
	private static final UUID LOT = UUID.randomUUID();
	private static final UUID PRODUCT = UUID.randomUUID();
	private static final UUID EVENT = UUID.randomUUID();

	private final StockRiskDetectedParser parser = new StockRiskDetectedParser(new ObjectMapper());

	static String event(String eventType, String aggregateId, String quantity, String unitCost, String expiresOn) {
		return """
				{"eventId":"%s","eventType":"%s","schemaVersion":1,"occurredAt":"2026-12-29T15:00:00Z",
				 "tenantId":"%s","aggregateType":"InventoryLot","aggregateId":"%s","correlationId":"corr-1",
				 "causationId":null,"producer":"inventory-kardex",
				 "payload":{"productId":"%s","lotId":"%s","expiresOn":"%s","daysToExpiry":2,
				  "quantityInLot":"10.000","quantityAtRisk":%s,"averageDailySales":"1.143","unitCostCents":%s,
				  "detectedOn":"2026-12-29"}}
				""".formatted(EVENT, eventType, TENANT, aggregateId, PRODUCT, LOT, expiresOn, quantity, unitCost);
	}

	@Test
	void readsTheSignal() {
		StockRiskSignal signal = parser.parse(event("StockRiskDetected.v1", LOT.toString(), "\"7.714\"", "90",
				"2026-12-30"));
		assertEquals(EVENT, signal.eventId());
		assertEquals(TENANT, signal.tenantId());
		assertEquals(LOT, signal.lotId());
		assertEquals(PRODUCT, signal.productId());
		assertEquals(LocalDate.parse("2026-12-30"), signal.expiresOn());
		assertEquals(new BigDecimal("7.714"), signal.quantityAtRisk());
		assertEquals(90, signal.unitCostCents());
		assertEquals("corr-1", signal.correlationId());
	}

	@Test
	void malformedEventsAreNotRetryable() {
		String lot = LOT.toString();
		for (String bad : new String[] {
				"not json",
				"[]",
				event("SaleRecorded.v1", lot, "\"1\"", "90", "2026-12-30"),
				event("StockRiskDetected.v1", UUID.randomUUID().toString(), "\"1\"", "90", "2026-12-30"),
				event("StockRiskDetected.v1", lot, "\"0\"", "90", "2026-12-30"),
				event("StockRiskDetected.v1", lot, "\"1.0001\"", "90", "2026-12-30"),
				event("StockRiskDetected.v1", lot, "\"1\"", "-1", "2026-12-30"),
				event("StockRiskDetected.v1", lot, "\"1\"", "1.5", "2026-12-30"),
				event("StockRiskDetected.v1", lot, "\"1\"", "90", "mañana")}) {
			assertThrows(InvalidEventException.class, () -> parser.parse(bad), bad);
		}
	}
}
