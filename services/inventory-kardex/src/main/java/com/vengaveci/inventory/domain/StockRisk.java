package com.vengaveci.inventory.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A lot whose stock will not sell before it expires (RF-11). Quantities have three decimal places. */
public record StockRisk(
		UUID tenantId,
		UUID productId,
		UUID lotId,
		LocalDate expiresOn,
		int daysToExpiry,
		BigDecimal quantityInLot,
		BigDecimal quantityAtRisk,
		BigDecimal averageDailySales,
		long unitCostCents) {
}
