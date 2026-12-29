package com.vengaveci.storefront.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class OrderStatusTests {

	@Test
	void ordersMoveForwardOneStepMaySkipPreparingAndMayBeCancelledUntilPickup() {
		assertTrue(OrderStatus.CREATED.canMoveTo(OrderStatus.CONFIRMED));
		assertTrue(OrderStatus.CONFIRMED.canMoveTo(OrderStatus.PREPARING));
		assertTrue(OrderStatus.CONFIRMED.canMoveTo(OrderStatus.READY_FOR_PICKUP));
		assertTrue(OrderStatus.PREPARING.canMoveTo(OrderStatus.READY_FOR_PICKUP));
		assertTrue(OrderStatus.READY_FOR_PICKUP.canMoveTo(OrderStatus.PICKED_UP));
		for (OrderStatus open : List.of(OrderStatus.CREATED, OrderStatus.CONFIRMED, OrderStatus.PREPARING,
				OrderStatus.READY_FOR_PICKUP)) {
			assertTrue(open.canMoveTo(OrderStatus.CANCELLED), open.name());
			assertTrue(open.isOpen(), open.name());
		}

		assertFalse(OrderStatus.CREATED.canMoveTo(OrderStatus.READY_FOR_PICKUP));
		assertFalse(OrderStatus.CREATED.canMoveTo(OrderStatus.PICKED_UP));
		assertFalse(OrderStatus.PREPARING.canMoveTo(OrderStatus.CONFIRMED));
		for (OrderStatus done : List.of(OrderStatus.PICKED_UP, OrderStatus.CANCELLED, OrderStatus.EXPIRED)) {
			assertFalse(done.isOpen(), done.name());
			for (OrderStatus target : OrderStatus.values()) {
				assertFalse(done.canMoveTo(target), done + " to " + target);
			}
		}
	}

	@Test
	void anOpenOrderExpiresAtTheEndOfItsPickupWindow() {
		Instant pickupBy = Instant.parse("2026-12-31T05:00:00Z");
		PickupOrder order = new PickupOrder(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "customer-1",
				OrderStatus.READY_FOR_PICKUP, List.of(new OrderItem(1, UUID.randomUUID(), "Canasta", 765)), 765,
				pickupBy, "c1", pickupBy.minusSeconds(3600), pickupBy.minusSeconds(3600));
		assertEquals(OrderStatus.READY_FOR_PICKUP, order.statusAt(pickupBy.minusMillis(1)));
		assertEquals(OrderStatus.EXPIRED, order.statusAt(pickupBy));
		assertEquals(OrderStatus.PICKED_UP,
				order.withStatus(OrderStatus.PICKED_UP, pickupBy.minusSeconds(1)).statusAt(pickupBy.plusSeconds(1)));
	}
}
