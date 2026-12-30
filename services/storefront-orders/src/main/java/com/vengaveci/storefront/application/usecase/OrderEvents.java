package com.vengaveci.storefront.application.usecase;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.vengaveci.storefront.domain.OrderItem;
import com.vengaveci.storefront.domain.OrderStatus;
import com.vengaveci.storefront.domain.PickupOrder;

/** Envelopes of 03 Event Catalog, section 4, for the order events. */
public final class OrderEvents {

	public static final String CREATED = "OrderCreated.v1";
	public static final String STATUS_CHANGED = "OrderStatusChanged.v1";
	public static final String PICKED_UP = "OrderPickedUp.v1";
	public static final String PRODUCER = "storefront-orders";

	private OrderEvents() {
	}

	static Map<String, Object> created(PickupOrder order) {
		Map<String, Object> payload = base(order);
		payload.put("status", order.status().name());
		payload.put("items", items(order));
		payload.put("totalCents", order.totalCents());
		payload.put("pickupBy", order.pickupBy().toString());
		return envelope(CREATED, order, payload, order.createdAt(), order.correlationId(), null);
	}

	static Map<String, Object> statusChanged(PickupOrder order, OrderStatus from, Instant at, String correlationId) {
		Map<String, Object> payload = base(order);
		payload.put("fromStatus", from.name());
		payload.put("toStatus", order.status().name());
		payload.put("changedAt", at.toString());
		return envelope(STATUS_CHANGED, order, payload, at, correlationId, null);
	}

	static Map<String, Object> pickedUp(PickupOrder order, Instant at, String correlationId) {
		Map<String, Object> payload = base(order);
		payload.put("items", items(order));
		payload.put("totalCents", order.totalCents());
		payload.put("pickedUpAt", at.toString());
		return envelope(PICKED_UP, order, payload, at, correlationId, null);
	}

	private static Map<String, Object> base(PickupOrder order) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("orderId", order.id().toString());
		payload.put("storeId", order.storeId().toString());
		// The Keycloak subject, an opaque id: no name, email or phone travels in events.
		payload.put("customerId", order.customerId());
		return payload;
	}

	private static List<Map<String, Object>> items(PickupOrder order) {
		List<Map<String, Object>> items = new ArrayList<>();
		for (OrderItem item : order.items()) {
			Map<String, Object> line = new LinkedHashMap<>();
			line.put("promotionId", item.promotionId().toString());
			line.put("priceCents", item.priceCents());
			items.add(line);
		}
		return items;
	}

	private static Map<String, Object> envelope(String eventType, PickupOrder order, Map<String, Object> payload,
			Instant occurredAt, String correlationId, String causationId) {
		Map<String, Object> envelope = new LinkedHashMap<>();
		envelope.put("eventId", UUID.randomUUID().toString());
		envelope.put("eventType", eventType);
		envelope.put("schemaVersion", 1);
		envelope.put("occurredAt", occurredAt.toString());
		envelope.put("tenantId", order.tenantId().toString());
		envelope.put("aggregateType", "PickupOrder");
		envelope.put("aggregateId", order.id().toString());
		envelope.put("correlationId", correlationId);
		envelope.put("causationId", causationId);
		envelope.put("producer", PRODUCER);
		envelope.put("payload", payload);
		return envelope;
	}
}
