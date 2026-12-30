package com.vengaveci.promotions.adapter.out.persistence;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.GlobalSecondaryIndex;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.Projection;
import software.amazon.awssdk.services.dynamodb.model.ProjectionType;
import software.amazon.awssdk.services.dynamodb.model.ResourceNotFoundException;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.dynamodb.model.TableStatus;

/**
 * The single promotions table: PK = TENANT#{tenantId} and SK = PROMOTION#{promotionId}, LOT#{lotId} (one
 * promotion per lot), or OUTBOX#{eventId}. The sparse index outbox-pending (GSI1PK = OUTBOX#PENDING,
 * GSI1SK = occurredAt#eventId) holds only unpublished outbox items, for the relay. Terraform owns the table in QA
 * and Production; locally the service can create it when promotions.dynamodb.create-table is true. Readiness is
 * down while the table is missing.
 */
@Component("dynamodb")
class PromotionsTable implements HealthIndicator {

	static final String PARTITION_KEY = "PK";
	static final String SORT_KEY = "SK";
	static final String PENDING_INDEX = "outbox-pending";
	static final String PENDING_PARTITION_KEY = "GSI1PK";
	static final String PENDING_SORT_KEY = "GSI1SK";

	private final DynamoDbClient dynamoDb;
	private final String tableName;
	private final boolean createTable;

	PromotionsTable(
			DynamoDbClient dynamoDb,
			@Value("${promotions.dynamodb.table}") String tableName,
			@Value("${promotions.dynamodb.create-table:false}") boolean createTable) {
		this.dynamoDb = dynamoDb;
		this.tableName = tableName;
		this.createTable = createTable;
	}

	String name() {
		return tableName;
	}

	@EventListener(ApplicationReadyEvent.class)
	void createWhenAllowed() {
		if (!createTable) {
			return;
		}
		try {
			dynamoDb.describeTable(request -> request.tableName(tableName));
		} catch (ResourceNotFoundException missing) {
			dynamoDb.createTable(request -> request
					.tableName(tableName)
					.billingMode(BillingMode.PAY_PER_REQUEST)
					.attributeDefinitions(
							AttributeDefinition.builder().attributeName(PARTITION_KEY)
									.attributeType(ScalarAttributeType.S).build(),
							AttributeDefinition.builder().attributeName(SORT_KEY)
									.attributeType(ScalarAttributeType.S).build(),
							AttributeDefinition.builder().attributeName(PENDING_PARTITION_KEY)
									.attributeType(ScalarAttributeType.S).build(),
							AttributeDefinition.builder().attributeName(PENDING_SORT_KEY)
									.attributeType(ScalarAttributeType.S).build())
					.keySchema(
							KeySchemaElement.builder().attributeName(PARTITION_KEY).keyType(KeyType.HASH).build(),
							KeySchemaElement.builder().attributeName(SORT_KEY).keyType(KeyType.RANGE).build())
					.globalSecondaryIndexes(GlobalSecondaryIndex.builder()
							.indexName(PENDING_INDEX)
							.keySchema(
									KeySchemaElement.builder().attributeName(PENDING_PARTITION_KEY)
											.keyType(KeyType.HASH).build(),
									KeySchemaElement.builder().attributeName(PENDING_SORT_KEY)
											.keyType(KeyType.RANGE).build())
							.projection(Projection.builder().projectionType(ProjectionType.ALL).build())
							.build()));
			dynamoDb.waiter().waitUntilTableExists(request -> request.tableName(tableName));
		}
	}

	@Override
	public Health health() {
		try {
			TableStatus status = dynamoDb.describeTable(request -> request.tableName(tableName))
					.table().tableStatus();
			return status == TableStatus.ACTIVE ? Health.up().build() : Health.down().build();
		} catch (SdkException exception) {
			return Health.down().build();
		}
	}
}
