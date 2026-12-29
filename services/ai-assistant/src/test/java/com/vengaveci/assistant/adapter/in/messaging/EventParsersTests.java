package com.vengaveci.assistant.adapter.in.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.Fixtures;
import com.vengaveci.assistant.application.exception.InvalidEventException;
import com.vengaveci.assistant.domain.RiskSignal;

class EventParsersTests {

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final UUID EVENT = UUID.randomUUID();

	private static String risk(String tenant, String aggregate, String quantity) {
		return """
				{"eventId":"%s","eventType":"StockRiskDetected.v1","schemaVersion":1,"occurredAt":"2026-12-29T17:00:00Z",
				 "tenantId":"%s","aggregateType":"InventoryLot","aggregateId":"%s","correlationId":"corr-1",
				 "payload":{"productId":"%s","lotId":"%s","expiresOn":"2026-12-31","daysToExpiry":2,
				  "quantityInLot":"6.000","quantityAtRisk":"%s","averageDailySales":"0.500","unitCostCents":125,
				  "tenantId":"%s"}}
				""".formatted(EVENT, tenant, aggregate, Fixtures.PRODUCT, Fixtures.LOT, quantity, UUID.randomUUID());
	}

	@Test
	void aRiskEventBecomesASignalWithTheEnvelopesTenant() {
		RiskSignal signal = new StockRiskDetectedParser(JSON)
				.parse(risk(Fixtures.TENANT.toString(), Fixtures.LOT.toString(), "4.000"));
		assertEquals(Fixtures.TENANT, signal.tenantId(), "The payload cannot choose the tenant.");
		assertEquals(EVENT, signal.eventId());
		assertEquals(LocalDate.parse("2026-12-31"), signal.expiresOn());
		assertEquals(new BigDecimal("4.000"), signal.quantityAtRisk());
		assertEquals(125, signal.unitCostCents());
	}

	@Test
	void aBrokenRiskEventIsInvalid() {
		StockRiskDetectedParser parser = new StockRiskDetectedParser(JSON);
		assertThrows(InvalidEventException.class, () -> parser.parse("{}"));
		assertThrows(InvalidEventException.class, () -> parser.parse("not json"));
		assertThrows(InvalidEventException.class,
				() -> parser.parse(risk("not-a-uuid", Fixtures.LOT.toString(), "4.000")));
		assertThrows(InvalidEventException.class,
				() -> parser.parse(risk(Fixtures.TENANT.toString(), UUID.randomUUID().toString(), "4.000")));
		assertThrows(InvalidEventException.class,
				() -> parser.parse(risk(Fixtures.TENANT.toString(), Fixtures.LOT.toString(), "0")));
		assertThrows(InvalidEventException.class,
				() -> parser.parse(risk(Fixtures.TENANT.toString(), Fixtures.LOT.toString(), "-1")));
	}

	@Test
	void anApprovedPromotionNamesItsLotAndPrice() {
		UUID promotion = UUID.randomUUID();
		String event = """
				{"eventId":"%s","eventType":"PromotionApproved.v1","schemaVersion":1,"occurredAt":"2026-12-29T17:00:00Z",
				 "tenantId":"%s","aggregateType":"Promotion","aggregateId":"%s",
				 "payload":{"promotionId":"%s","lotId":"%s","priceCents":600,"approvedAt":"2026-12-29T17:00:05Z"}}
				""".formatted(UUID.randomUUID(), Fixtures.TENANT, promotion, promotion, Fixtures.LOT);
		PromotionApprovedParser.Approved approved = new PromotionApprovedParser(JSON).parse(event);
		assertEquals(Fixtures.TENANT, approved.tenantId());
		assertEquals(Fixtures.LOT, approved.lotId());
		assertEquals(promotion, approved.promotionId());
		assertEquals(600, approved.priceCents());
		assertEquals(Instant.parse("2026-12-29T17:00:05Z"), approved.approvedAt());
		assertThrows(InvalidEventException.class, () -> new PromotionApprovedParser(JSON)
				.parse(event.replace("PromotionApproved.v1", "PromotionPublished.v1")));
	}
}
