package com.vengaveci.inventory.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** One product received in a stock receipt. Each line becomes its own lot with its own cost and dates. */
public record ReceiptLine(UUID productId, BigDecimal quantity, long unitCostCents, LocalDate expiresOn) {

	public static final long MAX_UNIT_COST_CENTS = 100_000_000L;

	public ReceiptLine {
		if (productId == null) {
			throw new IllegalArgumentException("productId is required.");
		}
		quantity = Quantities.receiptQuantity(quantity);
		if (unitCostCents < 0 || unitCostCents > MAX_UNIT_COST_CENTS) {
			throw new IllegalArgumentException("unitCostCents is out of range.");
		}
	}
}
