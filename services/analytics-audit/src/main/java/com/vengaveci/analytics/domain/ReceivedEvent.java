package com.vengaveci.analytics.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

/**
 * A domain event as it reached the audit trail. {@code envelope} is the event's JSON with unnecessary personal data
 * removed (01 Data Model by Service, 3.10); {@code businessDate} is the day of {@code occurredAt} in the stores' time
 * zone, which is the day the owner's indicators count it in.
 */
public record ReceivedEvent(
		UUID eventId,
		UUID tenantId,
		String eventType,
		int schemaVersion,
		String aggregateType,
		String aggregateId,
		String producer,
		String correlationId,
		Instant occurredAt,
		String envelope) {

	public static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Guayaquil");

	public ReceivedEvent {
		Objects.requireNonNull(eventId, "eventId");
		Objects.requireNonNull(tenantId, "tenantId");
		Objects.requireNonNull(eventType, "eventType");
		Objects.requireNonNull(aggregateType, "aggregateType");
		Objects.requireNonNull(aggregateId, "aggregateId");
		Objects.requireNonNull(producer, "producer");
		Objects.requireNonNull(occurredAt, "occurredAt");
		Objects.requireNonNull(envelope, "envelope");
	}

	public LocalDate businessDate() {
		return occurredAt.atZone(BUSINESS_ZONE).toLocalDate();
	}
}
