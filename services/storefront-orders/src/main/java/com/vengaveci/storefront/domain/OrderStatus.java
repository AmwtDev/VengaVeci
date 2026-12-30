package com.vengaveci.storefront.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Pickup order states (Sprint 7, S7-05; API spec section 6). The store moves an order forward one step at a time,
 * may skip PREPARING, and may cancel it until it is picked up. EXPIRED is derived: an open order whose pickup
 * window has ended.
 */
public enum OrderStatus {
	CREATED,
	CONFIRMED,
	PREPARING,
	READY_FOR_PICKUP,
	PICKED_UP,
	CANCELLED,
	EXPIRED;

	private static final Map<OrderStatus, Set<OrderStatus>> NEXT = Map.of(
			CREATED, EnumSet.of(CONFIRMED, CANCELLED),
			CONFIRMED, EnumSet.of(PREPARING, READY_FOR_PICKUP, CANCELLED),
			PREPARING, EnumSet.of(READY_FOR_PICKUP, CANCELLED),
			READY_FOR_PICKUP, EnumSet.of(PICKED_UP, CANCELLED));

	public boolean isOpen() {
		return NEXT.containsKey(this);
	}

	public boolean canMoveTo(OrderStatus target) {
		return NEXT.getOrDefault(this, Set.of()).contains(target);
	}
}
