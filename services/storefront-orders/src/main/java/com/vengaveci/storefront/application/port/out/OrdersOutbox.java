package com.vengaveci.storefront.application.port.out;

import java.time.Instant;
import java.util.List;

/** The outbox rows written with each order change (ADR-005), read and marked by the relay. */
public interface OrdersOutbox {

	/** Oldest first. Rows another relay is publishing right now are skipped. */
	List<PendingEvent> findPending(int limit);

	void markPublished(PendingEvent event, Instant publishedAt);

	void recordFailedAttempt(PendingEvent event);

	record PendingEvent(long sequence, String eventId, String eventType, String tenantId, String envelopeJson,
			int attempts) {
	}
}
