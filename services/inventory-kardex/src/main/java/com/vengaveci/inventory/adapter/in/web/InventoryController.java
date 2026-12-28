package com.vengaveci.inventory.adapter.in.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.vengaveci.inventory.application.usecase.NewReceipt;
import com.vengaveci.inventory.application.usecase.ReceiptResult;
import com.vengaveci.inventory.application.usecase.RecordReceiptUseCase;
import com.vengaveci.inventory.application.usecase.StockQueryUseCase;
import com.vengaveci.inventory.domain.Balance;
import com.vengaveci.inventory.domain.KardexPage;
import com.vengaveci.inventory.domain.Movement;
import com.vengaveci.inventory.domain.ReceiptLine;
import com.vengaveci.inventory.domain.ReceivedLot;
import com.vengaveci.inventory.domain.StockReceipt;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Stock receipts and the stock ledger. The tenant always comes from the verified token. */
@RestController
@RequestMapping("/api/v1/inventory")
public class InventoryController {

	static final String REPLAYED_HEADER = "Idempotent-Replayed";
	private static final int DEFAULT_KARDEX_LIMIT = 50;
	private static final int MAX_KARDEX_LIMIT = 200;
	private static final int MAX_BALANCE_PRODUCTS = 100;

	private final RecordReceiptUseCase recordReceipt;
	private final StockQueryUseCase stockQuery;
	private final CallerTenantResolver callerTenant;

	public InventoryController(
			RecordReceiptUseCase recordReceipt,
			StockQueryUseCase stockQuery,
			CallerTenantResolver callerTenant) {
		this.recordReceipt = recordReceipt;
		this.stockQuery = stockQuery;
		this.callerTenant = callerTenant;
	}

	@PostMapping("/receipts")
	@PreAuthorize("@inventoryAccess.permits(authentication, 'RECORD_RECEIPT')")
	public ResponseEntity<ReceiptResponse> recordReceipt(
			@RequestHeader(name = RequestValues.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
			@Valid @RequestBody CreateReceiptRequest request,
			@AuthenticationPrincipal Jwt jwt,
			HttpServletRequest httpRequest) {
		UUID tenantId = callerTenant.resolve(jwt);
		String key = RequestValues.idempotencyKey(idempotencyKey);
		List<ReceiptLine> lines = new ArrayList<>();
		for (int index = 0; index < request.items().size(); index++) {
			ReceiptLineRequest item = request.items().get(index);
			lines.add(new ReceiptLine(
					RequestValues.uuid(item.productId(), "items[" + index + "].productId"),
					item.quantity(),
					item.unitCostCents(),
					item.expiresOn()));
		}
		ReceiptResult result = recordReceipt.record(
				tenantId,
				jwt.getSubject(),
				ApiErrorResponseWriter.correlationId(httpRequest),
				key,
				new NewReceipt(request.supplierReference(), request.receivedAt(), lines));
		return ResponseEntity.status(HttpStatus.CREATED)
				.header(REPLAYED_HEADER, Boolean.toString(result.replayed()))
				.body(ReceiptResponse.from(result.receipt()));
	}

	@GetMapping("/kardex")
	@PreAuthorize("@inventoryAccess.permits(authentication, 'READ_KARDEX')")
	public KardexResponse kardex(
			@RequestParam(required = false) String productId,
			@RequestParam(required = false) Integer limit,
			@RequestParam(required = false) String cursor,
			@AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		return KardexResponse.from(stockQuery.kardex(
				tenantId,
				RequestValues.uuid(productId, "productId"),
				RequestValues.cursor(cursor),
				RequestValues.limit(limit, DEFAULT_KARDEX_LIMIT, MAX_KARDEX_LIMIT)));
	}

	@GetMapping("/balances")
	@PreAuthorize("@inventoryAccess.permits(authentication, 'READ_BALANCES')")
	public BalanceListResponse balances(
			@RequestParam(name = "productId", required = false) List<String> productIds,
			@AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		Set<UUID> ids = new LinkedHashSet<>();
		if (productIds != null) {
			if (productIds.size() > MAX_BALANCE_PRODUCTS) {
				throw RequestValues.invalid("productId");
			}
			for (String productId : productIds) {
				ids.add(RequestValues.uuid(productId, "productId"));
			}
		}
		return new BalanceListResponse(stockQuery.balances(tenantId, ids).stream()
				.map(BalanceResponse::from)
				.toList());
	}

	public record CreateReceiptRequest(
			@Size(max = 120) String supplierReference,
			Instant receivedAt,
			@NotNull @Size(min = 1, max = 100) List<@Valid @NotNull ReceiptLineRequest> items) {
	}

	public record ReceiptLineRequest(
			@NotNull String productId,
			@NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("1000000") @Digits(integer = 7, fraction = 3)
			BigDecimal quantity,
			@NotNull @Min(0) @Max(ReceiptLine.MAX_UNIT_COST_CENTS) Long unitCostCents,
			LocalDate expiresOn) {
	}

	public record ReceiptResponse(
			String receiptId,
			String tenantId,
			String supplierReference,
			Instant receivedAt,
			Instant createdAt,
			List<ReceivedLotResponse> items) {

		static ReceiptResponse from(StockReceipt receipt) {
			return new ReceiptResponse(
					receipt.id().toString(),
					receipt.tenantId().toString(),
					receipt.supplierReference(),
					receipt.receivedAt(),
					receipt.createdAt(),
					receipt.lots().stream().map(ReceivedLotResponse::from).toList());
		}
	}

	public record ReceivedLotResponse(
			String lotId,
			String productId,
			BigDecimal quantity,
			long unitCostCents,
			LocalDate expiresOn,
			BigDecimal balanceAfter) {

		static ReceivedLotResponse from(ReceivedLot lot) {
			return new ReceivedLotResponse(
					lot.lotId().toString(),
					lot.productId().toString(),
					lot.quantity(),
					lot.unitCostCents(),
					lot.expiresOn(),
					lot.balanceAfter());
		}
	}

	public record KardexResponse(
			String productId,
			BigDecimal onHand,
			List<MovementResponse> items,
			String nextCursor) {

		static KardexResponse from(KardexPage page) {
			return new KardexResponse(
					page.productId().toString(),
					page.onHand(),
					page.movements().stream().map(MovementResponse::from).toList(),
					page.nextCursor() == null ? null : page.nextCursor().toString());
		}
	}

	public record MovementResponse(
			String movementId,
			String type,
			BigDecimal quantityDelta,
			BigDecimal balanceAfter,
			Long unitCostCents,
			String lotId,
			String referenceType,
			String referenceId,
			Instant occurredAt) {

		static MovementResponse from(Movement movement) {
			return new MovementResponse(
					movement.id().toString(),
					movement.type().name(),
					movement.quantityDelta(),
					movement.balanceAfter(),
					movement.unitCostCents(),
					movement.lotId() == null ? null : movement.lotId().toString(),
					movement.referenceType(),
					movement.referenceId(),
					movement.occurredAt());
		}
	}

	public record BalanceResponse(String productId, BigDecimal onHand, Instant updatedAt) {

		static BalanceResponse from(Balance balance) {
			return new BalanceResponse(balance.productId().toString(), balance.onHand(), balance.updatedAt());
		}
	}

	public record BalanceListResponse(List<BalanceResponse> items) {
	}
}
