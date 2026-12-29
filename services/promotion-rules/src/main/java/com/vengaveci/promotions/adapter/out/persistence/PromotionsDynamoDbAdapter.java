package com.vengaveci.promotions.adapter.out.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.promotions.application.port.out.PromotionsOutbox;
import com.vengaveci.promotions.application.port.out.PromotionsRepository;
import com.vengaveci.promotions.domain.Promotion;
import com.vengaveci.promotions.domain.PromotionStatus;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.CancellationReason;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

/** Promotions, lot markers, and outbox events as items of one table; see {@link PromotionsTable}. */
@Component
class PromotionsDynamoDbAdapter implements PromotionsRepository, PromotionsOutbox {

	private static final String PROMOTION_PREFIX = "PROMOTION#";
	private static final String LOT_PREFIX = "LOT#";
	private static final String OUTBOX_PREFIX = "OUTBOX#";
	private static final String NOT_EXISTS = "attribute_not_exists(PK)";
	private static final String PENDING = "PENDING";
	private static final String PENDING_PARTITION = "OUTBOX#PENDING";

	private final DynamoDbClient dynamoDb;
	private final PromotionsTable table;
	private final ObjectMapper objectMapper;

	PromotionsDynamoDbAdapter(DynamoDbClient dynamoDb, PromotionsTable table, ObjectMapper objectMapper) {
		this.dynamoDb = dynamoDb;
		this.table = table;
		this.objectMapper = objectMapper;
	}

	@Override
	public boolean saveProposal(Promotion promotion) {
		Map<String, AttributeValue> lot = new HashMap<>();
		lot.put(PromotionsTable.PARTITION_KEY, s(partition(promotion.tenantId())));
		lot.put(PromotionsTable.SORT_KEY, s(LOT_PREFIX + promotion.lotId()));
		lot.put("promotionId", s(promotion.id().toString()));
		lot.put("sourceEventId", s(promotion.sourceEventId().toString()));
		try {
			// The lot marker goes first, so a second proposal for the lot is cancellation reason 0.
			dynamoDb.transactWriteItems(request -> request.transactItems(
					put(lot, NOT_EXISTS, null),
					put(promotionItem(promotion), NOT_EXISTS, null)));
			return true;
		} catch (TransactionCanceledException exception) {
			if (firstReasonIsConditionFailure(exception)) {
				return false;
			}
			throw exception;
		}
	}

	@Override
	public Optional<Promotion> find(UUID tenantId, UUID promotionId) {
		Map<String, AttributeValue> item = dynamoDb.getItem(request -> request
				.tableName(table.name())
				.consistentRead(true)
				.key(Map.of(PromotionsTable.PARTITION_KEY, s(partition(tenantId)),
						PromotionsTable.SORT_KEY, s(PROMOTION_PREFIX + promotionId))))
				.item();
		return item.isEmpty() ? Optional.empty() : Optional.of(promotion(item));
	}

	@Override
	public List<Promotion> findRecent(UUID tenantId, int limit) {
		return dynamoDb.query(request -> request
				.tableName(table.name())
				.keyConditionExpression("PK = :pk AND begins_with(SK, :prefix)")
				.expressionAttributeValues(Map.of(":pk", s(partition(tenantId)), ":prefix", s(PROMOTION_PREFIX)))
				.scanIndexForward(false)
				.consistentRead(true)
				.limit(limit))
				.items().stream()
				.map(this::promotion)
				.toList();
	}

	@Override
	public boolean saveDecision(Promotion updated, Map<String, Object> outboxEnvelope) {
		Map<String, AttributeValue> expected = Map.of(":expected", n(updated.version() - 1));
		if (outboxEnvelope == null) {
			try {
				dynamoDb.putItem(request -> request
						.tableName(table.name())
						.item(promotionItem(updated))
						.conditionExpression("version = :expected")
						.expressionAttributeValues(expected));
				return true;
			} catch (ConditionalCheckFailedException changed) {
				return false;
			}
		}
		try {
			dynamoDb.transactWriteItems(request -> request.transactItems(
					put(promotionItem(updated), "version = :expected", expected),
					put(outboxItem(updated, outboxEnvelope), NOT_EXISTS, null)));
			return true;
		} catch (TransactionCanceledException exception) {
			if (firstReasonIsConditionFailure(exception)) {
				return false;
			}
			throw exception;
		}
	}

	@Override
	public List<PendingEvent> findPending(int limit) {
		return dynamoDb.query(request -> request
				.tableName(table.name())
				.indexName(PromotionsTable.PENDING_INDEX)
				.keyConditionExpression("GSI1PK = :pending")
				.expressionAttributeValues(Map.of(":pending", s(PENDING_PARTITION)))
				.scanIndexForward(true)
				.limit(limit))
				.items().stream()
				.map(item -> new PendingEvent(
						item.get(PromotionsTable.PARTITION_KEY).s(),
						item.get(PromotionsTable.SORT_KEY).s(),
						item.get("eventId").s(),
						item.get("eventType").s(),
						item.get("tenantId").s(),
						item.get("envelope").s(),
						Integer.parseInt(item.get("publishAttempts").n())))
				.toList();
	}

	@Override
	public boolean markPublished(PendingEvent event, Instant publishedAt) {
		try {
			// Removing GSI1PK takes the item out of the sparse pending index.
			dynamoDb.updateItem(request -> request
					.tableName(table.name())
					.key(Map.of(PromotionsTable.PARTITION_KEY, s(event.partitionKey()),
							PromotionsTable.SORT_KEY, s(event.sortKey())))
					.conditionExpression("publishStatus = :pending")
					.updateExpression("SET publishStatus = :published, publishedAt = :at REMOVE GSI1PK, GSI1SK")
					.expressionAttributeValues(Map.of(
							":pending", s(PENDING),
							":published", s("PUBLISHED"),
							":at", s(publishedAt.toString()))));
			return true;
		} catch (ConditionalCheckFailedException alreadyMarked) {
			return false;
		}
	}

	@Override
	public void recordFailedAttempt(PendingEvent event) {
		dynamoDb.updateItem(request -> request
				.tableName(table.name())
				.key(Map.of(PromotionsTable.PARTITION_KEY, s(event.partitionKey()),
						PromotionsTable.SORT_KEY, s(event.sortKey())))
				.updateExpression("ADD publishAttempts :one")
				.expressionAttributeValues(Map.of(":one", n(1))));
	}

	private Map<String, AttributeValue> outboxItem(Promotion promotion, Map<String, Object> envelope) {
		String eventId = (String) envelope.get("eventId");
		String occurredAt = (String) envelope.get("occurredAt");
		Map<String, AttributeValue> outbox = new HashMap<>();
		outbox.put(PromotionsTable.PARTITION_KEY, s(partition(promotion.tenantId())));
		outbox.put(PromotionsTable.SORT_KEY, s(OUTBOX_PREFIX + eventId));
		outbox.put("eventId", s(eventId));
		outbox.put("eventType", s((String) envelope.get("eventType")));
		outbox.put("aggregateId", s(promotion.id().toString()));
		outbox.put("tenantId", s(promotion.tenantId().toString()));
		outbox.put("envelope", s(json(envelope)));
		outbox.put("occurredAt", s(occurredAt));
		outbox.put("publishStatus", s(PENDING));
		outbox.put(PromotionsTable.PENDING_PARTITION_KEY, s(PENDING_PARTITION));
		outbox.put(PromotionsTable.PENDING_SORT_KEY, s(occurredAt + "#" + eventId));
		outbox.put("publishAttempts", n(0));
		return outbox;
	}

	private Map<String, AttributeValue> promotionItem(Promotion promotion) {
		Map<String, AttributeValue> item = new HashMap<>();
		item.put(PromotionsTable.PARTITION_KEY, s(partition(promotion.tenantId())));
		item.put(PromotionsTable.SORT_KEY, s(PROMOTION_PREFIX + promotion.id()));
		item.put("promotionId", s(promotion.id().toString()));
		item.put("tenantId", s(promotion.tenantId().toString()));
		item.put("sourceEventId", s(promotion.sourceEventId().toString()));
		item.put("lotId", s(promotion.lotId().toString()));
		item.put("productId", s(promotion.productId().toString()));
		item.put("expiresOn", s(promotion.expiresOn().toString()));
		item.put("quantity", AttributeValue.fromN(promotion.quantity().toPlainString()));
		item.put("unitCostCents", n(promotion.unitCostCents()));
		item.put("costCents", n(promotion.costCents()));
		item.put("minimumMarginCents", n(promotion.minimumMarginCents()));
		item.put("minimumPriceCents", n(promotion.minimumPriceCents()));
		item.put("suggestedPriceCents", n(promotion.suggestedPriceCents()));
		item.put("validFrom", s(promotion.validFrom().toString()));
		item.put("validUntil", s(promotion.validUntil().toString()));
		item.put("proposedAt", s(promotion.proposedAt().toString()));
		item.put("status", s(promotion.status().name()));
		item.put("title", s(promotion.title()));
		item.put("version", n(promotion.version()));
		optional(item, "storeId", promotion.storeId());
		optional(item, "clearanceReason", promotion.clearanceReason());
		optional(item, "approvedBy", promotion.approvedBy());
		optional(item, "approvedAt", promotion.approvedAt());
		optional(item, "rejectionReason", promotion.rejectionReason());
		optional(item, "rejectedBy", promotion.rejectedBy());
		optional(item, "rejectedAt", promotion.rejectedAt());
		optional(item, "publishedBy", promotion.publishedBy());
		optional(item, "publishedAt", promotion.publishedAt());
		if (promotion.priceCents() != null) {
			item.put("priceCents", n(promotion.priceCents()));
		}
		return item;
	}

	private Promotion promotion(Map<String, AttributeValue> item) {
		return new Promotion(
				UUID.fromString(item.get("promotionId").s()),
				UUID.fromString(item.get("tenantId").s()),
				UUID.fromString(item.get("sourceEventId").s()),
				UUID.fromString(item.get("lotId").s()),
				UUID.fromString(item.get("productId").s()),
				LocalDate.parse(item.get("expiresOn").s()),
				new BigDecimal(item.get("quantity").n()).setScale(3),
				number(item, "unitCostCents"),
				number(item, "costCents"),
				number(item, "minimumMarginCents"),
				number(item, "minimumPriceCents"),
				number(item, "suggestedPriceCents"),
				Instant.parse(item.get("validFrom").s()),
				Instant.parse(item.get("validUntil").s()),
				Instant.parse(item.get("proposedAt").s()),
				PromotionStatus.valueOf(item.get("status").s()),
				item.containsKey("storeId") ? UUID.fromString(item.get("storeId").s()) : null,
				item.get("title").s(),
				item.containsKey("priceCents") ? number(item, "priceCents") : null,
				text(item, "clearanceReason"),
				text(item, "approvedBy"),
				instant(item, "approvedAt"),
				text(item, "rejectionReason"),
				text(item, "rejectedBy"),
				instant(item, "rejectedAt"),
				text(item, "publishedBy"),
				instant(item, "publishedAt"),
				number(item, "version"));
	}

	private TransactWriteItem put(Map<String, AttributeValue> item, String condition,
			Map<String, AttributeValue> values) {
		Put.Builder put = Put.builder().tableName(table.name()).item(item).conditionExpression(condition);
		if (values != null) {
			put.expressionAttributeValues(values);
		}
		return TransactWriteItem.builder().put(put.build()).build();
	}

	private static boolean firstReasonIsConditionFailure(TransactionCanceledException exception) {
		List<CancellationReason> reasons = exception.cancellationReasons();
		return !reasons.isEmpty() && "ConditionalCheckFailed".equals(reasons.get(0).code());
	}

	private String json(Map<String, Object> value) {
		try {
			return objectMapper.writeValueAsString(value);
		} catch (JsonProcessingException exception) {
			throw new IllegalStateException("The outbox envelope cannot be written as JSON.", exception);
		}
	}

	private static void optional(Map<String, AttributeValue> item, String name, Object value) {
		if (value != null) {
			item.put(name, s(value.toString()));
		}
	}

	private static String text(Map<String, AttributeValue> item, String name) {
		return item.containsKey(name) ? item.get(name).s() : null;
	}

	private static Instant instant(Map<String, AttributeValue> item, String name) {
		return item.containsKey(name) ? Instant.parse(item.get(name).s()) : null;
	}

	private static long number(Map<String, AttributeValue> item, String name) {
		return Long.parseLong(item.get(name).n());
	}

	private static String partition(UUID tenantId) {
		return "TENANT#" + tenantId;
	}

	private static AttributeValue s(String value) {
		return AttributeValue.fromS(value);
	}

	private static AttributeValue n(long value) {
		return AttributeValue.fromN(Long.toString(value));
	}
}
