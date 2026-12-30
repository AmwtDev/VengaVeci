package com.vengaveci.waste.application.usecase;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.vengaveci.waste.domain.WasteReason;

public record NewWaste(UUID storeId, Instant occurredAt, String note, List<Item> items) {

	public NewWaste {
		items = List.copyOf(items);
	}

	public record Item(UUID productId, BigDecimal quantity, WasteReason reason) {
	}
}
