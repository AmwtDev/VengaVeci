package com.vengaveci.inventory.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Movements of one product, newest first; {@code nextCursor} is null on the last page. */
public record KardexPage(UUID productId, BigDecimal onHand, List<Movement> movements, Long nextCursor) {

	public KardexPage {
		movements = List.copyOf(movements);
	}
}
