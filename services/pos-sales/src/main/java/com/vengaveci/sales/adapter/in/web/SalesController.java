package com.vengaveci.sales.adapter.in.web;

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

import com.vengaveci.sales.application.port.out.StockAvailability;
import com.vengaveci.sales.application.usecase.NewSale;
import com.vengaveci.sales.application.usecase.RecordSaleUseCase;
import com.vengaveci.sales.application.usecase.SaleQueryUseCase;
import com.vengaveci.sales.application.usecase.SaleResult;
import com.vengaveci.sales.domain.PaymentMethod;
import com.vengaveci.sales.domain.Sale;
import com.vengaveci.sales.domain.SaleLine;
import com.vengaveci.sales.domain.SalePage;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** POS sales. The tenant always comes from the verified token, and prices always come from the catalog. */
@RestController
@RequestMapping("/api/v1/sales")
public class SalesController {

	static final String REPLAYED_HEADER = "Idempotent-Replayed";
	private static final int DEFAULT_LIMIT = 50;
	private static final int MAX_LIMIT = 100;

	private final RecordSaleUseCase recordSale;
	private final SaleQueryUseCase saleQuery;
	private final CallerTenantResolver callerTenant;
	private final StockAvailability stockAvailability;

	public SalesController(
			RecordSaleUseCase recordSale,
			SaleQueryUseCase saleQuery,
			CallerTenantResolver callerTenant,
			StockAvailability stockAvailability) {
		this.recordSale = recordSale;
		this.saleQuery = saleQuery;
		this.callerTenant = callerTenant;
		this.stockAvailability = stockAvailability;
	}

	@PostMapping
	@PreAuthorize("@salesAccess.permits(authentication, 'RECORD_SALE')")
	public ResponseEntity<SaleResponse> recordSale(
			@RequestHeader(name = RequestValues.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
			@Valid @RequestBody RecordSaleRequest request,
			@AuthenticationPrincipal Jwt jwt,
			HttpServletRequest httpRequest) {
		UUID tenantId = callerTenant.resolve(jwt);
		String key = RequestValues.requiredIdempotencyKey(idempotencyKey);
		List<NewSale.Line> lines = new ArrayList<>();
		for (int index = 0; index < request.items().size(); index++) {
			SaleItemRequest item = request.items().get(index);
			lines.add(new NewSale.Line(
					RequestValues.uuid(item.productId(), "items[" + index + "].productId"),
					item.quantity(),
					item.clientUnitPriceCents()));
		}
		SaleResult result = recordSale.record(
				tenantId,
				jwt.getSubject(),
				ApiErrorResponseWriter.correlationId(httpRequest),
				jwt.getTokenValue(),
				key,
				new NewSale(
						RequestValues.optionalUuid(request.storeId(), "storeId"),
						request.paymentMethod(),
						request.clientOccurredAt(),
						lines));
		return ResponseEntity.status(HttpStatus.CREATED)
				.header(REPLAYED_HEADER, Boolean.toString(result.replayed()))
				.body(SaleResponse.from(result.sale()));
	}

	@GetMapping("/{saleId}")
	@PreAuthorize("@salesAccess.permits(authentication, 'READ_SALE')")
	public SaleResponse sale(@PathVariable String saleId, @AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		return SaleResponse.from(saleQuery.get(tenantId, RequestValues.uuid(saleId, "saleId")));
	}

	@GetMapping
	@PreAuthorize("@salesAccess.permits(authentication, 'LIST_SALES')")
	public SaleListResponse sales(
			@RequestParam(required = false) Integer limit,
			@RequestParam(required = false) String cursor,
			@AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		SalePage page = saleQuery.list(
				tenantId,
				RequestValues.optionalUuid(cursor, "cursor"),
				RequestValues.limit(limit, DEFAULT_LIMIT, MAX_LIMIT));
		return new SaleListResponse(page.sales().stream().map(SaleResponse::from).toList(), page.nextCursor());
	}

	/** Stock check for the POS screen (AM-51). It never blocks a sale; source FALLBACK means Inventory did not answer. */
	@PostMapping("/availability")
	@PreAuthorize("@salesAccess.permits(authentication, 'CHECK_AVAILABILITY')")
	public AvailabilityResponse availability(
			@Valid @RequestBody AvailabilityRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		callerTenant.resolve(jwt);
		List<StockAvailability.Item> items = new ArrayList<>();
		for (int index = 0; index < request.items().size(); index++) {
			AvailabilityItemRequest item = request.items().get(index);
			items.add(new StockAvailability.Item(
					RequestValues.uuid(item.productId(), "items[" + index + "].productId"),
					item.quantity().setScale(3, java.math.RoundingMode.UNNECESSARY)));
		}
		StockAvailability.Result result = stockAvailability.check(jwt.getTokenValue(), items);
		return new AvailabilityResponse(result.source().name(), result.items().stream()
				.map(item -> new AvailabilityItemResponse(
						item.productId().toString(), item.onHand(), item.status().name()))
				.toList());
	}

	public record AvailabilityRequest(
			@NotNull @Size(min = 1, max = 100) List<@Valid @NotNull AvailabilityItemRequest> items) {
	}

	public record AvailabilityItemRequest(
			@NotNull String productId,
			@NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("10000") @Digits(integer = 5, fraction = 3)
			BigDecimal quantity) {
	}

	public record AvailabilityItemResponse(String productId, BigDecimal onHand, String status) {
	}

	public record AvailabilityResponse(String source, List<AvailabilityItemResponse> items) {
	}

	public record RecordSaleRequest(
			String storeId,
			@NotNull PaymentMethod paymentMethod,
			Instant clientOccurredAt,
			@NotNull @Size(min = 1, max = 50) List<@Valid @NotNull SaleItemRequest> items) {
	}

	public record SaleItemRequest(
			@NotNull String productId,
			@NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("10000") @Digits(integer = 5, fraction = 3)
			BigDecimal quantity,
			@NotNull @Min(0) @Max(100_000_000) Long clientUnitPriceCents) {
	}

	public record SaleResponse(
			String saleId,
			String tenantId,
			String storeId,
			String status,
			String paymentMethod,
			long totalCents,
			List<SaleLineResponse> items,
			String correlationId,
			Instant clientOccurredAt,
			Instant occurredAt) {

		static SaleResponse from(Sale sale) {
			return new SaleResponse(
					sale.id().toString(),
					sale.tenantId().toString(),
					sale.storeId() == null ? null : sale.storeId().toString(),
					sale.status().name(),
					sale.paymentMethod().name(),
					sale.totalCents(),
					sale.lines().stream().map(SaleLineResponse::from).toList(),
					sale.correlationId(),
					sale.clientOccurredAt(),
					sale.occurredAt());
		}
	}

	public record SaleLineResponse(
			String productId,
			String productName,
			BigDecimal quantity,
			long unitPriceCents,
			long lineTotalCents) {

		static SaleLineResponse from(SaleLine line) {
			return new SaleLineResponse(
					line.productId().toString(),
					line.productName(),
					line.quantity(),
					line.unitPriceCents(),
					line.lineTotalCents());
		}
	}

	public record SaleListResponse(List<SaleResponse> items, String nextCursor) {
	}
}
