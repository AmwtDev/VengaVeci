package com.vengaveci.storefront.adapter.in.web;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.vengaveci.storefront.application.usecase.OrderLifecycleUseCase;
import com.vengaveci.storefront.application.usecase.OrderQueryUseCase;
import com.vengaveci.storefront.application.usecase.PlaceOrderUseCase;
import com.vengaveci.storefront.application.usecase.Recorded;
import com.vengaveci.storefront.domain.OrderItem;
import com.vengaveci.storefront.domain.OrderStatus;
import com.vengaveci.storefront.domain.Page;
import com.vengaveci.storefront.domain.PickupOrder;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Pickup orders (API spec 3.3). A customer places orders and sees their own; OWNER and CASHIER see and move their
 * tenant's orders. The tenant always comes from the token for staff, and from the store's promotions for a new
 * order, never from the request.
 */
@RestController
@RequestMapping("/api/v1/orders")
public class OrdersController {

	static final String REPLAYED_HEADER = "Idempotent-Replayed";
	private static final int DEFAULT_LIMIT = 20;
	private static final int MAX_LIMIT = 100;

	private final PlaceOrderUseCase placeOrder;
	private final OrderLifecycleUseCase lifecycle;
	private final OrderQueryUseCase query;
	private final CallerTenantResolver callerTenant;
	private final OrdersAccess access;

	public OrdersController(PlaceOrderUseCase placeOrder, OrderLifecycleUseCase lifecycle, OrderQueryUseCase query,
			CallerTenantResolver callerTenant, OrdersAccess access) {
		this.placeOrder = placeOrder;
		this.lifecycle = lifecycle;
		this.query = query;
		this.callerTenant = callerTenant;
		this.access = access;
	}

	@PostMapping
	@PreAuthorize("@ordersAccess.permits(authentication, 'PLACE_ORDER')")
	public ResponseEntity<OrderResponse> place(
			@RequestHeader(name = RequestValues.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
			@Valid @RequestBody PlaceOrderRequest request,
			@AuthenticationPrincipal Jwt jwt,
			HttpServletRequest httpRequest) {
		String key = RequestValues.idempotencyKey(idempotencyKey);
		if (key == null) {
			throw RequestValues.invalid(RequestValues.IDEMPOTENCY_KEY_HEADER);
		}
		List<UUID> promotionIds = new ArrayList<>();
		for (int index = 0; index < request.items().size(); index++) {
			promotionIds.add(RequestValues.uuid(request.items().get(index).promotionId(),
					"items[" + index + "].promotionId"));
		}
		Recorded<PickupOrder> placed = placeOrder.place(jwt.getSubject(),
				ApiErrorResponseWriter.correlationId(httpRequest), key, promotionIds);
		return ResponseEntity.status(HttpStatus.CREATED)
				.header(REPLAYED_HEADER, Boolean.toString(placed.replayed()))
				.body(OrderResponse.from(placed.value(), query.now()));
	}

	@GetMapping("/{orderId}")
	@PreAuthorize("@ordersAccess.permits(authentication, 'READ_ORDER')")
	public OrderResponse order(@PathVariable String orderId, Authentication authentication,
			@AuthenticationPrincipal Jwt jwt) {
		return OrderResponse.from(query.get(access.viewer(authentication, jwt),
				RequestValues.uuid(orderId, "orderId")), query.now());
	}

	@GetMapping
	@PreAuthorize("@ordersAccess.permits(authentication, 'LIST_ORDERS')")
	public OrderListResponse orders(
			@RequestParam(required = false) Integer limit,
			@RequestParam(required = false) String cursor,
			Authentication authentication,
			@AuthenticationPrincipal Jwt jwt) {
		Page<PickupOrder> page = query.list(access.viewer(authentication, jwt), RequestValues.cursor(cursor),
				RequestValues.limit(limit, DEFAULT_LIMIT, MAX_LIMIT));
		Instant now = query.now();
		return new OrderListResponse(page.items().stream().map(order -> OrderResponse.from(order, now)).toList(),
				page.nextCursor() == null ? null : page.nextCursor().toString());
	}

	@PatchMapping("/{orderId}/status")
	@PreAuthorize("@ordersAccess.permits(authentication, 'CHANGE_ORDER_STATUS')")
	public OrderResponse changeStatus(
			@PathVariable String orderId,
			@Valid @RequestBody StatusChangeRequest request,
			@AuthenticationPrincipal Jwt jwt,
			HttpServletRequest httpRequest) {
		UUID tenantId = callerTenant.resolve(jwt);
		OrderStatus target = RequestValues.enumValue(OrderStatus.class, request.status(), "status");
		PickupOrder changed = lifecycle.changeStatus(tenantId, RequestValues.uuid(orderId, "orderId"), target,
				jwt.getSubject(), ApiErrorResponseWriter.correlationId(httpRequest));
		return OrderResponse.from(changed, query.now());
	}

	public record PlaceOrderRequest(
			@NotNull @Size(min = 1, max = PlaceOrderUseCase.MAX_ITEMS) List<@Valid @NotNull OrderItemRequest> items) {
	}

	public record OrderItemRequest(@NotNull String promotionId) {
	}

	public record StatusChangeRequest(@NotNull String status) {
	}

	public record OrderResponse(
			String orderId,
			String tenantId,
			String storeId,
			String status,
			List<OrderItemResponse> items,
			long totalCents,
			Instant pickupBy,
			Instant createdAt,
			Instant updatedAt) {

		static OrderResponse from(PickupOrder order, Instant now) {
			return new OrderResponse(
					order.id().toString(),
					order.tenantId().toString(),
					order.storeId().toString(),
					order.statusAt(now).name(),
					order.items().stream().map(OrderItemResponse::from).toList(),
					order.totalCents(),
					order.pickupBy(),
					order.createdAt(),
					order.updatedAt());
		}
	}

	public record OrderItemResponse(String promotionId, String title, long priceCents) {

		static OrderItemResponse from(OrderItem item) {
			return new OrderItemResponse(item.promotionId().toString(), item.title(), item.priceCents());
		}
	}

	public record OrderListResponse(List<OrderResponse> items, String nextCursor) {
	}
}
