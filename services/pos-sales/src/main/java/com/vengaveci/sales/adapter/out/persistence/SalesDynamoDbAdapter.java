package com.vengaveci.sales.adapter.out.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.sales.application.port.out.SalesOutbox;
import com.vengaveci.sales.application.port.out.SalesRepository;
import com.vengaveci.sales.domain.PaymentMethod;
import com.vengaveci.sales.domain.Sale;
import com.vengaveci.sales.domain.SaleLine;
import com.vengaveci.sales.domain.SalePage;
import com.vengaveci.sales.domain.SaleStatus;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.CancellationReason;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

/** Sales, idempotency records, and outbox events as items of one table; see {@link SalesTable}. */
@Component
class SalesDynamoDbAdapter implements SalesRepository, SalesOutbox {

	private static final String SALE_PREFIX = "SALE#";
	private static final String IDEMPOTENCY_PREFIX = "IDEMPOTENCY#";
	private static final String OUTBOX_PREFIX = "OUTBOX#";
	private static final String NOT_EXISTS = "attribute_not_exists(PK)";
	private static final String PENDING = "PENDING";
	private static final String PENDING_PARTITION = "OUTBOX#PENDING";

	private final DynamoDbClient dynamoDb;
	private final SalesTable table;
	private final ObjectMapper objectMapper;

	SalesDynamoDbAdapter(DynamoDbClient dynamoDb, SalesTable table, ObjectMapper objectMapper) {
		this.dynamoDb = dynamoDb;
		this.table = table;
		this.objectMapper = objectMapper;
	}

	@Override
	public boolean save(Sale sale, String idempotencyKey, String requestHash, Map<String, Object> outboxEnvelope) {
		String partition = partition(sale.tenantId());
		Map<String, AttributeValue> idempotency = new HashMap<>();
		idempotency.put(SalesTable.PARTITION_KEY, s(partition));
		idempotency.put(SalesTable.SORT_KEY, s(IDEMPOTENCY_PREFIX + idempotencyKey));
		idempotency.put("saleId", s(sale.id().toString()));
		idempotency.put("requestHash", s(requestHash));
		idempotency.put("createdAt", s(sale.occurredAt().toString()));

		Map<String, AttributeValue> outbox = new HashMap<>();
		outbox.put(SalesTable.PARTITION_KEY, s(partition));
		outbox.put(SalesTable.SORT_KEY, s(OUTBOX_PREFIX + outboxEnvelope.get("eventId")));
		outbox.put("eventType", s((String) outboxEnvelope.get("eventType")));
		outbox.put("aggregateId", s(sale.id().toString()));
		outbox.put("envelope", s(json(outboxEnvelope)));
		outbox.put("occurredAt", s(sale.occurredAt().toString()));
		outbox.put("publishStatus", s(PENDING));
		outbox.put(SalesTable.PENDING_PARTITION_KEY, s(PENDING_PARTITION));
		outbox.put(SalesTable.PENDING_SORT_KEY, s(sale.occurredAt() + "#" + outboxEnvelope.get("eventId")));
		outbox.put("eventId", s((String) outboxEnvelope.get("eventId")));
		outbox.put("tenantId", s(sale.tenantId().toString()));
		outbox.put("publishAttempts", n(0));

		try {
			// The idempotency record goes first so a duplicate key is cancellation reason 0.
			dynamoDb.transactWriteItems(request -> request.transactItems(
					put(idempotency),
					put(saleItem(sale)),
					put(outbox)));
			return true;
		} catch (TransactionCanceledException exception) {
			List<CancellationReason> reasons = exception.cancellationReasons();
			if (!reasons.isEmpty() && "ConditionalCheckFailed".equals(reasons.get(0).code())) {
				return false;
			}
			throw exception;
		}
	}

	@Override
	public Optional<IdempotencyRecord> findIdempotencyRecord(UUID tenantId, String idempotencyKey) {
		Map<String, AttributeValue> item = get(partition(tenantId), IDEMPOTENCY_PREFIX + idempotencyKey);
		if (item.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(new IdempotencyRecord(
				UUID.fromString(item.get("saleId").s()), item.get("requestHash").s()));
	}

	@Override
	public Optional<Sale> findSale(UUID tenantId, UUID saleId) {
		Map<String, AttributeValue> item = get(partition(tenantId), SALE_PREFIX + saleId);
		return item.isEmpty() ? Optional.empty() : Optional.of(sale(item));
	}

	@Override
	public SalePage findSales(UUID tenantId, UUID after, int limit) {
		Map<String, AttributeValue> values = new HashMap<>();
		values.put(":pk", s(partition(tenantId)));
		values.put(":prefix", s(SALE_PREFIX));
		QueryResponse response = dynamoDb.query(request -> {
			request.tableName(table.name())
					.keyConditionExpression("PK = :pk AND begins_with(SK, :prefix)")
					.expressionAttributeValues(values)
					.scanIndexForward(false)
					.consistentRead(true)
					.limit(limit + 1);
			if (after != null) {
				request.exclusiveStartKey(Map.of(
						SalesTable.PARTITION_KEY, s(partition(tenantId)),
						SalesTable.SORT_KEY, s(SALE_PREFIX + after)));
			}
		});
		List<Sale> sales = response.items().stream().limit(limit).map(this::sale).toList();
		// One extra item tells whether an older page exists without a second round trip.
		String nextCursor = response.items().size() > limit ? sales.get(sales.size() - 1).id().toString() : null;
		return new SalePage(sales, nextCursor);
	}

	@Override
	public List<PendingEvent> findPending(int limit) {
		return dynamoDb.query(request -> request
				.tableName(table.name())
				.indexName(SalesTable.PENDING_INDEX)
				.keyConditionExpression("GSI1PK = :pending")
				.expressionAttributeValues(Map.of(":pending", s(PENDING_PARTITION)))
				.scanIndexForward(true)
				.limit(limit))
				.items().stream()
				.map(item -> new PendingEvent(
						item.get(SalesTable.PARTITION_KEY).s(),
						item.get(SalesTable.SORT_KEY).s(),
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
					.key(Map.of(SalesTable.PARTITION_KEY, s(event.partitionKey()),
							SalesTable.SORT_KEY, s(event.sortKey())))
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
				.key(Map.of(SalesTable.PARTITION_KEY, s(event.partitionKey()),
						SalesTable.SORT_KEY, s(event.sortKey())))
				.updateExpression("ADD publishAttempts :one")
				.expressionAttributeValues(Map.of(":one", n(1))));
	}

	private Map<String, AttributeValue> saleItem(Sale sale) {
		List<AttributeValue> lines = new ArrayList<>();
		for (SaleLine line : sale.lines()) {
			lines.add(AttributeValue.fromM(Map.of(
					"productId", s(line.productId().toString()),
					"productName", s(line.productName()),
					"quantity", AttributeValue.fromN(line.quantity().toPlainString()),
					"unitPriceCents", n(line.unitPriceCents()),
					"lineTotalCents", n(line.lineTotalCents()))));
		}
		Map<String, AttributeValue> item = new HashMap<>();
		item.put(SalesTable.PARTITION_KEY, s(partition(sale.tenantId())));
		item.put(SalesTable.SORT_KEY, s(SALE_PREFIX + sale.id()));
		item.put("saleId", s(sale.id().toString()));
		item.put("tenantId", s(sale.tenantId().toString()));
		if (sale.storeId() != null) {
			item.put("storeId", s(sale.storeId().toString()));
		}
		item.put("status", s(sale.status().name()));
		item.put("paymentMethod", s(sale.paymentMethod().name()));
		item.put("lines", AttributeValue.fromL(lines));
		item.put("totalCents", n(sale.totalCents()));
		item.put("recordedBy", s(sale.recordedBy()));
		item.put("correlationId", s(sale.correlationId()));
		if (sale.clientOccurredAt() != null) {
			item.put("clientOccurredAt", s(sale.clientOccurredAt().toString()));
		}
		item.put("occurredAt", s(sale.occurredAt().toString()));
		return item;
	}

	private Sale sale(Map<String, AttributeValue> item) {
		List<SaleLine> lines = item.get("lines").l().stream()
				.map(AttributeValue::m)
				.map(line -> new SaleLine(
						UUID.fromString(line.get("productId").s()),
						line.get("productName").s(),
						new BigDecimal(line.get("quantity").n()),
						Long.parseLong(line.get("unitPriceCents").n()),
						Long.parseLong(line.get("lineTotalCents").n())))
				.toList();
		return new Sale(
				UUID.fromString(item.get("saleId").s()),
				UUID.fromString(item.get("tenantId").s()),
				item.containsKey("storeId") ? UUID.fromString(item.get("storeId").s()) : null,
				SaleStatus.valueOf(item.get("status").s()),
				PaymentMethod.valueOf(item.get("paymentMethod").s()),
				lines,
				Long.parseLong(item.get("totalCents").n()),
				item.get("recordedBy").s(),
				item.get("correlationId").s(),
				item.containsKey("clientOccurredAt") ? Instant.parse(item.get("clientOccurredAt").s()) : null,
				Instant.parse(item.get("occurredAt").s()));
	}

	private Map<String, AttributeValue> get(String partition, String sortKey) {
		return dynamoDb.getItem(request -> request
				.tableName(table.name())
				.consistentRead(true)
				.key(Map.of(SalesTable.PARTITION_KEY, s(partition), SalesTable.SORT_KEY, s(sortKey))))
				.item();
	}

	private TransactWriteItem put(Map<String, AttributeValue> item) {
		return TransactWriteItem.builder()
				.put(Put.builder().tableName(table.name()).item(item).conditionExpression(NOT_EXISTS).build())
				.build();
	}

	private String json(Map<String, Object> value) {
		try {
			return objectMapper.writeValueAsString(value);
		} catch (JsonProcessingException exception) {
			throw new IllegalStateException("The outbox envelope cannot be written as JSON.", exception);
		}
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
