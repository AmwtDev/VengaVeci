package com.vengaveci.waste.adapter.in.web;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.vengaveci.waste.application.port.out.ExpenseRepository;
import com.vengaveci.waste.application.usecase.ExpenseUseCase;
import com.vengaveci.waste.application.usecase.NewExpense;
import com.vengaveci.waste.application.usecase.Recorded;
import com.vengaveci.waste.domain.Expense;
import com.vengaveci.waste.domain.ExpenseCategory;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Operating expenses (AM-65). The tenant always comes from the verified token. */
@RestController
@RequestMapping("/api/v1/expenses")
public class ExpenseController {

	static final String REPLAYED_HEADER = "Idempotent-Replayed";
	private static final int DEFAULT_LIMIT = 50;
	private static final int MAX_LIMIT = 200;

	private final ExpenseUseCase expenses;
	private final CallerTenantResolver callerTenant;

	public ExpenseController(ExpenseUseCase expenses, CallerTenantResolver callerTenant) {
		this.expenses = expenses;
		this.callerTenant = callerTenant;
	}

	@PostMapping
	@PreAuthorize("@wasteAccess.permits(authentication, 'RECORD_EXPENSE')")
	public ResponseEntity<ExpenseResponse> record(
			@RequestHeader(name = RequestValues.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
			@Valid @RequestBody CreateExpenseRequest request,
			@AuthenticationPrincipal Jwt jwt,
			HttpServletRequest httpRequest) {
		UUID tenantId = callerTenant.resolve(jwt);
		String key = RequestValues.idempotencyKey(idempotencyKey);
		Recorded<Expense> result = expenses.record(
				tenantId,
				jwt.getSubject(),
				ApiErrorResponseWriter.correlationId(httpRequest),
				key,
				new NewExpense(
						RequestValues.optionalUuid(request.storeId(), "storeId"),
						request.category(),
						request.amountCents(),
						request.expenseDate(),
						blankToNull(request.description()),
						blankToNull(request.supplierReference())));
		return ResponseEntity.status(HttpStatus.CREATED)
				.header(REPLAYED_HEADER, Boolean.toString(result.replayed()))
				.body(ExpenseResponse.from(result.value()));
	}

	@GetMapping
	@PreAuthorize("@wasteAccess.permits(authentication, 'READ_EXPENSES')")
	public ExpenseListResponse list(
			@RequestParam(required = false) String from,
			@RequestParam(required = false) String to,
			@RequestParam(required = false) String category,
			@RequestParam(required = false) Integer limit,
			@RequestParam(required = false) String cursor,
			@AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		ExpenseUseCase.Listing listing = expenses.list(
				tenantId,
				new ExpenseRepository.Filter(
						RequestValues.date(from, "from"),
						RequestValues.date(to, "to"),
						RequestValues.enumValue(ExpenseCategory.class, category, "category")),
				RequestValues.cursor(cursor),
				RequestValues.limit(limit, DEFAULT_LIMIT, MAX_LIMIT));
		return new ExpenseListResponse(
				listing.page().items().stream().map(ExpenseResponse::from).toList(),
				listing.totalCents(),
				listing.page().nextCursor() == null ? null : listing.page().nextCursor().toString());
	}

	@GetMapping("/{expenseId}")
	@PreAuthorize("@wasteAccess.permits(authentication, 'READ_EXPENSES')")
	public ExpenseResponse get(@PathVariable String expenseId, @AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		return ExpenseResponse.from(expenses.get(tenantId, RequestValues.uuid(expenseId, "expenseId")));
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

	public record CreateExpenseRequest(
			String storeId,
			@NotNull ExpenseCategory category,
			@NotNull @Min(1) @Max(Expense.MAX_AMOUNT_CENTS) Long amountCents,
			@NotNull LocalDate expenseDate,
			@Size(max = 200) String description,
			@Size(max = 120) String supplierReference) {
	}

	public record ExpenseResponse(
			String expenseId,
			String tenantId,
			String storeId,
			ExpenseCategory category,
			long amountCents,
			LocalDate expenseDate,
			String description,
			String supplierReference,
			Instant createdAt) {

		static ExpenseResponse from(Expense expense) {
			return new ExpenseResponse(
					expense.id().toString(),
					expense.tenantId().toString(),
					expense.storeId() == null ? null : expense.storeId().toString(),
					expense.category(),
					expense.amountCents(),
					expense.expenseDate(),
					expense.description(),
					expense.supplierReference(),
					expense.createdAt());
		}
	}

	public record ExpenseListResponse(List<ExpenseResponse> items, long totalCents, String nextCursor) {
	}
}
