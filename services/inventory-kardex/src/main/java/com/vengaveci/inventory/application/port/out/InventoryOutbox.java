package com.vengaveci.inventory.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The outbox rows written with receipts and risk signals (ADR-005), read and marked by the relay. */
public interface InventoryOutbox {

	/** Oldest first. Rows another relay is publishing right now are skipped. */
	List<PendingEvent> findPending(int limit);

	void markPublished(PendingEvent event, Instant publishedAt);

	void recordFailedAttempt(PendingEvent event);

	record PendingEvent(UUID eventId, String eventType, String tenantId, String envelopeJson, int attempts) {
	}
}
