package com.vengaveci.promotions.application.usecase;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** The parts of StockRiskDetected.v1 that a rescue proposal needs. */
public record StockRiskSignal(
		UUID eventId,
		UUID tenantId,
		UUID lotId,
		UUID productId,
		LocalDate expiresOn,
		BigDecimal quantityAtRisk,
		long unitCostCents,
		String correlationId) {
}
