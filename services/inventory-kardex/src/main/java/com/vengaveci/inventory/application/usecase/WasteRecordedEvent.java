package com.vengaveci.inventory.application.usecase;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The parts of a WasteRecorded.v1 envelope that change stock. */
public record WasteRecordedEvent(
		UUID eventId,
		UUID tenantId,
		UUID wasteId,
		String correlationId,
		Instant occurredAt,
		List<Item> items) {

	public WasteRecordedEvent {
		items = List.copyOf(items);
	}

	public record Item(UUID productId, BigDecimal quantity) {
	}
}
