package com.vengaveci.storefront.application.usecase;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.vengaveci.storefront.application.port.out.OrderRepository;
import com.vengaveci.storefront.application.port.out.PromotionProjection;
import com.vengaveci.storefront.domain.OrderStatus;
import com.vengaveci.storefront.domain.Page;
import com.vengaveci.storefront.domain.PickupOrder;
import com.vengaveci.storefront.domain.PublishedPromotion;

/** The projection and the orders in memory, with the same rules as the PostgreSQL adapters. */
class InMemoryStorefront implements PromotionProjection, OrderRepository {

	final Map<UUID, PublishedPromotion> promotions = new LinkedHashMap<>();
	final Set<UUID> processedEvents = new HashSet<>();
	final List<PickupOrder> orders = new ArrayList<>();
	final Map<String, Existing> keys = new HashMap<>();
	final List<Map<String, Object>> outbox = new ArrayList<>();
	final List<String> history = new ArrayList<>();

	@Override
	public boolean apply(UUID eventId, String eventType, PublishedPromotion promotion) {
		if (!processedEvents.add(eventId)) {
			return false;
		}
		promotions.putIfAbsent(promotion.promotionId(), promotion);
		return true;
	}

	@Override
	public List<PublishedPromotion> findCurrentByStore(UUID storeId, Instant now) {
		return promotions.values().stream()
				.filter(promotion -> promotion.storeId().equals(storeId) && promotion.validUntil().isAfter(now))
				.toList();
	}

	@Override
	public Map<UUID, PublishedPromotion> lockForOrder(Collection<UUID> promotionIds) {
		Map<UUID, PublishedPromotion> found = new LinkedHashMap<>();
		promotionIds.stream().filter(promotions::containsKey).forEach(id -> found.put(id, promotions.get(id)));
		return found;
	}

	@Override
	public void assignToOrder(Collection<UUID> promotionIds, UUID orderId) {
		for (UUID id : promotionIds) {
			promotions.put(id, withOrder(promotions.get(id), orderId));
		}
	}

	@Override
	public void releaseOrder(UUID orderId) {
		promotions.replaceAll((id, promotion) -> orderId.equals(promotion.orderId()) ? withOrder(promotion, null)
				: promotion);
	}

	@Override
	public boolean insert(PickupOrder order, String idempotencyKey, String requestHash) {
		String key = order.customerId() + "|" + idempotencyKey;
		if (keys.containsKey(key)) {
			return false;
		}
		keys.put(key, new Existing(order.id(), requestHash));
		orders.add(order);
		return true;
	}

	@Override
	public Optional<Existing> findByKey(String customerId, String idempotencyKey) {
		return Optional.ofNullable(keys.get(customerId + "|" + idempotencyKey));
	}

	@Override
	public Optional<PickupOrder> find(UUID orderId) {
		return orders.stream().filter(order -> order.id().equals(orderId)).findFirst();
	}

	@Override
	public Optional<PickupOrder> lockForTenant(UUID tenantId, UUID orderId) {
		return find(orderId).filter(order -> order.tenantId().equals(tenantId));
	}

	@Override
	public void changeStatus(PickupOrder order, OrderStatus from, OrderStatus to, String actor, Instant at) {
		orders.replaceAll(stored -> stored.id().equals(order.id()) ? order : stored);
		history.add(from + ">" + to + " by " + actor);
	}

	@Override
	public Page<PickupOrder> listForTenant(UUID tenantId, Long cursor, int limit) {
		return new Page<>(newestFirst().stream().filter(order -> order.tenantId().equals(tenantId)).limit(limit)
				.toList(), null);
	}

	@Override
	public Page<PickupOrder> listForCustomer(String customerId, Long cursor, int limit) {
		return new Page<>(newestFirst().stream().filter(order -> order.customerId().equals(customerId)).limit(limit)
				.toList(), null);
	}

	@Override
	public void insertOutboxEvent(UUID tenantId, Map<String, Object> envelope) {
		outbox.add(envelope);
	}

	private List<PickupOrder> newestFirst() {
		List<PickupOrder> copy = new ArrayList<>(orders);
		copy.sort(Comparator.comparing(PickupOrder::createdAt).reversed());
		return copy;
	}

	private static PublishedPromotion withOrder(PublishedPromotion promotion, UUID orderId) {
		return new PublishedPromotion(promotion.promotionId(), promotion.tenantId(), promotion.storeId(),
				promotion.title(), promotion.items(), promotion.priceCents(), promotion.validFrom(),
				promotion.validUntil(), promotion.publishedAt(), orderId);
	}
}
