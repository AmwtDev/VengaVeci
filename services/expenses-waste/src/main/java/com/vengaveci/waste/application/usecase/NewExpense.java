package com.vengaveci.waste.application.usecase;

import java.time.LocalDate;
import java.util.UUID;

import com.vengaveci.waste.domain.ExpenseCategory;

public record NewExpense(
		UUID storeId,
		ExpenseCategory category,
		long amountCents,
		LocalDate expenseDate,
		String description,
		String supplierReference) {
}
