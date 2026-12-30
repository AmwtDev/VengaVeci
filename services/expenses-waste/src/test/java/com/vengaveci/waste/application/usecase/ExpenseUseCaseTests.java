package com.vengaveci.waste.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vengaveci.waste.application.exception.ExpenseNotFoundException;
import com.vengaveci.waste.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.waste.application.exception.InvalidRequestException;
import com.vengaveci.waste.application.port.out.ExpenseRepository;
import com.vengaveci.waste.domain.ExpenseCategory;

class ExpenseUseCaseTests {

	// 2026-12-29 03:00 UTC is still 2026-12-28 in Quito.
	private static final Instant NOW = Instant.parse("2026-12-29T03:00:00Z");
	private static final UUID TENANT_A = UUID.randomUUID();
	private static final UUID TENANT_B = UUID.randomUUID();

	private final InMemoryStore.Expenses store = new InMemoryStore.Expenses();
	private final ExpenseUseCase useCase = new ExpenseUseCase(store, Clock.fixed(NOW, ZoneOffset.UTC));

	private static NewExpense expense(ExpenseCategory category, long cents, String date, String description) {
		return new NewExpense(null, category, cents, LocalDate.parse(date), description, null);
	}

	@Test
	void recordsAnExpenseOnTheStoresCalendarDay() {
		Recorded<?> result = useCase.record(TENANT_A, "owner", "c1", null,
				expense(ExpenseCategory.UTILITIES, 4250, "2026-12-28", "Luz"));
		assertFalse(result.replayed());
		assertEquals(1, store.expenses.size());
		InvalidRequestException tomorrow = assertThrows(InvalidRequestException.class, () -> useCase.record(
				TENANT_A, "owner", "c1", null, expense(ExpenseCategory.RENT, 1, "2026-12-29", null)));
		assertEquals(List.of("expenseDate"), tomorrow.fields());
	}

	@Test
	void otherNeedsADescription() {
		InvalidRequestException error = assertThrows(InvalidRequestException.class, () -> useCase.record(
				TENANT_A, "owner", "c1", null, expense(ExpenseCategory.OTHER, 100, "2026-12-28", "  ")));
		assertEquals(List.of("description"), error.fields());
	}

	@Test
	void sameKeyReplaysAndADifferentBodyIsAConflict() {
		NewExpense body = expense(ExpenseCategory.SUPPLIES, 900, "2026-12-27", "Fundas");
		Recorded<com.vengaveci.waste.domain.Expense> first = useCase.record(TENANT_A, "owner", "c1", "k1", body);
		Recorded<com.vengaveci.waste.domain.Expense> again = useCase.record(TENANT_A, "owner", "c2", "k1", body);
		assertTrue(again.replayed());
		assertEquals(first.value().id(), again.value().id());
		assertThrows(IdempotencyKeyReusedException.class, () -> useCase.record(TENANT_A, "owner", "c3", "k1",
				expense(ExpenseCategory.SUPPLIES, 901, "2026-12-27", "Fundas")));
		// The key belongs to the tenant: tenant B can use it too.
		assertFalse(useCase.record(TENANT_B, "owner", "c4", "k1", body).replayed());
	}

	@Test
	void listTotalsTheFilterAndTenantsAreIsolated() {
		useCase.record(TENANT_A, "owner", "c", null, expense(ExpenseCategory.RENT, 30000, "2026-12-01", null));
		useCase.record(TENANT_A, "owner", "c", null, expense(ExpenseCategory.UTILITIES, 4250, "2026-12-20", null));
		useCase.record(TENANT_A, "owner", "c", null, expense(ExpenseCategory.UTILITIES, 1750, "2026-11-20", null));
		var b = useCase.record(TENANT_B, "owner", "c", null, expense(ExpenseCategory.RENT, 99, "2026-12-02", null));

		ExpenseUseCase.Listing december = useCase.list(TENANT_A,
				new ExpenseRepository.Filter(LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-31"), null),
				null, 50);
		assertEquals(2, december.page().items().size());
		assertEquals(34250, december.totalCents());
		assertEquals(6000, useCase.list(TENANT_A,
				new ExpenseRepository.Filter(null, null, ExpenseCategory.UTILITIES), null, 50).totalCents());
		assertThrows(ExpenseNotFoundException.class, () -> useCase.get(TENANT_A, b.value().id()));
		assertThrows(InvalidRequestException.class, () -> useCase.list(TENANT_A,
				new ExpenseRepository.Filter(LocalDate.parse("2026-12-31"), LocalDate.parse("2026-12-01"), null),
				null, 50));
	}
}
