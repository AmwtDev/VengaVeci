package com.vengaveci.storefront.adapter.out.cache;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.storefront.adapter.out.persistence.PromotionProjectionAdapter;
import com.vengaveci.storefront.application.port.out.PromotionProjection;
import com.vengaveci.storefront.domain.PublishedPromotion;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Redis cache in front of the public storefront read (requirement 11: the cache database). The store's current
 * promotions are cached for a short time under a generation number; any write to the projection (a new promotion, a
 * basket taken or released) moves the generation after its transaction commits, so every cached list is dropped at
 * once. The use case still filters by the current time, and placing an order locks the rows in PostgreSQL, so a stale
 * entry can show a basket for at most the time to live but can never sell it twice. When Redis fails, the read goes
 * to PostgreSQL.
 */
@Primary
@Component
public class CachingPromotionProjection implements PromotionProjection {

	static final String GENERATION_KEY = "storefront:promotions:generation";
	private static final String KEY_PREFIX = "storefront:promotions:";
	private static final TypeReference<List<Map<String, Object>>> ROWS = new TypeReference<>() {
	};
	private static final Logger LOG = LoggerFactory.getLogger(CachingPromotionProjection.class);

	private final PromotionProjectionAdapter database;
	private final StringRedisTemplate redis;
	private final ObjectMapper objectMapper;
	private final MeterRegistry meters;
	private final boolean enabled;
	private final Duration ttl;

	public CachingPromotionProjection(PromotionProjectionAdapter database, StringRedisTemplate redis,
			ObjectMapper objectMapper, MeterRegistry meters,
			@Value("${storefront.cache.enabled:true}") boolean enabled,
			@Value("${storefront.cache.ttl:30s}") Duration ttl) {
		this.database = database;
		this.redis = redis;
		this.objectMapper = objectMapper;
		this.meters = meters;
		this.enabled = enabled;
		this.ttl = ttl;
	}

	@Override
	public List<PublishedPromotion> findCurrentByStore(UUID storeId, Instant now) {
		if (!enabled) {
			return database.findCurrentByStore(storeId, now);
		}
		String key = null;
		try {
			key = KEY_PREFIX + generation() + ":" + storeId;
			String cached = redis.opsForValue().get(key);
			if (cached != null) {
				count("hit");
				return read(cached);
			}
			count("miss");
		} catch (RuntimeException exception) {
			count("error");
			LOG.warn("Redis read failed; reading the storefront from PostgreSQL: {}", exception.getClass().getName());
			return database.findCurrentByStore(storeId, now);
		}
		List<PublishedPromotion> promotions = database.findCurrentByStore(storeId, now);
		try {
			redis.opsForValue().set(key, write(promotions), ttl);
		} catch (RuntimeException exception) {
			count("error");
			LOG.warn("Redis write failed; the storefront read is not cached: {}", exception.getClass().getName());
		}
		return promotions;
	}

	@Override
	public boolean apply(UUID eventId, String eventType, PublishedPromotion promotion) {
		boolean applied = database.apply(eventId, eventType, promotion);
		if (applied) {
			invalidateAfterCommit();
		}
		return applied;
	}

	@Override
	public Map<UUID, PublishedPromotion> lockForOrder(Collection<UUID> promotionIds) {
		return database.lockForOrder(promotionIds);
	}

	@Override
	public void assignToOrder(Collection<UUID> promotionIds, UUID orderId) {
		database.assignToOrder(promotionIds, orderId);
		invalidateAfterCommit();
	}

	@Override
	public void releaseOrder(UUID orderId) {
		database.releaseOrder(orderId);
		invalidateAfterCommit();
	}

	private String generation() {
		String value = redis.opsForValue().get(GENERATION_KEY);
		return value == null ? "0" : value;
	}

	private void invalidateAfterCommit() {
		if (!enabled) {
			return;
		}
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					invalidate();
				}
			});
		} else {
			invalidate();
		}
	}

	private void invalidate() {
		try {
			redis.opsForValue().increment(GENERATION_KEY);
		} catch (RuntimeException exception) {
			count("error");
			// The time to live still bounds how long an old list is served.
			LOG.warn("Redis invalidation failed; cached storefront lists expire by their time to live: {}",
					exception.getClass().getName());
		}
	}

	private void count(String result) {
		meters.counter("storefront.promotions.cache", "result", result).increment();
	}

	private String write(List<PublishedPromotion> promotions) {
		List<Map<String, Object>> rows = new ArrayList<>();
		for (PublishedPromotion promotion : promotions) {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("promotionId", promotion.promotionId().toString());
			row.put("tenantId", promotion.tenantId().toString());
			row.put("storeId", promotion.storeId().toString());
			row.put("title", promotion.title());
			row.put("items", promotion.items().stream()
					.map(item -> Map.of("productId", item.productId().toString(),
							"quantity", item.quantity().toPlainString()))
					.toList());
			row.put("priceCents", promotion.priceCents());
			row.put("validFrom", promotion.validFrom().toString());
			row.put("validUntil", promotion.validUntil().toString());
			row.put("publishedAt", promotion.publishedAt().toString());
			row.put("orderId", promotion.orderId() == null ? null : promotion.orderId().toString());
			rows.add(row);
		}
		try {
			return objectMapper.writeValueAsString(rows);
		} catch (Exception exception) {
			throw new IllegalStateException("The storefront list cannot be cached.", exception);
		}
	}

	@SuppressWarnings("unchecked")
	private List<PublishedPromotion> read(String value) {
		try {
			List<PublishedPromotion> promotions = new ArrayList<>();
			for (Map<String, Object> row : objectMapper.readValue(value, ROWS)) {
				List<PublishedPromotion.Item> items = ((List<Map<String, Object>>) row.get("items")).stream()
						.map(item -> new PublishedPromotion.Item(UUID.fromString((String) item.get("productId")),
								new BigDecimal((String) item.get("quantity"))))
						.toList();
				promotions.add(new PublishedPromotion(
						UUID.fromString((String) row.get("promotionId")),
						UUID.fromString((String) row.get("tenantId")),
						UUID.fromString((String) row.get("storeId")),
						(String) row.get("title"),
						items,
						((Number) row.get("priceCents")).longValue(),
						Instant.parse((String) row.get("validFrom")),
						Instant.parse((String) row.get("validUntil")),
						Instant.parse((String) row.get("publishedAt")),
						Optional.ofNullable((String) row.get("orderId")).map(UUID::fromString).orElse(null)));
			}
			return promotions;
		} catch (Exception exception) {
			throw new IllegalStateException("The cached storefront list cannot be read.", exception);
		}
	}
}
