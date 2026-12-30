package com.vengaveci.storefront.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A pickup order at one store (BR-04). The tenant is the store's, taken from the published promotions, never from
 * the customer. The order must be picked up before {@code pickupBy}, the earliest end of its promotions' validity.
 */
public record PickupOrder(
		UUID id,
		UUID tenantId,
		UUID storeId,
		String customerId,
		OrderStatus status,
		List<OrderItem> items,
		long totalCents,
		Instant pickupBy,
		String correlationId,
		Instant createdAt,
		Instant updatedAt) {

	public PickupOrder {
		items = List.copyOf(items);
	}

	public OrderStatus statusAt(Instant now) {
		return status.isOpen() && !now.isBefore(pickupBy) ? OrderStatus.EXPIRED : status;
	}

	public PickupOrder withStatus(OrderStatus newStatus, Instant at) {
		return new PickupOrder(id, tenantId, storeId, customerId, newStatus, items, totalCents, pickupBy,
				correlationId, createdAt, at);
	}
}
