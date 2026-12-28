package com.vengaveci.waste.adapter.out.persistence;

import static com.vengaveci.waste.adapter.out.persistence.Sql.utc;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.waste.application.port.out.WasteRepository;
import com.vengaveci.waste.domain.Page;
import com.vengaveci.waste.domain.WasteItem;
import com.vengaveci.waste.domain.WasteReason;
import com.vengaveci.waste.domain.WasteRecord;

/** Every statement filters or writes tenant_id; callers pass the tenant from the verified token only. */
@Repository
public class WastePersistenceAdapter implements WasteRepository {

	private final JdbcTemplate jdbc;
	private final NamedParameterJdbcTemplate named;
	private final ObjectMapper objectMapper;

	public WastePersistenceAdapter(JdbcTemplate jdbc, NamedParameterJdbcTemplate named, ObjectMapper objectMapper) {
		this.jdbc = jdbc;
		this.named = named;
		this.objectMapper = objectMapper;
	}

	@Override
	public boolean insert(WasteRecord record, String idempotencyKey, String requestHash, String correlationId) {
		int inserted = jdbc.update("""
				INSERT INTO waste_record (
					id, tenant_id, store_id, occurred_at, note, idempotency_key, request_hash, recorded_by,
					correlation_id, created_at
				) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				ON CONFLICT (tenant_id, idempotency_key) WHERE idempotency_key IS NOT NULL DO NOTHING
				""",
				record.id(),
				record.tenantId(),
				record.storeId(),
				utc(record.occurredAt()),
				record.note(),
				idempotencyKey,
				requestHash,
				record.recordedBy(),
				correlationId,
				utc(record.createdAt()));
		if (inserted != 1) {
			return false;
		}
		jdbc.batchUpdate("""
				INSERT INTO waste_item (waste_record_id, tenant_id, line_number, product_id, quantity, reason)
				VALUES (?, ?, ?, ?, ?, ?)
				""",
				record.items().stream().map(item -> new Object[] {
						record.id(),
						record.tenantId(),
						item.lineNumber(),
						item.productId(),
						item.quantity(),
						item.reason().name()}).toList());
		return true;
	}

	@Override
	public Optional<Existing> findByKey(UUID tenantId, String idempotencyKey) {
		return jdbc.query(
				"SELECT id, request_hash FROM waste_record WHERE tenant_id = ? AND idempotency_key = ?",
				(row, index) -> new Existing(row.getObject("id", UUID.class), row.getString("request_hash")),
				tenantId,
				idempotencyKey).stream().findFirst();
	}

	@Override
	public Optional<WasteRecord> find(UUID tenantId, UUID wasteId) {
		List<Header> headers = jdbc.query(
				"SELECT " + HEADER_COLUMNS + " FROM waste_record WHERE tenant_id = ? AND id = ?",
				(row, index) -> header(row),
				tenantId,
				wasteId);
		return headers.stream().findFirst().map(header -> withItems(tenantId, List.of(header)).get(0));
	}

	@Override
	public Page<WasteRecord> list(UUID tenantId, Instant from, Instant to, Long cursor, int limit) {
		StringBuilder sql = new StringBuilder("SELECT " + HEADER_COLUMNS
				+ " FROM waste_record WHERE tenant_id = :tenantId");
		if (from != null) {
			sql.append(" AND occurred_at >= :from");
		}
		if (to != null) {
			sql.append(" AND occurred_at < :to");
		}
		if (cursor != null) {
			sql.append(" AND sequence < :cursor");
		}
		sql.append(" ORDER BY sequence DESC LIMIT :limit");
		List<Header> rows = named.query(sql.toString(), new MapSqlParameterSource()
				.addValue("tenantId", tenantId)
				.addValue("from", utc(from))
				.addValue("to", utc(to))
				.addValue("cursor", cursor)
				.addValue("limit", limit + 1),
				(row, index) -> header(row));
		boolean more = rows.size() > limit;
		List<Header> page = more ? rows.subList(0, limit) : rows;
		return new Page<>(withItems(tenantId, page), more ? page.get(page.size() - 1).sequence() : null);
	}

	@Override
	public void insertOutboxEvent(UUID tenantId, Map<String, Object> envelope) {
		try {
			jdbc.update("""
					INSERT INTO waste_outbox (
						event_id, tenant_id, event_type, aggregate_type, aggregate_id, envelope, occurred_at
					) VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
					""",
					UUID.fromString((String) envelope.get("eventId")),
					tenantId,
					envelope.get("eventType"),
					envelope.get("aggregateType"),
					UUID.fromString((String) envelope.get("aggregateId")),
					objectMapper.writeValueAsString(envelope),
					utc(Instant.parse((String) envelope.get("occurredAt"))));
		} catch (JsonProcessingException exception) {
			throw new IllegalStateException("Could not serialize the outbox event.", exception);
		}
	}

	private static final String HEADER_COLUMNS = """
			sequence, id, tenant_id, store_id, occurred_at, note, recorded_by, created_at""";

	private List<WasteRecord> withItems(UUID tenantId, List<Header> headers) {
		if (headers.isEmpty()) {
			return List.of();
		}
		Map<UUID, List<WasteItem>> items = new LinkedHashMap<>();
		headers.forEach(header -> items.put(header.id(), new ArrayList<>()));
		named.query("""
				SELECT waste_record_id, line_number, product_id, quantity, reason
				FROM waste_item
				WHERE tenant_id = :tenantId AND waste_record_id IN (:ids)
				ORDER BY waste_record_id, line_number
				""",
				new MapSqlParameterSource()
						.addValue("tenantId", tenantId)
						.addValue("ids", List.copyOf(items.keySet())),
				row -> {
					items.get(row.getObject("waste_record_id", UUID.class)).add(new WasteItem(
							row.getInt("line_number"),
							row.getObject("product_id", UUID.class),
							row.getObject("quantity", BigDecimal.class),
							WasteReason.valueOf(row.getString("reason"))));
				});
		return headers.stream().map(header -> new WasteRecord(
				header.id(),
				tenantId,
				header.storeId(),
				header.occurredAt(),
				header.note(),
				header.recordedBy(),
				header.createdAt(),
				items.get(header.id()))).toList();
	}

	private static Header header(java.sql.ResultSet row) throws java.sql.SQLException {
		return new Header(
				row.getLong("sequence"),
				row.getObject("id", UUID.class),
				row.getObject("store_id", UUID.class),
				row.getObject("occurred_at", OffsetDateTime.class).toInstant(),
				row.getString("note"),
				row.getString("recorded_by"),
				row.getObject("created_at", OffsetDateTime.class).toInstant());
	}

	private record Header(long sequence, UUID id, UUID storeId, Instant occurredAt, String note, String recordedBy,
			Instant createdAt) {
	}
}
