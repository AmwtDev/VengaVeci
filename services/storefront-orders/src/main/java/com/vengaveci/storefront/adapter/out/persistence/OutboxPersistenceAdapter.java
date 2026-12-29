package com.vengaveci.storefront.adapter.out.persistence;

import static com.vengaveci.storefront.adapter.out.persistence.Sql.utc;

import java.time.Instant;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.vengaveci.storefront.application.port.out.OrdersOutbox;

/**
 * Reads pending rows with FOR UPDATE SKIP LOCKED, so two replicas never publish the same row in the same run. The
 * caller holds one transaction around a whole relay run, which keeps the locks until the rows are marked.
 */
@Repository
public class OutboxPersistenceAdapter implements OrdersOutbox {

	private final JdbcTemplate jdbc;

	public OutboxPersistenceAdapter(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<PendingEvent> findPending(int limit) {
		return jdbc.query("""
				SELECT sequence, event_id, event_type, tenant_id, envelope::text AS envelope, publish_attempts
				FROM storefront_outbox
				WHERE published_at IS NULL
				ORDER BY sequence
				LIMIT ?
				FOR UPDATE SKIP LOCKED
				""",
				(row, index) -> new PendingEvent(
						row.getLong("sequence"),
						row.getString("event_id"),
						row.getString("event_type"),
						row.getString("tenant_id"),
						row.getString("envelope"),
						row.getInt("publish_attempts")),
				limit);
	}

	@Override
	public void markPublished(PendingEvent event, Instant publishedAt) {
		jdbc.update("UPDATE storefront_outbox SET published_at = ? WHERE sequence = ? AND published_at IS NULL",
				utc(publishedAt), event.sequence());
	}

	@Override
	public void recordFailedAttempt(PendingEvent event) {
		jdbc.update("UPDATE storefront_outbox SET publish_attempts = publish_attempts + 1 WHERE sequence = ?",
				event.sequence());
	}
}
