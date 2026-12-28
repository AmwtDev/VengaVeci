package com.vengaveci.waste.domain;

import java.math.BigDecimal;
import java.util.UUID;

/** One product written off in a waste record. */
public record WasteItem(int lineNumber, UUID productId, BigDecimal quantity, WasteReason reason) {

	public WasteItem {
		if (lineNumber < 1 || productId == null || reason == null || !Quantities.valid(quantity)) {
			throw new IllegalArgumentException("A waste item needs a line, a product, a valid quantity, and a reason.");
		}
		quantity = Quantities.normalize(quantity);
	}
}
