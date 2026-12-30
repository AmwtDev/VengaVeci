package com.vengaveci.storefront.application.port.out;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.storefront.domain.OrderStatus;
import com.vengaveci.storefront.domain.Page;
import com.vengaveci.storefront.domain.PickupOrder;

public interface OrderRepository {

	/** Inserts the order and its items. Returns false when the customer already used the idempotency key. */
	boolean insert(PickupOrder order, String idempotencyKey, String requestHash);

	Optional<Existing> findByKey(String customerId, String idempotencyKey);

	Optional<PickupOrder> find(UUID orderId);

	/** Locks the order of the tenant for a status change. */
	Optional<PickupOrder> lockForTenant(UUID tenantId, UUID orderId);

	/** Moves the order from {@code from} to {@code to}, keeping a history row. */
	void changeStatus(PickupOrder order, OrderStatus from, OrderStatus to, String actor, Instant at);

	Page<PickupOrder> listForTenant(UUID tenantId, Long cursor, int limit);

	Page<PickupOrder> listForCustomer(String customerId, Long cursor, int limit);

	void insertOutboxEvent(UUID tenantId, Map<String, Object> envelope);

	record Existing(UUID orderId, String requestHash) {
	}
}
