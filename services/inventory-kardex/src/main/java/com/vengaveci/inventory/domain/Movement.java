package com.vengaveci.inventory.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One immutable line of the stock ledger (kardex). */
public record Movement(
		long sequence,
		UUID id,
		UUID productId,
		UUID lotId,
		MovementType type,
		BigDecimal quantityDelta,
		BigDecimal balanceAfter,
		Long unitCostCents,
		String referenceType,
		String referenceId,
		Instant occurredAt) {
}
