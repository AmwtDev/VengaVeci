package com.vengaveci.waste.application.port.out;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.waste.domain.Expense;
import com.vengaveci.waste.domain.ExpenseCategory;
import com.vengaveci.waste.domain.Page;

public interface ExpenseRepository {

	/** Returns false, and stores nothing, when the tenant already used the idempotency key. */
	boolean insert(Expense expense, String idempotencyKey, String requestHash, String correlationId);

	Optional<Existing> findByKey(UUID tenantId, String idempotencyKey);

	Optional<Expense> find(UUID tenantId, UUID expenseId);

	Page<Expense> list(UUID tenantId, Filter filter, Long cursor, int limit);

	/** Sum of all expenses that match the filter, across pages. */
	long total(UUID tenantId, Filter filter);

	record Existing(UUID expenseId, String requestHash) {
	}

	record Filter(LocalDate from, LocalDate to, ExpenseCategory category) {
	}
}
