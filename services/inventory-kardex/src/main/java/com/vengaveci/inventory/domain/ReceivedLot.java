package com.vengaveci.inventory.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A lot created by a receipt line, with the product's balance right after it was recorded. */
public record ReceivedLot(
		UUID lotId,
		int lineNumber,
		UUID productId,
		BigDecimal quantity,
		long unitCostCents,
		LocalDate expiresOn,
		BigDecimal balanceAfter) {
}
