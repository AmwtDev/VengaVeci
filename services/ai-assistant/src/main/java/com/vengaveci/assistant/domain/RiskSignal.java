package com.vengaveci.assistant.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/** A lot at risk of spoiling, from StockRiskDetected.v1 (AM-74). The tenant is the one in the event envelope. */
public record RiskSignal(
		UUID eventId,
		UUID tenantId,
		UUID lotId,
		UUID productId,
		LocalDate expiresOn,
		int daysToExpiry,
		BigDecimal quantityAtRisk,
		BigDecimal averageDailySales,
		long unitCostCents,
		String correlationId) {

	public RiskSignal {
		Objects.requireNonNull(eventId, "eventId");
		Objects.requireNonNull(tenantId, "tenantId");
		Objects.requireNonNull(lotId, "lotId");
		Objects.requireNonNull(productId, "productId");
		Objects.requireNonNull(expiresOn, "expiresOn");
		Objects.requireNonNull(quantityAtRisk, "quantityAtRisk");
		Objects.requireNonNull(averageDailySales, "averageDailySales");
		correlationId = correlationId == null ? "" : correlationId;
	}
}
