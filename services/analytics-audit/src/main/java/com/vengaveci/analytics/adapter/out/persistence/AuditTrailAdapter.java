package com.vengaveci.analytics.adapter.out.persistence;

import static com.vengaveci.analytics.adapter.out.persistence.Sql.instant;
import static com.vengaveci.analytics.adapter.out.persistence.Sql.utc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.vengaveci.analytics.application.port.out.AuditTrail;
import com.vengaveci.analytics.domain.AuditEntry;
import com.vengaveci.analytics.domain.DailyMetrics;
import com.vengaveci.analytics.domain.Page;
import com.vengaveci.analytics.domain.ReceivedEvent;

@Repository
class AuditTrailAdapter implements AuditTrail {

	/**
	 * The indicators of a tenant's days, read from the trail. The same query fills one day after each event and the
	 * whole model on a rebuild, so both always agree.
	 */
	private static final String AGGREGATE = """
			SELECT tenant_id, business_date,
			    count(*) FILTER (WHERE event_type = 'SaleRecorded.v1'),
			    coalesce(sum((envelope #>> '{payload,totalCents}')::bigint)
			        FILTER (WHERE event_type = 'SaleRecorded.v1'), 0),
			    count(*) FILTER (WHERE event_type = 'WasteRecorded.v1'),
			    coalesce(sum(jsonb_array_length(envelope #> '{payload,items}'))
			        FILTER (WHERE event_type = 'WasteRecorded.v1'), 0),
			    count(*) FILTER (WHERE event_type = 'OrderCreated.v1'),
			    count(*) FILTER (WHERE event_type = 'OrderPickedUp.v1'),
			    coalesce(sum((envelope #>> '{payload,totalCents}')::bigint)
			        FILTER (WHERE event_type = 'OrderPickedUp.v1'), 0),
			    count(*) FILTER (WHERE event_type = 'OrderStatusChanged.v1'
			        AND envelope #>> '{payload,toStatus}' = 'CANCELLED'),
			    count(*) FILTER (WHERE event_type = 'PromotionPublished.v1'),
			    CAST(? AS timestamptz)
			FROM audit_event
			""";
	private static final String INSERT_METRICS = """
			INSERT INTO daily_metric (tenant_id, metric_date, sales_count, sales_total_cents, waste_records,
			    waste_lines, orders_created, orders_picked_up, orders_picked_up_cents, orders_cancelled,
			    promotions_published, updated_at)
			""";
	private static final String METRIC_COLUMNS = """
			metric_date, sales_count, sales_total_cents, waste_records, waste_lines, orders_created,
			orders_picked_up, orders_picked_up_cents, orders_cancelled, promotions_published
			""";
	private static final String ENTRY_COLUMNS = """
			sequence, event_id, event_type, aggregate_type, aggregate_id, producer, correlation_id, occurred_at,
			received_at
			""";

	private final JdbcTemplate jdbc;

	AuditTrailAdapter(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public boolean append(ReceivedEvent event, Instant receivedAt) {
		return jdbc.update("""
				INSERT INTO audit_event (event_id, tenant_id, event_type, schema_version, aggregate_type,
				    aggregate_id, producer, correlation_id, occurred_at, business_date, received_at, envelope)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
				ON CONFLICT (event_id) DO NOTHING
				""",
				event.eventId(), event.tenantId(), event.eventType(), event.schemaVersion(), event.aggregateType(),
				event.aggregateId(), event.producer(), event.correlationId(), utc(event.occurredAt()),
				event.businessDate(), utc(receivedAt), event.envelope()) == 1;
	}

	@Override
	public void recalculateDay(UUID tenantId, LocalDate day, Instant now) {
		jdbc.update(INSERT_METRICS + AGGREGATE + """
				WHERE tenant_id = ? AND business_date = ?
				GROUP BY tenant_id, business_date
				ON CONFLICT (tenant_id, metric_date) DO UPDATE SET
				    sales_count = EXCLUDED.sales_count,
				    sales_total_cents = EXCLUDED.sales_total_cents,
				    waste_records = EXCLUDED.waste_records,
				    waste_lines = EXCLUDED.waste_lines,
				    orders_created = EXCLUDED.orders_created,
				    orders_picked_up = EXCLUDED.orders_picked_up,
				    orders_picked_up_cents = EXCLUDED.orders_picked_up_cents,
				    orders_cancelled = EXCLUDED.orders_cancelled,
				    promotions_published = EXCLUDED.promotions_published,
				    updated_at = EXCLUDED.updated_at
				""", utc(now), tenantId, day);
	}

	@Override
	public int rebuild(UUID tenantId, Instant now) {
		jdbc.update("DELETE FROM daily_metric WHERE tenant_id = ?", tenantId);
		return jdbc.update(INSERT_METRICS + AGGREGATE + """
				WHERE tenant_id = ?
				GROUP BY tenant_id, business_date
				""", utc(now), tenantId);
	}

	@Override
	public List<DailyMetrics> daily(UUID tenantId, LocalDate from, LocalDate to) {
		return jdbc.query("SELECT " + METRIC_COLUMNS + " FROM daily_metric "
						+ "WHERE tenant_id = ? AND metric_date BETWEEN ? AND ? ORDER BY metric_date",
				(row, index) -> metrics(row), tenantId, from, to);
	}

	@Override
	public Page<AuditEntry> entries(UUID tenantId, String eventType, Long cursor, int limit) {
		StringBuilder sql = new StringBuilder("SELECT ").append(ENTRY_COLUMNS)
				.append(" FROM audit_event WHERE tenant_id = ?");
		List<Object> arguments = new ArrayList<>(List.of(tenantId));
		if (eventType != null) {
			sql.append(" AND event_type = ?");
			arguments.add(eventType);
		}
		if (cursor != null) {
			sql.append(" AND sequence < ?");
			arguments.add(cursor);
		}
		sql.append(" ORDER BY sequence DESC LIMIT ?");
		arguments.add(limit + 1);
		List<AuditEntry> rows = jdbc.query(sql.toString(), (row, index) -> entry(row), arguments.toArray());
		if (rows.size() <= limit) {
			return new Page<>(rows, null);
		}
		List<AuditEntry> page = rows.subList(0, limit);
		return new Page<>(page, page.get(limit - 1).sequence());
	}

	private static DailyMetrics metrics(ResultSet row) throws SQLException {
		return new DailyMetrics(
				row.getObject("metric_date", LocalDate.class),
				row.getLong("sales_count"),
				row.getLong("sales_total_cents"),
				row.getLong("waste_records"),
				row.getLong("waste_lines"),
				row.getLong("orders_created"),
				row.getLong("orders_picked_up"),
				row.getLong("orders_picked_up_cents"),
				row.getLong("orders_cancelled"),
				row.getLong("promotions_published"));
	}

	private static AuditEntry entry(ResultSet row) throws SQLException {
		return new AuditEntry(
				row.getLong("sequence"),
				row.getObject("event_id", UUID.class),
				row.getString("event_type"),
				row.getString("aggregate_type"),
				row.getString("aggregate_id"),
				row.getString("producer"),
				row.getString("correlation_id"),
				instant(row.getObject("occurred_at", OffsetDateTime.class)),
				instant(row.getObject("received_at", OffsetDateTime.class)));
	}
}
