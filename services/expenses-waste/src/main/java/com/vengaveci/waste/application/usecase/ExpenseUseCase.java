package com.vengaveci.waste.application.usecase;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.waste.application.exception.ExpenseNotFoundException;
import com.vengaveci.waste.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.waste.application.exception.InvalidRequestException;
import com.vengaveci.waste.application.port.out.ExpenseRepository;
import com.vengaveci.waste.domain.Expense;
import com.vengaveci.waste.domain.ExpenseCategory;
import com.vengaveci.waste.domain.Page;

@Service
public class ExpenseUseCase {

	/** Dates are the store's calendar days (01 Data Model by Service, section 2). */
	public static final ZoneId STORE_ZONE = ZoneId.of("America/Guayaquil");

	private final ExpenseRepository expenses;
	private final Clock clock;

	public ExpenseUseCase(ExpenseRepository expenses, Clock clock) {
		this.expenses = expenses;
		this.clock = clock;
	}

	/** Records the expense. With an idempotency key, a repeated request returns the first expense. */
	@Transactional
	public Recorded<Expense> record(UUID tenantId, String actorSubject, String correlationId, String idempotencyKey,
			NewExpense request) {
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		if (request.expenseDate().isAfter(LocalDate.ofInstant(now, STORE_ZONE))) {
			throw new InvalidRequestException(List.of("expenseDate"));
		}
		if (request.category() == ExpenseCategory.OTHER
				&& (request.description() == null || request.description().isBlank())) {
			throw new InvalidRequestException(List.of("description"));
		}
		Expense expense = new Expense(UUID.randomUUID(), tenantId, request.storeId(), request.category(),
				request.amountCents(), request.expenseDate(), request.description(), request.supplierReference(),
				actorSubject, now);
		String hash = requestHash(request);
		if (expenses.insert(expense, idempotencyKey, hash, correlationId)) {
			return new Recorded<>(expense, false);
		}
		ExpenseRepository.Existing existing = expenses.findByKey(tenantId, idempotencyKey)
				.orElseThrow(() -> new IllegalStateException("The conflicting expense is not visible."));
		if (!existing.requestHash().equals(hash)) {
			throw new IdempotencyKeyReusedException();
		}
		return new Recorded<>(expenses.find(tenantId, existing.expenseId()).orElseThrow(), true);
	}

	@Transactional(readOnly = true)
	public Expense get(UUID tenantId, UUID expenseId) {
		return expenses.find(tenantId, expenseId).orElseThrow(ExpenseNotFoundException::new);
	}

	@Transactional(readOnly = true)
	public Listing list(UUID tenantId, ExpenseRepository.Filter filter, Long cursor, int limit) {
		if (filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to())) {
			throw new InvalidRequestException(List.of("from"));
		}
		return new Listing(expenses.list(tenantId, filter, cursor, limit), expenses.total(tenantId, filter));
	}

	static String requestHash(NewExpense request) {
		return RequestHash.of(String.join("\n",
				RequestHash.text(request.storeId()),
				request.category().name(),
				Long.toString(request.amountCents()),
				request.expenseDate().toString(),
				RequestHash.text(request.description()),
				RequestHash.text(request.supplierReference())));
	}

	public record Listing(Page<Expense> page, long totalCents) {
	}
}
