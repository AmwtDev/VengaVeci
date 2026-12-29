package com.vengaveci.promotions.application.port.out;

import java.time.Instant;
import java.util.List;

/** The outbox items written with each approval or publication (ADR-005), read and marked by the relay. */
public interface PromotionsOutbox {

	/** Oldest first, across tenants. May lag a moment behind the write (eventually consistent index). */
	List<PendingEvent> findPending(int limit);

	/** Returns false when another relay already marked the item. */
	boolean markPublished(PendingEvent event, Instant publishedAt);

	void recordFailedAttempt(PendingEvent event);

	record PendingEvent(String partitionKey, String sortKey, String eventId, String eventType, String tenantId,
			String envelopeJson, int attempts) {
	}
}
