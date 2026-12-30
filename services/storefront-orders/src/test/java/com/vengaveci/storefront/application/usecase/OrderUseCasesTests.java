package com.vengaveci.storefront.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vengaveci.storefront.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.storefront.application.exception.InvalidRequestException;
import com.vengaveci.storefront.application.exception.OrderNotFoundException;
import com.vengaveci.storefront.application.usecase.OrderQueryUseCase.Viewer;
import com.vengaveci.storefront.domain.OrderRuleException;
import com.vengaveci.storefront.domain.OrderRuleException.Reason;
import com.vengaveci.storefront.domain.OrderStatus;
import com.vengaveci.storefront.domain.PickupOrder;
import com.vengaveci.storefront.domain.PublishedPromotion;

class OrderUseCasesTests {

	private static final Instant NOW = Instant.parse("2026-12-29T15:00:00Z");
	private static final UUID TENANT_A = UUID.randomUUID();
	private static final UUID TENANT_B = UUID.randomUUID();
	private static final UUID STORE_A = UUID.randomUUID();
	private static final UUID STORE_B = UUID.randomUUID();

	private final InMemoryStorefront store = new InMemoryStorefront();
	private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
	private final StorefrontUseCase storefront = new StorefrontUseCase(store, clock);
	private final PlaceOrderUseCase place = new PlaceOrderUseCase(store, store, clock);
	private final OrderLifecycleUseCase lifecycle = new OrderLifecycleUseCase(store, store, clock);
	private final OrderQueryUseCase query = new OrderQueryUseCase(store, clock);

	private UUID published(UUID tenant, UUID storeId, long price, Instant validUntil) {
		UUID id = UUID.randomUUID();
		storefront.project(UUID.randomUUID(), "PromotionPublished.v1", new PublishedPromotion(id, tenant, storeId,
				"Canasta", List.of(new PublishedPromotion.Item(UUID.randomUUID(), new BigDecimal("2.000"))), price,
				NOW.minusSeconds(3600), validUntil, NOW.minusSeconds(60), null));
		return id;
	}

	private UUID published(UUID tenant, UUID storeId, long price) {
		return published(tenant, storeId, price, NOW.plusSeconds(86_400));
	}

	@Test
	void aDuplicateEventProjectsNothingAndOnlyAvailableBasketsAreListed() {
		UUID eventId = UUID.randomUUID();
		PublishedPromotion promotion = new PublishedPromotion(UUID.randomUUID(), TENANT_A, STORE_A, "Leche",
				List.of(new PublishedPromotion.Item(UUID.randomUUID(), BigDecimal.ONE)), 500, NOW.minusSeconds(10),
				NOW.plusSeconds(600), NOW, null);
		assertTrue(storefront.project(eventId, "PromotionPublished.v1", promotion));
		assertEquals(false, storefront.project(eventId, "PromotionPublished.v1", promotion));
		published(TENANT_A, STORE_A, 300, NOW.minusSeconds(1));
		UUID taken = published(TENANT_A, STORE_A, 400);
		place.place("customer-1", "c1", "k0", List.of(taken));

		assertEquals(List.of(promotion.promotionId()), storefront.availablePromotions(STORE_A).stream()
				.map(PublishedPromotion::promotionId).toList());
		assertTrue(storefront.availablePromotions(STORE_B).isEmpty());
	}

	@Test
	void anOrderTakesBasketsOfOneStoreAndCarriesThatStoresTenant() {
		UUID milk = published(TENANT_A, STORE_A, 765);
		UUID bread = published(TENANT_A, STORE_A, 300, NOW.plusSeconds(3600));
		Recorded<PickupOrder> placed = place.place("customer-1", "c1", "k1", List.of(milk, bread));

		PickupOrder order = placed.value();
		assertEquals(false, placed.replayed());
		assertEquals(TENANT_A, order.tenantId());
		assertEquals(STORE_A, order.storeId());
		assertEquals(OrderStatus.CREATED, order.status());
		assertEquals(1065, order.totalCents());
		assertEquals(NOW.plusSeconds(3600), order.pickupBy(), "The earliest end of validity bounds the pickup.");
		assertEquals(order.id(), store.promotions.get(milk).orderId());

		Map<String, Object> created = store.outbox.get(0);
		assertEquals(OrderEvents.CREATED, created.get("eventType"));
		assertEquals(TENANT_A.toString(), created.get("tenantId"));
		assertEquals("customer-1", ((Map<?, ?>) created.get("payload")).get("customerId"));

		Recorded<PickupOrder> replay = place.place("customer-1", "c2", "k1", List.of(milk, bread));
		assertEquals(true, replay.replayed());
		assertEquals(order.id(), replay.value().id());
		assertEquals(1, store.outbox.size(), "A replay writes no second event.");
		assertThrows(IdempotencyKeyReusedException.class, () -> place.place("customer-1", "c3", "k1", List.of(milk)));
	}

	@Test
	void basketsOfTwoStoresTakenExpiredOrUnknownAreRefused() {
		UUID ofA = published(TENANT_A, STORE_A, 500);
		UUID ofB = published(TENANT_B, STORE_B, 500);
		OrderRuleException twoStores = assertThrows(OrderRuleException.class,
				() -> place.place("customer-1", "c", "k1", List.of(ofA, ofB)));
		assertEquals(Reason.MULTIPLE_STORES, twoStores.reason());

		place.place("customer-2", "c", "k1", List.of(ofA));
		UUID expired = published(TENANT_A, STORE_A, 500, NOW);
		OrderRuleException unavailable = assertThrows(OrderRuleException.class,
				() -> place.place("customer-1", "c", "k2", List.of(ofA, expired, UUID.randomUUID())));
		assertEquals(Reason.PROMOTION_UNAVAILABLE, unavailable.reason());
		assertEquals(List.of("items[0].promotionId", "items[1].promotionId", "items[2].promotionId"),
				unavailable.fields());

		assertThrows(InvalidRequestException.class, () -> place.place("customer-1", "c", "k3", List.of()));
		assertThrows(InvalidRequestException.class, () -> place.place("customer-1", "c", "k3", List.of(ofB, ofB)));
		assertEquals(1, store.orders.size());
	}

	@Test
	void staffMoveTheirTenantsOrdersAndCancellingFreesTheBaskets() {
		UUID basket = published(TENANT_A, STORE_A, 765);
		UUID orderId = place.place("customer-1", "c", "k1", List.of(basket)).value().id();

		assertThrows(OrderNotFoundException.class,
				() -> lifecycle.changeStatus(TENANT_B, orderId, OrderStatus.CONFIRMED, "owner-b", "c"));
		OrderRuleException skip = assertThrows(OrderRuleException.class,
				() -> lifecycle.changeStatus(TENANT_A, orderId, OrderStatus.PICKED_UP, "owner-a", "c"));
		assertEquals(Reason.INVALID_TRANSITION, skip.reason());

		lifecycle.changeStatus(TENANT_A, orderId, OrderStatus.CONFIRMED, "cashier-a", "c2");
		PickupOrder cancelled = lifecycle.changeStatus(TENANT_A, orderId, OrderStatus.CANCELLED, "owner-a", "c3");
		assertEquals(OrderStatus.CANCELLED, cancelled.status());
		assertNull(store.promotions.get(basket).orderId(), "A cancelled order frees its basket.");
		assertEquals(List.of("CREATED>CONFIRMED by cashier-a", "CONFIRMED>CANCELLED by owner-a"), store.history);
		assertEquals(List.of(OrderEvents.CREATED, OrderEvents.STATUS_CHANGED, OrderEvents.STATUS_CHANGED),
				store.outbox.stream().map(event -> event.get("eventType")).toList());

		UUID again = place.place("customer-2", "c", "k1", List.of(basket)).value().id();
		for (OrderStatus step : List.of(OrderStatus.CONFIRMED, OrderStatus.READY_FOR_PICKUP, OrderStatus.PICKED_UP)) {
			lifecycle.changeStatus(TENANT_A, again, step, "cashier-a", "c");
		}
		Map<String, Object> last = store.outbox.get(store.outbox.size() - 1);
		assertEquals(OrderEvents.PICKED_UP, last.get("eventType"));
		assertEquals(765L, ((Map<?, ?>) last.get("payload")).get("totalCents"));
	}

	@Test
	void anExpiredOrderCannotMove() {
		UUID basket = published(TENANT_A, STORE_A, 765, NOW.plusSeconds(60));
		UUID orderId = place.place("customer-1", "c", "k1", List.of(basket)).value().id();
		OrderLifecycleUseCase later = new OrderLifecycleUseCase(store, store,
				Clock.fixed(NOW.plusSeconds(61), ZoneOffset.UTC));
		assertEquals(Reason.ORDER_EXPIRED, assertThrows(OrderRuleException.class,
				() -> later.changeStatus(TENANT_A, orderId, OrderStatus.CONFIRMED, "owner-a", "c")).reason());
	}

	@Test
	void customersSeeOnlyTheirOrdersAndStaffOnlyTheirTenants() {
		UUID orderOfA = place.place("customer-1", "c", "k1", List.of(published(TENANT_A, STORE_A, 500))).value().id();
		place.place("customer-2", "c", "k1", List.of(published(TENANT_B, STORE_B, 500)));

		assertEquals(orderOfA, query.get(new Viewer.Customer("customer-1"), orderOfA).id());
		assertEquals(orderOfA, query.get(new Viewer.Staff(TENANT_A), orderOfA).id());
		assertThrows(OrderNotFoundException.class, () -> query.get(new Viewer.Customer("customer-2"), orderOfA));
		assertThrows(OrderNotFoundException.class, () -> query.get(new Viewer.Staff(TENANT_B), orderOfA));
		assertEquals(1, query.list(new Viewer.Customer("customer-1"), null, 20).items().size());
		assertEquals(1, query.list(new Viewer.Staff(TENANT_B), null, 20).items().size());
		assertTrue(query.list(new Viewer.Customer("customer-3"), null, 20).items().isEmpty());
	}
}
