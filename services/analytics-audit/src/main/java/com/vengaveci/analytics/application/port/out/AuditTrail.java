package com.vengaveci.analytics.application.port.out;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.vengaveci.analytics.domain.AuditEntry;
import com.vengaveci.analytics.domain.DailyMetrics;
import com.vengaveci.analytics.domain.Page;
import com.vengaveci.analytics.domain.ReceivedEvent;

/** The append-only audit trail and the daily read model derived from it. */
public interface AuditTrail {

	/** Appends the event; false when its eventId is already in the trail. */
	boolean append(ReceivedEvent event, Instant receivedAt);

	/** Recalculates one day of the read model from the trail. */
	void recalculateDay(UUID tenantId, LocalDate day, Instant now);

	/** Drops the tenant's read model and calculates it again from the trail; returns the number of days. */
	int rebuild(UUID tenantId, Instant now);

	/** Days with data in [from, to], oldest first. */
	List<DailyMetrics> daily(UUID tenantId, LocalDate from, LocalDate to);

	Page<AuditEntry> entries(UUID tenantId, String eventType, Long cursor, int limit);
}
