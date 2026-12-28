package com.vengaveci.inventory.application.usecase;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The parts of a SaleRecorded.v1 envelope that change stock. */
public record SaleRecordedEvent(
		UUID eventId,
		UUID tenantId,
		UUID saleId,
		String correlationId,
		Instant occurredAt,
		List<Line> lines) {

	public SaleRecordedEvent {
		lines = List.copyOf(lines);
	}

	public record Line(UUID productId, BigDecimal quantity) {
	}
}
