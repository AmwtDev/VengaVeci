package com.vengaveci.inventory.adapter.out.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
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
import com.vengaveci.inventory.application.port.out.StockLedgerRepository;
import com.vengaveci.inventory.domain.Balance;
import com.vengaveci.inventory.domain.Movement;
import com.vengaveci.inventory.domain.MovementType;
import com.vengaveci.inventory.domain.ReceiptLine;
import com.vengaveci.inventory.domain.ReceivedLot;
import com.vengaveci.inventory.domain.StockReceipt;

/** Every statement filters or writes tenant_id; callers pass the tenant from the verified token only. */
@Repository
public class StockLedgerPersistenceAdapter implements StockLedgerRepository {

	private final JdbcTemplate jdbc;
	private final NamedParameterJdbcTemplate named;
	private final ObjectMapper objectMapper;

	public StockLedgerPersistenceAdapter(
			JdbcTemplate jdbc,
			NamedParameterJdbcTemplate named,
			ObjectMapper objectMapper) {
		this.jdbc = jdbc;
		this.named = named;
		this.objectMapper = objectMapper;
	}

	@Override
	public boolean insertReceipt(
			UUID receiptId,
			UUID tenantId,
			String idempotencyKey,
			String requestHash,
			String supplierReference,
			Instant receivedAt,
			String recordedBy,
			String correlationId,
			Instant createdAt) {
		// The conflict target is the partial unique index; a row without a key never conflicts.
		int inserted = jdbc.update("""
				INSERT INTO stock_receipt (
					id, tenant_id, idempotency_key, request_hash, supplier_reference,
					received_at, recorded_by, correlation_id, created_at
				) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
				ON CONFLICT (tenant_id, idempotency_key) WHERE idempotency_key IS NOT NULL DO NOTHING
				""",
				receiptId,
				tenantId,
				idempotencyKey,
				requestHash,
				supplierReference,
				utc(receivedAt),
				recordedBy,
				correlationId,
				utc(createdAt));
		return inserted == 1;
	}

	@Override
	public Optional<ExistingReceipt> findReceiptByKey(UUID tenantId, String idempotencyKey) {
		return jdbc.query(
				"SELECT id, request_hash FROM stock_receipt WHERE tenant_id = ? AND idempotency_key = ?",
				(row, index) -> new ExistingReceipt(row.getObject("id", UUID.class), row.getString("request_hash")),
				tenantId,
				idempotencyKey).stream().findFirst();
	}

	@Override
	public BigDecimal receiveLot(
			UUID tenantId,
			UUID receiptId,
			UUID lotId,
			int lineNumber,
			ReceiptLine line,
			Instant receivedAt,
			String correlationId) {
		Instant now = Instant.now();
		jdbc.update("""
				INSERT INTO inventory_lot (
					id, tenant_id, receipt_id, line_number, product_id, quantity_received,
					unit_cost_cents, expires_on, received_at, created_at
				) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				""",
				lotId,
				tenantId,
				receiptId,
				lineNumber,
				line.productId(),
				line.quantity(),
				line.unitCostCents(),
				line.expiresOn(),
				utc(receivedAt),
				utc(now));
		// The upsert locks the balance row until commit, so concurrent movements of a product apply in order.
		BigDecimal balanceAfter = jdbc.queryForObject("""
				INSERT INTO inventory_balance (tenant_id, product_id, on_hand, last_movement_sequence, updated_at)
				VALUES (?, ?, ?, 0, ?)
				ON CONFLICT (tenant_id, product_id) DO UPDATE
					SET on_hand = inventory_balance.on_hand + EXCLUDED.on_hand,
						updated_at = EXCLUDED.updated_at
				RETURNING on_hand
				""",
				BigDecimal.class,
				tenantId,
				line.productId(),
				line.quantity(),
				utc(now));
		Long sequence = jdbc.queryForObject("""
				INSERT INTO inventory_movement (
					id, tenant_id, product_id, lot_id, movement_type, quantity_delta, balance_after,
					unit_cost_cents, reference_type, reference_id, occurred_at, recorded_at, correlation_id
				) VALUES (?, ?, ?, ?, 'RECEIPT', ?, ?, ?, 'STOCK_RECEIPT', ?, ?, ?, ?)
				RETURNING sequence
				""",
				Long.class,
				UUID.randomUUID(),
				tenantId,
				line.productId(),
				lotId,
				line.quantity(),
				balanceAfter,
				line.unitCostCents(),
				receiptId.toString(),
				utc(receivedAt),
				utc(now),
				correlationId);
		jdbc.update(
				"UPDATE inventory_balance SET last_movement_sequence = ? WHERE tenant_id = ? AND product_id = ?",
				sequence,
				tenantId,
				line.productId());
		return balanceAfter;
	}

	@Override
	public boolean markEventProcessed(UUID eventId, UUID tenantId, String eventType, Instant processedAt) {
		return jdbc.update("""
				INSERT INTO processed_event (event_id, tenant_id, event_type, processed_at)
				VALUES (?, ?, ?, ?)
				ON CONFLICT (event_id) DO NOTHING
				""",
				eventId,
				tenantId,
				eventType,
				utc(processedAt)) == 1;
	}

	@Override
	public BigDecimal applyMovement(
			UUID tenantId,
			UUID productId,
			MovementType type,
			BigDecimal quantityDelta,
			String referenceType,
			String referenceId,
			Instant occurredAt,
			String correlationId) {
		Instant now = Instant.now();
		BigDecimal balanceAfter = jdbc.queryForObject("""
				INSERT INTO inventory_balance (tenant_id, product_id, on_hand, last_movement_sequence, updated_at)
				VALUES (?, ?, ?, 0, ?)
				ON CONFLICT (tenant_id, product_id) DO UPDATE
					SET on_hand = inventory_balance.on_hand + EXCLUDED.on_hand,
						updated_at = EXCLUDED.updated_at
				RETURNING on_hand
				""",
				BigDecimal.class,
				tenantId,
				productId,
				quantityDelta,
				utc(now));
		Long sequence = jdbc.queryForObject("""
				INSERT INTO inventory_movement (
					id, tenant_id, product_id, lot_id, movement_type, quantity_delta, balance_after,
					unit_cost_cents, reference_type, reference_id, occurred_at, recorded_at, correlation_id
				) VALUES (?, ?, ?, NULL, ?, ?, ?, NULL, ?, ?, ?, ?, ?)
				RETURNING sequence
				""",
				Long.class,
				UUID.randomUUID(),
				tenantId,
				productId,
				type.name(),
				quantityDelta,
				balanceAfter,
				referenceType,
				referenceId,
				utc(occurredAt),
				utc(now),
				correlationId);
		jdbc.update(
				"UPDATE inventory_balance SET last_movement_sequence = ? WHERE tenant_id = ? AND product_id = ?",
				sequence,
				tenantId,
				productId);
		return balanceAfter;
	}

	@Override
	public Optional<StockReceipt> findReceipt(UUID tenantId, UUID receiptId) {
		List<ReceivedLot> lots = jdbc.query("""
				SELECT l.id, l.line_number, l.product_id, l.quantity_received, l.unit_cost_cents, l.expires_on,
					m.balance_after
				FROM inventory_lot l
				JOIN inventory_movement m
					ON m.lot_id = l.id AND m.movement_type = 'RECEIPT' AND m.tenant_id = l.tenant_id
				WHERE l.tenant_id = ? AND l.receipt_id = ?
				ORDER BY l.line_number
				""",
				(row, index) -> new ReceivedLot(
						row.getObject("id", UUID.class),
						row.getInt("line_number"),
						row.getObject("product_id", UUID.class),
						row.getBigDecimal("quantity_received"),
						row.getLong("unit_cost_cents"),
						row.getObject("expires_on", LocalDate.class),
						row.getBigDecimal("balance_after")),
				tenantId,
				receiptId);
		return jdbc.query(
				"""
				SELECT id, tenant_id, supplier_reference, received_at, created_at
				FROM stock_receipt WHERE tenant_id = ? AND id = ?
				""",
				(row, index) -> new StockReceipt(
						row.getObject("id", UUID.class),
						row.getObject("tenant_id", UUID.class),
						row.getString("supplier_reference"),
						instant(row, "received_at"),
						instant(row, "created_at"),
						lots),
				tenantId,
				receiptId).stream().findFirst();
	}

	@Override
	public void insertOutboxEvent(UUID tenantId, Map<String, Object> envelope) {
		try {
			jdbc.update("""
					INSERT INTO inventory_outbox (
						id, tenant_id, event_type, aggregate_type, aggregate_id, envelope, occurred_at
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

	@Override
	public List<Movement> findMovements(UUID tenantId, UUID productId, Long before, int limit) {
		MapSqlParameterSource parameters = new MapSqlParameterSource()
				.addValue("tenantId", tenantId)
				.addValue("productId", productId)
				.addValue("before", before == null ? Long.MAX_VALUE : before)
				.addValue("limit", limit);
		return named.query("""
				SELECT sequence, id, product_id, lot_id, movement_type, quantity_delta, balance_after,
					unit_cost_cents, reference_type, reference_id, occurred_at
				FROM inventory_movement
				WHERE tenant_id = :tenantId AND product_id = :productId AND sequence < :before
				ORDER BY sequence DESC
				LIMIT :limit
				""",
				parameters,
				(row, index) -> new Movement(
						row.getLong("sequence"),
						row.getObject("id", UUID.class),
						row.getObject("product_id", UUID.class),
						row.getObject("lot_id", UUID.class),
						MovementType.valueOf(row.getString("movement_type")),
						row.getBigDecimal("quantity_delta"),
						row.getBigDecimal("balance_after"),
						(Long) row.getObject("unit_cost_cents", Long.class),
						row.getString("reference_type"),
						row.getString("reference_id"),
						instant(row, "occurred_at")));
	}

	@Override
	public Optional<Balance> findBalance(UUID tenantId, UUID productId) {
		return jdbc.query(
				"SELECT product_id, on_hand, updated_at FROM inventory_balance WHERE tenant_id = ? AND product_id = ?",
				StockLedgerPersistenceAdapter::balance,
				tenantId,
				productId).stream().findFirst();
	}

	@Override
	public List<Balance> findBalances(UUID tenantId, Collection<UUID> productIds, int limit) {
		MapSqlParameterSource parameters = new MapSqlParameterSource()
				.addValue("tenantId", tenantId)
				.addValue("limit", limit);
		if (productIds.isEmpty()) {
			return named.query("""
					SELECT product_id, on_hand, updated_at FROM inventory_balance
					WHERE tenant_id = :tenantId ORDER BY product_id LIMIT :limit
					""", parameters, StockLedgerPersistenceAdapter::balance);
		}
		parameters.addValue("productIds", productIds);
		return named.query("""
				SELECT product_id, on_hand, updated_at FROM inventory_balance
				WHERE tenant_id = :tenantId AND product_id IN (:productIds) ORDER BY product_id LIMIT :limit
				""", parameters, StockLedgerPersistenceAdapter::balance);
	}

	private static Balance balance(ResultSet row, int index) throws SQLException {
		return new Balance(
				row.getObject("product_id", UUID.class),
				row.getBigDecimal("on_hand"),
				instant(row, "updated_at"));
	}

	private static Instant instant(ResultSet row, String column) throws SQLException {
		Timestamp value = row.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}

	private static OffsetDateTime utc(Instant value) {
		return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
	}
}
