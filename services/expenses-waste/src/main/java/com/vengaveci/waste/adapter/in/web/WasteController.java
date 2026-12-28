package com.vengaveci.waste.adapter.in.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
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

import com.vengaveci.waste.application.usecase.NewWaste;
import com.vengaveci.waste.application.usecase.Recorded;
import com.vengaveci.waste.application.usecase.WasteUseCase;
import com.vengaveci.waste.domain.Page;
import com.vengaveci.waste.domain.WasteItem;
import com.vengaveci.waste.domain.WasteReason;
import com.vengaveci.waste.domain.WasteRecord;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Waste (merma) records (AM-66). The tenant always comes from the verified token. */
@RestController
@RequestMapping("/api/v1/waste")
public class WasteController {

	private static final int DEFAULT_LIMIT = 50;
	private static final int MAX_LIMIT = 200;

	private final WasteUseCase waste;
	private final CallerTenantResolver callerTenant;

	public WasteController(WasteUseCase waste, CallerTenantResolver callerTenant) {
		this.waste = waste;
		this.callerTenant = callerTenant;
	}

	@PostMapping
	@PreAuthorize("@wasteAccess.permits(authentication, 'RECORD_WASTE')")
	public ResponseEntity<WasteResponse> record(
			@RequestHeader(name = RequestValues.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
			@Valid @RequestBody CreateWasteRequest request,
			@AuthenticationPrincipal Jwt jwt,
			HttpServletRequest httpRequest) {
		UUID tenantId = callerTenant.resolve(jwt);
		String key = RequestValues.idempotencyKey(idempotencyKey);
		List<NewWaste.Item> items = new ArrayList<>();
		for (int index = 0; index < request.items().size(); index++) {
			WasteItemRequest item = request.items().get(index);
			items.add(new NewWaste.Item(
					RequestValues.uuid(item.productId(), "items[" + index + "].productId"),
					item.quantity(),
					item.reason()));
		}
		Recorded<WasteRecord> result = waste.record(
				tenantId,
				jwt.getSubject(),
				ApiErrorResponseWriter.correlationId(httpRequest),
				key,
				new NewWaste(
						RequestValues.optionalUuid(request.storeId(), "storeId"),
						request.occurredAt(),
						request.note() == null || request.note().isBlank() ? null : request.note().strip(),
						items));
		return ResponseEntity.status(HttpStatus.CREATED)
				.header(ExpenseController.REPLAYED_HEADER, Boolean.toString(result.replayed()))
				.body(WasteResponse.from(result.value()));
	}

	@GetMapping
	@PreAuthorize("@wasteAccess.permits(authentication, 'READ_WASTE')")
	public WasteListResponse list(
			@RequestParam(required = false) String from,
			@RequestParam(required = false) String to,
			@RequestParam(required = false) Integer limit,
			@RequestParam(required = false) String cursor,
			@AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		Page<WasteRecord> page = waste.list(
				tenantId,
				RequestValues.date(from, "from"),
				RequestValues.date(to, "to"),
				RequestValues.cursor(cursor),
				RequestValues.limit(limit, DEFAULT_LIMIT, MAX_LIMIT));
		return new WasteListResponse(
				page.items().stream().map(WasteResponse::from).toList(),
				page.nextCursor() == null ? null : page.nextCursor().toString());
	}

	@GetMapping("/{wasteId}")
	@PreAuthorize("@wasteAccess.permits(authentication, 'READ_WASTE')")
	public WasteResponse get(@PathVariable String wasteId, @AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		return WasteResponse.from(waste.get(tenantId, RequestValues.uuid(wasteId, "wasteId")));
	}

	public record CreateWasteRequest(
			String storeId,
			Instant occurredAt,
			@Size(max = 200) String note,
			@NotNull @Size(min = 1, max = WasteRecord.MAX_ITEMS) List<@Valid @NotNull WasteItemRequest> items) {
	}

	public record WasteItemRequest(
			@NotNull String productId,
			@NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("1000000") @Digits(integer = 7, fraction = 3)
			BigDecimal quantity,
			@NotNull WasteReason reason) {
	}

	public record WasteResponse(
			String wasteId,
			String tenantId,
			String storeId,
			Instant occurredAt,
			String note,
			Instant createdAt,
			List<WasteItemResponse> items) {

		static WasteResponse from(WasteRecord record) {
			return new WasteResponse(
					record.id().toString(),
					record.tenantId().toString(),
					record.storeId() == null ? null : record.storeId().toString(),
					record.occurredAt(),
					record.note(),
					record.createdAt(),
					record.items().stream().map(WasteItemResponse::from).toList());
		}
	}

	public record WasteItemResponse(int lineNumber, String productId, BigDecimal quantity, WasteReason reason) {

		static WasteItemResponse from(WasteItem item) {
			return new WasteItemResponse(item.lineNumber(), item.productId().toString(), item.quantity(),
					item.reason());
		}
	}

	public record WasteListResponse(List<WasteResponse> items, String nextCursor) {
	}
}
