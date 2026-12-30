package com.vengaveci.inventory.adapter.out.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.vengaveci.inventory.application.port.out.InventoryOutbox;

/**
 * Reads pending rows with FOR UPDATE SKIP LOCKED, so two replicas never publish the same row in the same run. The
 * caller holds the transaction (OutboxRelayScheduler).
 */
@Repository
public class OutboxPersistenceAdapter implements InventoryOutbox {

	private final JdbcTemplate jdbc;

	public OutboxPersistenceAdapter(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<PendingEvent> findPending(int limit) {
		return jdbc.query("""
				SELECT id, event_type, tenant_id, envelope::text AS envelope, publish_attempts
				FROM inventory_outbox
				WHERE published_at IS NULL
				ORDER BY occurred_at, id
				LIMIT ?
				FOR UPDATE SKIP LOCKED
				""",
				(row, index) -> new PendingEvent(
						row.getObject("id", UUID.class),
						row.getString("event_type"),
						row.getObject("tenant_id", UUID.class).toString(),
						row.getString("envelope"),
						row.getInt("publish_attempts")),
				limit);
	}

	@Override
	public void markPublished(PendingEvent event, Instant publishedAt) {
		jdbc.update("UPDATE inventory_outbox SET published_at = ? WHERE id = ? AND published_at IS NULL",
				Timestamp.from(publishedAt), event.eventId());
	}

	@Override
	public void recordFailedAttempt(PendingEvent event) {
		jdbc.update("UPDATE inventory_outbox SET publish_attempts = publish_attempts + 1 WHERE id = ?", event.eventId());
	}
}
