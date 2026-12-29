package com.vengaveci.analytics.domain;

import java.time.Instant;
import java.util.UUID;

/** One line of a tenant's audit trail, without the event's payload. */
public record AuditEntry(
		long sequence,
		UUID eventId,
		String eventType,
		String aggregateType,
		String aggregateId,
		String producer,
		String correlationId,
		Instant occurredAt,
		Instant receivedAt) {
}
