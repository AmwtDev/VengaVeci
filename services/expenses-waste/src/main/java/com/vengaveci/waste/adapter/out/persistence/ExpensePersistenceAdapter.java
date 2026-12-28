package com.vengaveci.waste.adapter.out.persistence;

import static com.vengaveci.waste.adapter.out.persistence.Sql.utc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.vengaveci.waste.application.port.out.ExpenseRepository;
import com.vengaveci.waste.domain.Expense;
import com.vengaveci.waste.domain.ExpenseCategory;
import com.vengaveci.waste.domain.Page;

/** Every statement filters or writes tenant_id; callers pass the tenant from the verified token only. */
@Repository
public class ExpensePersistenceAdapter implements ExpenseRepository {

	private static final String COLUMNS = """
			sequence, id, tenant_id, store_id, category, amount_cents, expense_date, description,
			supplier_reference, recorded_by, created_at""";

	private final JdbcTemplate jdbc;
	private final NamedParameterJdbcTemplate named;

	public ExpensePersistenceAdapter(JdbcTemplate jdbc, NamedParameterJdbcTemplate named) {
		this.jdbc = jdbc;
		this.named = named;
	}

	@Override
	public boolean insert(Expense expense, String idempotencyKey, String requestHash, String correlationId) {
		// The conflict target is the partial unique index; a row without a key never conflicts.
		return jdbc.update("""
				INSERT INTO expense (
					id, tenant_id, store_id, category, amount_cents, expense_date, description,
					supplier_reference, idempotency_key, request_hash, recorded_by, correlation_id, created_at
				) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				ON CONFLICT (tenant_id, idempotency_key) WHERE idempotency_key IS NOT NULL DO NOTHING
				""",
				expense.id(),
				expense.tenantId(),
				expense.storeId(),
				expense.category().name(),
				expense.amountCents(),
				expense.expenseDate(),
				expense.description(),
				expense.supplierReference(),
				idempotencyKey,
				requestHash,
				expense.recordedBy(),
				correlationId,
				utc(expense.createdAt())) == 1;
	}

	@Override
	public Optional<Existing> findByKey(UUID tenantId, String idempotencyKey) {
		return jdbc.query(
				"SELECT id, request_hash FROM expense WHERE tenant_id = ? AND idempotency_key = ?",
				(row, index) -> new Existing(row.getObject("id", UUID.class), row.getString("request_hash")),
				tenantId,
				idempotencyKey).stream().findFirst();
	}

	@Override
	public Optional<Expense> find(UUID tenantId, UUID expenseId) {
		return jdbc.query(
				"SELECT " + COLUMNS + " FROM expense WHERE tenant_id = ? AND id = ?",
				(row, index) -> expense(row),
				tenantId,
				expenseId).stream().findFirst();
	}

	@Override
	public Page<Expense> list(UUID tenantId, Filter filter, Long cursor, int limit) {
		MapSqlParameterSource parameters = parameters(tenantId, filter)
				.addValue("cursor", cursor)
				.addValue("limit", limit + 1);
		List<Row> rows = named.query(
				"SELECT " + COLUMNS + " FROM expense WHERE " + where(filter)
						+ (cursor == null ? "" : " AND sequence < :cursor")
						+ " ORDER BY sequence DESC LIMIT :limit",
				parameters,
				(row, index) -> new Row(row.getLong("sequence"), expense(row)));
		boolean more = rows.size() > limit;
		List<Row> page = more ? rows.subList(0, limit) : rows;
		return new Page<>(
				page.stream().map(Row::expense).toList(),
				more ? page.get(page.size() - 1).sequence() : null);
	}

	@Override
	public long total(UUID tenantId, Filter filter) {
		Long total = named.queryForObject(
				"SELECT COALESCE(SUM(amount_cents), 0) FROM expense WHERE " + where(filter),
				parameters(tenantId, filter),
				Long.class);
		return total == null ? 0 : total;
	}

	private static MapSqlParameterSource parameters(UUID tenantId, Filter filter) {
		return new MapSqlParameterSource()
				.addValue("tenantId", tenantId)
				.addValue("from", filter.from())
				.addValue("to", filter.to())
				.addValue("category", filter.category() == null ? null : filter.category().name());
	}

	private static String where(Filter filter) {
		StringBuilder where = new StringBuilder("tenant_id = :tenantId");
		if (filter.from() != null) {
			where.append(" AND expense_date >= :from");
		}
		if (filter.to() != null) {
			where.append(" AND expense_date <= :to");
		}
		if (filter.category() != null) {
			where.append(" AND category = :category");
		}
		return where.toString();
	}

	private static Expense expense(ResultSet row) throws SQLException {
		return new Expense(
				row.getObject("id", UUID.class),
				row.getObject("tenant_id", UUID.class),
				row.getObject("store_id", UUID.class),
				ExpenseCategory.valueOf(row.getString("category")),
				row.getLong("amount_cents"),
				row.getObject("expense_date", LocalDate.class),
				row.getString("description"),
				row.getString("supplier_reference"),
				row.getString("recorded_by"),
				row.getObject("created_at", OffsetDateTime.class).toInstant());
	}

	private record Row(long sequence, Expense expense) {
	}
}
