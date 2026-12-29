package com.vengaveci.storefront.application.usecase;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.storefront.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.storefront.application.exception.InvalidRequestException;
import com.vengaveci.storefront.application.port.out.OrderRepository;
import com.vengaveci.storefront.application.port.out.PromotionProjection;
import com.vengaveci.storefront.domain.OrderItem;
import com.vengaveci.storefront.domain.OrderRuleException;
import com.vengaveci.storefront.domain.OrderRuleException.Reason;
import com.vengaveci.storefront.domain.OrderStatus;
import com.vengaveci.storefront.domain.PickupOrder;
import com.vengaveci.storefront.domain.PublishedPromotion;

/**
 * Places a pickup order (S7-04): one or more rescue baskets of a single store (BR-04), each still valid and not
 * taken by another order. The order, the baskets it takes, and OrderCreated.v1 in the outbox are written in one
 * transaction. The same Idempotency-Key with the same baskets returns the first order.
 */
@Service
public class PlaceOrderUseCase {

	public static final int MAX_ITEMS = 20;

	private final OrderRepository orders;
	private final PromotionProjection promotions;
	private final Clock clock;

	public PlaceOrderUseCase(OrderRepository orders, PromotionProjection promotions, Clock clock) {
		this.orders = orders;
		this.promotions = promotions;
		this.clock = clock;
	}

	@Transactional
	public Recorded<PickupOrder> place(String customerId, String correlationId, String idempotencyKey,
			List<UUID> promotionIds) {
		if (promotionIds.isEmpty() || promotionIds.size() > MAX_ITEMS
				|| new LinkedHashSet<>(promotionIds).size() != promotionIds.size()) {
			throw new InvalidRequestException(List.of("items"));
		}
		String hash = requestHash(promotionIds);
		var existing = orders.findByKey(customerId, idempotencyKey);
		if (existing.isPresent()) {
			return replay(existing.get(), hash);
		}

		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		Map<UUID, PublishedPromotion> found = promotions.lockForOrder(promotionIds);
		// A concurrent request with the same key may have taken the baskets while this one waited for the locks.
		existing = orders.findByKey(customerId, idempotencyKey);
		if (existing.isPresent()) {
			return replay(existing.get(), hash);
		}
		Set<UUID> stores = new LinkedHashSet<>();
		found.values().forEach(promotion -> stores.add(promotion.storeId()));
		if (stores.size() > 1) {
			throw new OrderRuleException(Reason.MULTIPLE_STORES, List.of("items"));
		}
		List<String> unavailable = new ArrayList<>();
		List<OrderItem> items = new ArrayList<>();
		for (int index = 0; index < promotionIds.size(); index++) {
			PublishedPromotion promotion = found.get(promotionIds.get(index));
			if (promotion == null || !promotion.availableAt(now)) {
				unavailable.add("items[" + index + "].promotionId");
				continue;
			}
			items.add(new OrderItem(index + 1, promotion.promotionId(), promotion.title(), promotion.priceCents()));
		}
		if (!unavailable.isEmpty()) {
			throw new OrderRuleException(Reason.PROMOTION_UNAVAILABLE, unavailable);
		}

		PublishedPromotion first = found.get(promotionIds.get(0));
		Instant pickupBy = found.values().stream().map(PublishedPromotion::validUntil).min(Instant::compareTo)
				.orElseThrow();
		long total = items.stream().mapToLong(OrderItem::priceCents).sum();
		PickupOrder order = new PickupOrder(UUID.randomUUID(), first.tenantId(), first.storeId(), customerId,
				OrderStatus.CREATED, items, total, pickupBy, correlationId, now, now);
		if (!orders.insert(order, idempotencyKey, hash)) {
			// Another request with the same key won the race.
			return replay(orders.findByKey(customerId, idempotencyKey).orElseThrow(), hash);
		}
		promotions.assignToOrder(promotionIds, order.id());
		orders.insertOutboxEvent(order.tenantId(), OrderEvents.created(order));
		return new Recorded<>(order, false);
	}

	private Recorded<PickupOrder> replay(OrderRepository.Existing existing, String hash) {
		if (!existing.requestHash().equals(hash)) {
			throw new IdempotencyKeyReusedException();
		}
		return new Recorded<>(orders.find(existing.orderId()).orElseThrow(), true);
	}

	static String requestHash(List<UUID> promotionIds) {
		StringBuilder canonical = new StringBuilder();
		promotionIds.forEach(id -> canonical.append(id).append('\n'));
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
					.digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available.", exception);
		}
	}
}
