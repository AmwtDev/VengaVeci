package com.vengaveci.storefront.adapter.out.persistence;

import static com.vengaveci.storefront.adapter.out.persistence.Sql.instant;
import static com.vengaveci.storefront.adapter.out.persistence.Sql.utc;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.storefront.application.port.out.PromotionProjection;
import com.vengaveci.storefront.domain.PublishedPromotion;

@Repository
public class PromotionProjectionAdapter implements PromotionProjection {

	private static final String COLUMNS = """
			promotion_id, tenant_id, store_id, title, items::text AS items, price_cents, valid_from, valid_until,
			published_at, order_id
			""";

	private final JdbcTemplate jdbc;
	private final ObjectMapper objectMapper;

	public PromotionProjectionAdapter(JdbcTemplate jdbc, ObjectMapper objectMapper) {
		this.jdbc = jdbc;
		this.objectMapper = objectMapper;
	}

	@Override
	public boolean apply(UUID eventId, String eventType, PublishedPromotion promotion) {
		int recorded = jdbc.update("""
				INSERT INTO processed_event (event_id, event_type, processed_at) VALUES (?, ?, now())
				ON CONFLICT (event_id) DO NOTHING
				""", eventId, eventType);
		if (recorded == 0) {
			return false;
		}
		// A promotion is published once; a second event for it changes nothing.
		jdbc.update("""
				INSERT INTO published_promotion (promotion_id, tenant_id, store_id, title, items, price_cents,
				    valid_from, valid_until, published_at)
				VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?)
				ON CONFLICT (promotion_id) DO NOTHING
				""",
				promotion.promotionId(), promotion.tenantId(), promotion.storeId(), promotion.title(),
				json(promotion.items()), promotion.priceCents(), utc(promotion.validFrom()),
				utc(promotion.validUntil()), utc(promotion.publishedAt()));
		return true;
	}

	@Override
	public List<PublishedPromotion> findCurrentByStore(UUID storeId, Instant now) {
		return jdbc.query("SELECT " + COLUMNS + " FROM published_promotion WHERE store_id = ? AND valid_until > ? "
				+ "ORDER BY published_at, promotion_id LIMIT 200",
				(row, index) -> promotion(row), storeId, utc(now));
	}

	@Override
	public Map<UUID, PublishedPromotion> lockForOrder(Collection<UUID> promotionIds) {
		Map<UUID, PublishedPromotion> found = new LinkedHashMap<>();
		// Locked in id order, so two orders that share baskets cannot deadlock.
		jdbc.query("SELECT " + COLUMNS + " FROM published_promotion WHERE promotion_id = ANY (?) "
				+ "ORDER BY promotion_id FOR UPDATE",
				(ResultSet row) -> {
					PublishedPromotion promotion = promotion(row);
					found.put(promotion.promotionId(), promotion);
				},
				(Object) promotionIds.toArray(UUID[]::new));
		return found;
	}

	@Override
	public void assignToOrder(Collection<UUID> promotionIds, UUID orderId) {
		int taken = jdbc.update("UPDATE published_promotion SET order_id = ? "
				+ "WHERE promotion_id = ANY (?) AND order_id IS NULL",
				orderId, promotionIds.toArray(UUID[]::new));
		if (taken != promotionIds.size()) {
			throw new IllegalStateException("A locked basket was taken by another order.");
		}
	}

	@Override
	public void releaseOrder(UUID orderId) {
		jdbc.update("UPDATE published_promotion SET order_id = NULL WHERE order_id = ?", orderId);
	}

	private PublishedPromotion promotion(ResultSet row) throws SQLException {
		return new PublishedPromotion(
				row.getObject("promotion_id", UUID.class),
				row.getObject("tenant_id", UUID.class),
				row.getObject("store_id", UUID.class),
				row.getString("title"),
				items(row.getString("items")),
				row.getLong("price_cents"),
				instant(row.getObject("valid_from", OffsetDateTime.class)),
				instant(row.getObject("valid_until", OffsetDateTime.class)),
				instant(row.getObject("published_at", OffsetDateTime.class)),
				row.getObject("order_id", UUID.class));
	}

	private String json(List<PublishedPromotion.Item> items) {
		List<Map<String, String>> values = new ArrayList<>();
		for (PublishedPromotion.Item item : items) {
			values.add(Map.of("productId", item.productId().toString(), "quantity", item.quantity().toPlainString()));
		}
		try {
			return objectMapper.writeValueAsString(values);
		} catch (JsonProcessingException exception) {
			throw new IllegalStateException("The promotion items cannot be written as JSON.", exception);
		}
	}

	private List<PublishedPromotion.Item> items(String value) {
		try {
			List<Map<String, String>> values = objectMapper.readValue(value, new TypeReference<>() {
			});
			return values.stream()
					.map(item -> new PublishedPromotion.Item(UUID.fromString(item.get("productId")),
							new BigDecimal(item.get("quantity"))))
					.toList();
		} catch (JsonProcessingException exception) {
			throw new IllegalStateException("The stored promotion items are not JSON.", exception);
		}
	}
}
