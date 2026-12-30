package com.vengaveci.inventory.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record StockReceipt(
		UUID id,
		UUID tenantId,
		String supplierReference,
		Instant receivedAt,
		Instant createdAt,
		List<ReceivedLot> lots) {

	public StockReceipt {
		lots = List.copyOf(lots);
	}
}
