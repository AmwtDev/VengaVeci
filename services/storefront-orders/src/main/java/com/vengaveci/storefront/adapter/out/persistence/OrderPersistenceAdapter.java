package com.vengaveci.storefront.adapter.out.persistence;

import static com.vengaveci.storefront.adapter.out.persistence.Sql.instant;
import static com.vengaveci.storefront.adapter.out.persistence.Sql.utc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.storefront.application.port.out.OrderRepository;
import com.vengaveci.storefront.domain.OrderItem;
import com.vengaveci.storefront.domain.OrderStatus;
import com.vengaveci.storefront.domain.Page;
import com.vengaveci.storefront.domain.PickupOrder;

@Repository
public class OrderPersistenceAdapter implements OrderRepository {

	private static final String COLUMNS = """
			sequence, id, tenant_id, store_id, customer_id, status, total_cents, pickup_by, correlation_id,
			created_at, updated_at
			""";

	private final JdbcTemplate jdbc;
	private final ObjectMapper objectMapper;

	public OrderPersistenceAdapter(JdbcTemplate jdbc, ObjectMapper objectMapper) {
		this.jdbc = jdbc;
		this.objectMapper = objectMapper;
	}

	@Override
	public boolean insert(PickupOrder order, String idempotencyKey, String requestHash) {
		int inserted = jdbc.update("""
				INSERT INTO pickup_order (id, tenant_id, store_id, customer_id, status, total_cents, pickup_by,
				    idempotency_key, request_hash, correlation_id, created_at, updated_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				ON CONFLICT (customer_id, idempotency_key) DO NOTHING
				""",
				order.id(), order.tenantId(), order.storeId(), order.customerId(), order.status().name(),
				order.totalCents(), utc(order.pickupBy()), idempotencyKey, requestHash, order.correlationId(),
				utc(order.createdAt()), utc(order.updatedAt()));
		if (inserted == 0) {
			return false;
		}
		for (OrderItem item : order.items()) {
			jdbc.update("INSERT INTO pickup_order_item (order_id, line_number, promotion_id, title, price_cents) "
					+ "VALUES (?, ?, ?, ?, ?)",
					order.id(), item.lineNumber(), item.promotionId(), item.title(), item.priceCents());
		}
		return true;
	}

	@Override
	public Optional<Existing> findByKey(String customerId, String idempotencyKey) {
		return jdbc.query("SELECT id, request_hash FROM pickup_order WHERE customer_id = ? AND idempotency_key = ?",
				(row, index) -> new Existing(row.getObject("id", UUID.class), row.getString("request_hash")),
				customerId, idempotencyKey).stream().findFirst();
	}

	@Override
	public Optional<PickupOrder> find(UUID orderId) {
		return jdbc.query("SELECT " + COLUMNS + " FROM pickup_order WHERE id = ?",
				(row, index) -> order(row), orderId).stream().findFirst();
	}

	@Override
	public Optional<PickupOrder> lockForTenant(UUID tenantId, UUID orderId) {
		return jdbc.query("SELECT " + COLUMNS + " FROM pickup_order WHERE id = ? AND tenant_id = ? FOR UPDATE",
				(row, index) -> order(row), orderId, tenantId).stream().findFirst();
	}

	@Override
	public void changeStatus(PickupOrder order, OrderStatus from, OrderStatus to, String actor, Instant at) {
		jdbc.update("UPDATE pickup_order SET status = ?, updated_at = ? WHERE id = ?",
				to.name(), utc(at), order.id());
		jdbc.update("INSERT INTO pickup_order_status_change (order_id, from_status, to_status, changed_by, "
				+ "changed_at) VALUES (?, ?, ?, ?, ?)",
				order.id(), from.name(), to.name(), actor, utc(at));
	}

	@Override
	public Page<PickupOrder> listForTenant(UUID tenantId, Long cursor, int limit) {
		return page("tenant_id = ?", tenantId, cursor, limit);
	}

	@Override
	public Page<PickupOrder> listForCustomer(String customerId, Long cursor, int limit) {
		return page("customer_id = ?", customerId, cursor, limit);
	}

	@Override
	public void insertOutboxEvent(UUID tenantId, Map<String, Object> envelope) {
		try {
			jdbc.update("""
					INSERT INTO storefront_outbox (event_id, tenant_id, event_type, aggregate_type, aggregate_id,
					    envelope, occurred_at)
					VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
					""",
					UUID.fromString((String) envelope.get("eventId")), tenantId, envelope.get("eventType"),
					envelope.get("aggregateType"), UUID.fromString((String) envelope.get("aggregateId")),
					objectMapper.writeValueAsString(envelope),
					utc(Instant.parse((String) envelope.get("occurredAt"))));
		} catch (JsonProcessingException exception) {
			throw new IllegalStateException("The outbox envelope cannot be written as JSON.", exception);
		}
	}

	private Page<PickupOrder> page(String filter, Object value, Long cursor, int limit) {
		List<Object> arguments = new ArrayList<>(List.of(value));
		String condition = filter;
		if (cursor != null) {
			condition += " AND sequence < ?";
			arguments.add(cursor);
		}
		arguments.add(limit + 1);
		List<Row> rows = jdbc.query("SELECT " + COLUMNS + " FROM pickup_order WHERE " + condition
				+ " ORDER BY sequence DESC LIMIT ?",
				(row, index) -> new Row(row.getLong("sequence"), order(row)), arguments.toArray());
		List<PickupOrder> orders = rows.stream().limit(limit).map(Row::order).toList();
		Long next = rows.size() > limit ? rows.get(limit - 1).sequence() : null;
		return new Page<>(orders, next);
	}

	private PickupOrder order(ResultSet row) throws SQLException {
		UUID id = row.getObject("id", UUID.class);
		List<OrderItem> items = jdbc.query("SELECT line_number, promotion_id, title, price_cents "
				+ "FROM pickup_order_item WHERE order_id = ? ORDER BY line_number",
				(item, index) -> new OrderItem(item.getInt("line_number"), item.getObject("promotion_id", UUID.class),
						item.getString("title"), item.getLong("price_cents")),
				id);
		return new PickupOrder(
				id,
				row.getObject("tenant_id", UUID.class),
				row.getObject("store_id", UUID.class),
				row.getString("customer_id"),
				OrderStatus.valueOf(row.getString("status")),
				items,
				row.getLong("total_cents"),
				instant(row.getObject("pickup_by", OffsetDateTime.class)),
				row.getString("correlation_id"),
				instant(row.getObject("created_at", OffsetDateTime.class)),
				instant(row.getObject("updated_at", OffsetDateTime.class)));
	}

	private record Row(long sequence, PickupOrder order) {
	}
}
