package com.vengaveci.storefront.adapter.out.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.storefront.adapter.out.persistence.PromotionProjectionAdapter;
import com.vengaveci.storefront.domain.PublishedPromotion;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class CachingPromotionProjectionTests {

	private static final UUID STORE = UUID.randomUUID();
	private static final Instant NOW = Instant.parse("2026-12-30T15:00:00Z");
	private static final PublishedPromotion PROMOTION = new PublishedPromotion(UUID.randomUUID(), UUID.randomUUID(),
			STORE, "Canasta de rescate", List.of(new PublishedPromotion.Item(UUID.randomUUID(), new BigDecimal("2.500"))),
			765, NOW.minusSeconds(60), NOW.plusSeconds(3600), NOW.minusSeconds(120), null);

	private final PromotionProjectionAdapter database = mock(PromotionProjectionAdapter.class);
	private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
	@SuppressWarnings("unchecked")
	private final ValueOperations<String, String> values = mock(ValueOperations.class);
	private final Map<String, String> store = new HashMap<>();
	private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

	@BeforeEach
	void fakeRedis() {
		when(redis.opsForValue()).thenReturn(values);
		when(values.get(anyString())).thenAnswer(call -> store.get(call.<String>getArgument(0)));
		org.mockito.Mockito.doAnswer(call -> store.put(call.getArgument(0), call.getArgument(1)))
				.when(values).set(anyString(), anyString(), any(Duration.class));
		when(values.increment(anyString())).thenAnswer(call -> {
			long next = Long.parseLong(store.getOrDefault(call.<String>getArgument(0), "0")) + 1;
			store.put(call.getArgument(0), Long.toString(next));
			return next;
		});
		when(database.findCurrentByStore(STORE, NOW)).thenReturn(List.of(PROMOTION));
	}

	private CachingPromotionProjection cache(boolean enabled) {
		return new CachingPromotionProjection(database, redis, new ObjectMapper(), meters, enabled,
				Duration.ofSeconds(30));
	}

	private double count(String result) {
		var counter = meters.find("storefront.promotions.cache").tag("result", result).counter();
		return counter == null ? 0 : counter.count();
	}

	@Test
	void aSecondReadComesFromRedisWithTheSameValues() {
		CachingPromotionProjection cache = cache(true);
		assertEquals(List.of(PROMOTION), cache.findCurrentByStore(STORE, NOW));
		assertEquals(List.of(PROMOTION), cache.findCurrentByStore(STORE, NOW));

		verify(database, times(1)).findCurrentByStore(STORE, NOW);
		verify(values).set(eq("storefront:promotions:0:" + STORE), anyString(), eq(Duration.ofSeconds(30)));
		assertEquals(1, count("miss"));
		assertEquals(1, count("hit"));
	}

	@Test
	void aWriteMovesTheGenerationSoTheNextReadGoesToPostgres() {
		CachingPromotionProjection cache = cache(true);
		cache.findCurrentByStore(STORE, NOW);
		UUID order = UUID.randomUUID();
		cache.assignToOrder(List.of(PROMOTION.promotionId()), order);
		cache.findCurrentByStore(STORE, NOW);
		cache.releaseOrder(order);
		when(database.apply(any(), anyString(), any())).thenReturn(true, false);
		cache.apply(UUID.randomUUID(), "PromotionPublished.v1", PROMOTION);
		cache.apply(UUID.randomUUID(), "PromotionPublished.v1", PROMOTION);

		assertEquals("3", store.get(CachingPromotionProjection.GENERATION_KEY), "A duplicate event moves nothing.");
		verify(database, times(2)).findCurrentByStore(STORE, NOW);
	}

	@Test
	void whenRedisIsDownTheReadGoesToPostgres() {
		when(values.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));
		when(values.increment(anyString())).thenThrow(new RedisConnectionFailureException("down"));
		CachingPromotionProjection cache = cache(true);

		assertEquals(List.of(PROMOTION), cache.findCurrentByStore(STORE, NOW));
		cache.assignToOrder(List.of(PROMOTION.promotionId()), UUID.randomUUID());
		verify(database).assignToOrder(any(), any());
		assertEquals(2, count("error"));
	}

	@Test
	void turnedOffItNeverTouchesRedis() {
		CachingPromotionProjection cache = cache(false);
		cache.findCurrentByStore(STORE, NOW);
		cache.releaseOrder(UUID.randomUUID());
		verify(database).findCurrentByStore(STORE, NOW);
		verifyNoInteractions(values);
		verify(redis, never()).opsForValue();
	}
}
