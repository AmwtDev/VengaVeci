package com.vengaveci.storefront.application.usecase;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.storefront.application.exception.OrderNotFoundException;
import com.vengaveci.storefront.application.port.out.OrderRepository;
import com.vengaveci.storefront.application.port.out.PromotionProjection;
import com.vengaveci.storefront.domain.OrderRuleException;
import com.vengaveci.storefront.domain.OrderRuleException.Reason;
import com.vengaveci.storefront.domain.OrderStatus;
import com.vengaveci.storefront.domain.PickupOrder;

/**
 * Store staff move an order of their tenant through its states (S7-05). Each change writes OrderStatusChanged.v1,
 * and the pickup also OrderPickedUp.v1, in the same transaction. A cancellation frees the order's baskets.
 */
@Service
public class OrderLifecycleUseCase {

	private final OrderRepository orders;
	private final PromotionProjection promotions;
	private final Clock clock;

	public OrderLifecycleUseCase(OrderRepository orders, PromotionProjection promotions, Clock clock) {
		this.orders = orders;
		this.promotions = promotions;
		this.clock = clock;
	}

	@Transactional
	public PickupOrder changeStatus(UUID tenantId, UUID orderId, OrderStatus target, String actor,
			String correlationId) {
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		PickupOrder order = orders.lockForTenant(tenantId, orderId).orElseThrow(OrderNotFoundException::new);
		OrderStatus current = order.statusAt(now);
		if (current == OrderStatus.EXPIRED) {
			throw new OrderRuleException(Reason.ORDER_EXPIRED, List.of());
		}
		if (!current.canMoveTo(target)) {
			throw new OrderRuleException(Reason.INVALID_TRANSITION, List.of("status"));
		}
		PickupOrder changed = order.withStatus(target, now);
		orders.changeStatus(changed, current, target, actor, now);
		if (target == OrderStatus.CANCELLED) {
			promotions.releaseOrder(orderId);
		}
		orders.insertOutboxEvent(tenantId, OrderEvents.statusChanged(changed, current, now, correlationId));
		if (target == OrderStatus.PICKED_UP) {
			orders.insertOutboxEvent(tenantId, OrderEvents.pickedUp(changed, now, correlationId));
		}
		return changed;
	}
}
