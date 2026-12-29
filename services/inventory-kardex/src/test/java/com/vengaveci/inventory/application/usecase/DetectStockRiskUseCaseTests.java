package com.vengaveci.inventory.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vengaveci.inventory.application.port.out.StockRiskRepository;
import com.vengaveci.inventory.domain.SpoilageRiskPolicy;
import com.vengaveci.inventory.domain.SpoilageRiskPolicy.Lot;
import com.vengaveci.inventory.domain.SpoilageRiskPolicy.ProductStock;

class DetectStockRiskUseCaseTests {

	// 03:30 UTC on Dec 30 is still Dec 29 in Guayaquil.
	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T03:30:00Z"), ZoneOffset.UTC);
	private static final UUID TENANT_A = UUID.randomUUID();
	private static final UUID TENANT_B = UUID.randomUUID();
	private static final UUID MILK = UUID.randomUUID();
	private static final UUID LOT_A = UUID.randomUUID();
	private static final UUID LOT_B = UUID.randomUUID();

	private final FakeRisks risks = new FakeRisks();
	private final InMemoryStockLedger ledger = new InMemoryStockLedger();
	private final DetectStockRiskUseCase detect =
			new DetectStockRiskUseCase(risks, ledger, new SpoilageRiskPolicy(3, 14), CLOCK);

	@Test
	void writesOneEventPerLotAndStoreDayInTheLotsOwnTenant() {
		assertEquals(LocalDate.parse("2026-12-29"), detect.today());
		assertEquals(List.of(new StockRiskRepository.ProductKey(TENANT_A, MILK), new StockRiskRepository.ProductKey(TENANT_B, MILK)),
				detect.candidates());
		assertEquals(LocalDate.parse("2026-12-29"), risks.from);
		assertEquals(LocalDate.parse("2027-01-01"), risks.until);

		assertEquals(1, detect.evaluate(new StockRiskRepository.ProductKey(TENANT_A, MILK), "corr-1"));
		assertEquals(1, detect.evaluate(new StockRiskRepository.ProductKey(TENANT_B, MILK), "corr-1"));
		// The job runs again the same day: nothing new.
		assertEquals(0, detect.evaluate(new StockRiskRepository.ProductKey(TENANT_A, MILK), "corr-2"));

		assertEquals(2, ledger.outbox.size());
		Map<String, Object> event = ledger.outbox.get(0);
		assertEquals("StockRiskDetected.v1", event.get("eventType"));
		assertEquals(TENANT_A.toString(), event.get("tenantId"));
		assertEquals("InventoryLot", event.get("aggregateType"));
		assertEquals(LOT_A.toString(), event.get("aggregateId"));
		assertEquals("corr-1", event.get("correlationId"));
		Map<?, ?> payload = (Map<?, ?>) event.get("payload");
		assertEquals(MILK.toString(), payload.get("productId"));
		assertEquals("2026-12-30", payload.get("expiresOn"));
		assertEquals(2, payload.get("daysToExpiry"));
		assertEquals("12.000", payload.get("quantityInLot"));
		assertEquals("10.000", payload.get("quantityAtRisk"));
		assertEquals("1.000", payload.get("averageDailySales"));
		assertEquals(85L, payload.get("unitCostCents"));
		assertEquals("2026-12-29", payload.get("detectedOn"));
		assertEquals(TENANT_B.toString(), ledger.outbox.get(1).get("tenantId"));
		assertEquals(LOT_B.toString(), ledger.outbox.get(1).get("aggregateId"));
		// Sales were counted from the start of the store day 14 days back, in Guayaquil.
		assertEquals(Instant.parse("2026-12-15T05:00:00Z"), risks.salesSince);
	}

	private static final class FakeRisks implements StockRiskRepository {

		private final Set<String> signals = new HashSet<>();
		private LocalDate from;
		private LocalDate until;
		private Instant salesSince;

		@Override
		public List<ProductKey> findProductsWithLotsExpiring(LocalDate from, LocalDate until) {
			this.from = from;
			this.until = until;
			return List.of(new ProductKey(TENANT_A, MILK), new ProductKey(TENANT_B, MILK));
		}

		@Override
		public ProductStock loadProductStock(UUID tenantId, UUID productId, Instant salesSince) {
			this.salesSince = salesSince;
			UUID lot = tenantId.equals(TENANT_A) ? LOT_A : LOT_B;
			return new ProductStock(tenantId, productId, new BigDecimal("12"), new BigDecimal("14"),
					List.of(new Lot(lot, new BigDecimal("12"), 85, LocalDate.parse("2026-12-30"), Instant.parse("2026-12-20T10:00:00Z"))));
		}

		@Override
		public boolean recordSignal(UUID tenantId, UUID lotId, LocalDate detectedOn, UUID eventId, Instant recordedAt) {
			return signals.add(tenantId + "|" + lotId + "|" + detectedOn);
		}
	}
}
