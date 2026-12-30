package com.vengaveci.waste.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** An operating expense. Money is integer cents (01 Data Model by Service, section 2). Immutable once recorded. */
public record Expense(
		UUID id,
		UUID tenantId,
		UUID storeId,
		ExpenseCategory category,
		long amountCents,
		LocalDate expenseDate,
		String description,
		String supplierReference,
		String recordedBy,
		Instant createdAt) {

	public static final long MAX_AMOUNT_CENTS = 1_000_000_000L;

	public Expense {
		if (id == null || tenantId == null || category == null || expenseDate == null || createdAt == null) {
			throw new IllegalArgumentException("An expense needs its id, tenant, category, date, and creation time.");
		}
		if (amountCents < 1 || amountCents > MAX_AMOUNT_CENTS) {
			throw new IllegalArgumentException("The amount must be between 1 cent and 10,000,000.00.");
		}
	}
}
