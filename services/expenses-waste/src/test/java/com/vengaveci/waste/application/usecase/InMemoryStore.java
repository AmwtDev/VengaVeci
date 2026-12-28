package com.vengaveci.waste.application.usecase;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.waste.application.port.out.ExpenseRepository;
import com.vengaveci.waste.application.port.out.WasteRepository;
import com.vengaveci.waste.domain.Expense;
import com.vengaveci.waste.domain.Page;
import com.vengaveci.waste.domain.WasteRecord;

/** In-memory adapters with the same tenant and idempotency rules as the SQL ones. */
final class InMemoryStore {

	static final class Expenses implements ExpenseRepository {

		final Map<UUID, Expense> expenses = new LinkedHashMap<>();
		final Map<String, Object[]> keys = new HashMap<>();

		@Override
		public boolean insert(Expense expense, String idempotencyKey, String requestHash, String correlationId) {
			if (idempotencyKey != null) {
				String key = "E|" + expense.tenantId() + "|" + idempotencyKey;
				if (keys.containsKey(key)) {
					return false;
				}
				keys.put(key, new Object[] {expense.id(), requestHash});
			}
			expenses.put(expense.id(), expense);
			return true;
		}

		@Override
		public Optional<ExpenseRepository.Existing> findByKey(UUID tenantId, String idempotencyKey) {
			Object[] value = keys.get("E|" + tenantId + "|" + idempotencyKey);
			return Optional.ofNullable(value)
					.map(found -> new ExpenseRepository.Existing((UUID) found[0], (String) found[1]));
		}

		@Override
		public Optional<Expense> find(UUID tenantId, UUID expenseId) {
			return Optional.ofNullable(expenses.get(expenseId)).filter(expense -> expense.tenantId().equals(tenantId));
		}

		@Override
		public Page<Expense> list(UUID tenantId, Filter filter, Long cursor, int limit) {
			return new Page<>(matching(tenantId, filter).reversed().stream().limit(limit).toList(), null);
		}

		@Override
		public long total(UUID tenantId, Filter filter) {
			return matching(tenantId, filter).stream().mapToLong(Expense::amountCents).sum();
		}

		private List<Expense> matching(UUID tenantId, Filter filter) {
			return expenses.values().stream()
					.filter(expense -> expense.tenantId().equals(tenantId))
					.filter(expense -> filter.from() == null || !expense.expenseDate().isBefore(filter.from()))
					.filter(expense -> filter.to() == null || !expense.expenseDate().isAfter(filter.to()))
					.filter(expense -> filter.category() == null || expense.category() == filter.category())
					.toList();
		}

	}

	static final class Waste implements WasteRepository {

		final Map<UUID, WasteRecord> waste = new LinkedHashMap<>();
		final Map<String, Object[]> keys = new HashMap<>();
		final List<Map<String, Object>> outbox = new ArrayList<>();

		@Override
		public boolean insert(WasteRecord record, String idempotencyKey, String requestHash, String correlationId) {
			if (idempotencyKey != null) {
				String key = "W|" + record.tenantId() + "|" + idempotencyKey;
				if (keys.containsKey(key)) {
					return false;
				}
				keys.put(key, new Object[] {record.id(), requestHash});
			}
			waste.put(record.id(), record);
			return true;
		}

		@Override
		public Optional<WasteRepository.Existing> findByKey(UUID tenantId, String idempotencyKey) {
			Object[] value = keys.get("W|" + tenantId + "|" + idempotencyKey);
			return Optional.ofNullable(value)
					.map(found -> new WasteRepository.Existing((UUID) found[0], (String) found[1]));
		}

		@Override
		public Optional<WasteRecord> find(UUID tenantId, UUID wasteId) {
			return Optional.ofNullable(waste.get(wasteId)).filter(record -> record.tenantId().equals(tenantId));
		}

		@Override
		public Page<WasteRecord> list(UUID tenantId, Instant from, Instant to, Long cursor, int limit) {
			return new Page<>(waste.values().stream()
					.filter(record -> record.tenantId().equals(tenantId))
					.filter(record -> from == null || !record.occurredAt().isBefore(from))
					.filter(record -> to == null || record.occurredAt().isBefore(to))
					.sorted(Comparator.comparing(WasteRecord::createdAt).reversed())
					.limit(limit)
					.toList(), null);
		}

		@Override
		public void insertOutboxEvent(UUID tenantId, Map<String, Object> envelope) {
			outbox.add(envelope);
		}
	}
}
