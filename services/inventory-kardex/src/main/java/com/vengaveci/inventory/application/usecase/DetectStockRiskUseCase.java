package com.vengaveci.inventory.application.usecase;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.vengaveci.inventory.application.port.out.StockLedgerRepository;
import com.vengaveci.inventory.application.port.out.StockRiskRepository;
import com.vengaveci.inventory.application.port.out.StockRiskRepository.ProductKey;
import com.vengaveci.inventory.domain.SpoilageRiskPolicy;
import com.vengaveci.inventory.domain.StockRisk;

/**
 * Flow B, step 1: finds lots at spoilage risk and writes StockRiskDetected.v1 to the outbox. A lot is reported at
 * most once per store day (America/Guayaquil), so the job can run often without flooding Promotion Rules.
 */
public class DetectStockRiskUseCase {

	public static final String EVENT_TYPE = "StockRiskDetected.v1";
	public static final ZoneId STORE_ZONE = ZoneId.of("America/Guayaquil");

	private final StockRiskRepository risks;
	private final StockLedgerRepository ledger;
	private final SpoilageRiskPolicy policy;
	private final Clock clock;

	public DetectStockRiskUseCase(StockRiskRepository risks, StockLedgerRepository ledger, SpoilageRiskPolicy policy,
			Clock clock) {
		this.risks = risks;
		this.ledger = ledger;
		this.policy = policy;
		this.clock = clock;
	}

	public LocalDate today() {
		return LocalDate.ofInstant(clock.instant(), STORE_ZONE);
	}

	public List<ProductKey> candidates() {
		LocalDate today = today();
		return risks.findProductsWithLotsExpiring(today, policy.lastExpiryInHorizon(today));
	}

	/** Evaluates one product; call it inside a transaction. Returns how many new signals were written. */
	public int evaluate(ProductKey product, String correlationId) {
		LocalDate today = today();
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		Instant salesSince = today.minusDays(policy.lookbackDays()).atStartOfDay(STORE_ZONE).toInstant();
		int written = 0;
		for (StockRisk risk : policy.evaluate(risks.loadProductStock(product.tenantId(), product.productId(), salesSince), today)) {
			UUID eventId = UUID.randomUUID();
			if (!risks.recordSignal(risk.tenantId(), risk.lotId(), today, eventId, now)) {
				continue;
			}
			ledger.insertOutboxEvent(risk.tenantId(), envelope(eventId, risk, today, now, correlationId));
			written++;
		}
		return written;
	}

	static Map<String, Object> envelope(UUID eventId, StockRisk risk, LocalDate today, Instant now, String correlationId) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("productId", risk.productId().toString());
		payload.put("lotId", risk.lotId().toString());
		payload.put("expiresOn", risk.expiresOn().toString());
		payload.put("daysToExpiry", risk.daysToExpiry());
		payload.put("quantityInLot", risk.quantityInLot().toPlainString());
		payload.put("quantityAtRisk", risk.quantityAtRisk().toPlainString());
		payload.put("averageDailySales", risk.averageDailySales().toPlainString());
		payload.put("unitCostCents", risk.unitCostCents());
		payload.put("detectedOn", today.toString());

		Map<String, Object> envelope = new LinkedHashMap<>();
		envelope.put("eventId", eventId.toString());
		envelope.put("eventType", EVENT_TYPE);
		envelope.put("schemaVersion", 1);
		envelope.put("occurredAt", now.toString());
		envelope.put("tenantId", risk.tenantId().toString());
		envelope.put("aggregateType", "InventoryLot");
		envelope.put("aggregateId", risk.lotId().toString());
		envelope.put("correlationId", correlationId);
		envelope.put("causationId", null);
		envelope.put("producer", RecordReceiptUseCase.PRODUCER);
		envelope.put("payload", payload);
		return envelope;
	}
}
