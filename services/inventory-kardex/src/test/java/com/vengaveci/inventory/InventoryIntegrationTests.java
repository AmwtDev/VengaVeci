package com.vengaveci.inventory;

import com.vengaveci.inventory.application.port.out.StockRiskRepository;
import com.vengaveci.inventory.application.usecase.DetectStockRiskUseCase;
import com.vengaveci.inventory.application.usecase.OutboxRelay;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.LocalDate;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.MethodOrderer.OrderAnnotation;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.contracts.inventory.v1.CheckAvailabilityRequest;
import com.vengaveci.contracts.inventory.v1.CheckAvailabilityResponse;
import com.vengaveci.contracts.inventory.v1.ItemRequest;
import com.vengaveci.contracts.inventory.v1.StockAvailabilityGrpc;
import com.vengaveci.inventory.adapter.in.grpc.GrpcServer;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(OrderAnnotation.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class InventoryIntegrationTests {

	private static final String KEYCLOAK_VERSION = "24.0.5";
	private static final String ADMIN_USERNAME = "test-admin";
	private static final String ADMIN_PASSWORD = "test-admin-password";
	private static final String CLIENT_ID = "inventory-kardex-integration-tests";
	private static final String CLIENT_SECRET = UUID.randomUUID().toString();
	private static final String WRONG_AUDIENCE_CLIENT_ID = "inventory-kardex-wrong-audience-tests";
	private static final String WRONG_AUDIENCE_CLIENT_SECRET = UUID.randomUUID().toString();
	private static final String OWNER_A_USERNAME = "owner-a";
	private static final String OWNER_A_PASSWORD = "owner-a-password";
	private static final String OWNER_B_USERNAME = "owner-b";
	private static final String OWNER_B_PASSWORD = "owner-b-password";
	private static final String CASHIER_USERNAME = "cashier-a";
	private static final String CASHIER_PASSWORD = "cashier-a-password";
	private static final String ADMIN_SAAS_USERNAME = "admin-saas";
	private static final String ADMIN_SAAS_PASSWORD = "admin-saas-password";
	private static final String CUSTOMER_USERNAME = "customer";
	private static final String CUSTOMER_PASSWORD = "customer-password";
	private static final String NO_ROLE_USERNAME = "no-role";
	private static final String NO_ROLE_PASSWORD = "no-role-password";
	private static final String NO_TENANT_USERNAME = "owner-no-tenant";
	private static final String NO_TENANT_PASSWORD = "owner-no-tenant-password";
	private static final String MALFORMED_TENANT_USERNAME = "owner-malformed-tenant";
	private static final String MALFORMED_TENANT_PASSWORD = "owner-malformed-tenant-password";
	private static final UUID TENANT_A = UUID.randomUUID();
	private static final UUID TENANT_B = UUID.randomUUID();
	private static final String REALM = "vengaveci";
	private static final Path REALM_EXPORT = Path.of("..", "..", "infra", "keycloak", "realm-export.json")
			.toAbsolutePath()
			.normalize();

	private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
			.withDatabaseName("inventory")
			.withUsername("inventory")
			.withPassword("inventory_test_password");

	private static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka-native:3.8.0");

	private static final GenericContainer<?> KEYCLOAK = new GenericContainer<>(
			"quay.io/keycloak/keycloak:" + KEYCLOAK_VERSION)
			.withEnv("KEYCLOAK_ADMIN", ADMIN_USERNAME)
			.withEnv("KEYCLOAK_ADMIN_PASSWORD", ADMIN_PASSWORD)
			.withCopyFileToContainer(
					MountableFile.forHostPath(REALM_EXPORT),
					"/opt/keycloak/data/import/realm-export.json")
			.withCommand("start-dev", "--import-realm")
			.withExposedPorts(8080)
			.withStartupTimeout(java.time.Duration.ofMinutes(10));

	private static final HttpClient HTTP_CLIENT = HttpClient.newHttpClient();
	private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
	private static String issuerUri;
	private static String ownerAToken;
	private static String ownerBToken;
	private static Map<String, String> forbiddenTokens;
	private static String wrongAudienceToken;
	private static String noTenantToken;
	private static String malformedTenantToken;
	private static String cashierToken;
	private static final UUID RICE = UUID.randomUUID();
	private static final UUID BREAD = UUID.randomUUID();
	private static final UUID MILK = UUID.randomUUID();

	@Autowired
	private DetectStockRiskUseCase detectStockRisk;

	@Autowired
	private OutboxRelay outboxRelay;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private GrpcServer grpcServer;

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@AfterAll
	static void stopContainers() {
		if (KEYCLOAK.isRunning()) {
			KEYCLOAK.stop();
		}
		if (POSTGRES.isRunning()) {
			POSTGRES.stop();
		}
		if (KAFKA.isRunning()) {
			KAFKA.stop();
		}
	}

	@DynamicPropertySource
	static void configureProperties(DynamicPropertyRegistry registry) {
		POSTGRES.start();
		KAFKA.start();
		KEYCLOAK.start();
		issuerUri = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080) + "/realms/" + REALM;

		registry.add("DB_URL", POSTGRES::getJdbcUrl);
		registry.add("DB_USERNAME", POSTGRES::getUsername);
		registry.add("DB_PASSWORD", POSTGRES::getPassword);
		registry.add("KAFKA_BOOTSTRAP_SERVERS", KAFKA::getBootstrapServers);
		registry.add("inventory.grpc.port", () -> "0");
		registry.add("inventory.events.retry.max-elapsed", () -> "1s");
		// The tests run the relay and the risk job themselves, at the moment they check them.
		registry.add("inventory.outbox.relay.interval", () -> "1h");
		registry.add("inventory.risk.initial-delay", () -> "1h");
		registry.add("KEYCLOAK_ISSUER_URI", () -> issuerUri);
		registry.add("KEYCLOAK_JWK_SET_URI", () -> issuerUri + "/protocol/openid-connect/certs");
		registry.add("CONFIG_SERVER_URL", () -> "");
		registry.add("EUREKA_SERVER_URL", () -> "");
		registry.add("spring.cloud.config.enabled", () -> false);
		registry.add("spring.cloud.discovery.enabled", () -> false);
		registry.add("eureka.client.enabled", () -> false);

		configureKeycloakUsersAndClient();
		ownerAToken = token(OWNER_A_USERNAME, OWNER_A_PASSWORD);
		ownerBToken = token(OWNER_B_USERNAME, OWNER_B_PASSWORD);
		cashierToken = token(CASHIER_USERNAME, CASHIER_PASSWORD);
		forbiddenTokens = Map.of(
				"ADMIN_SAAS", token(ADMIN_SAAS_USERNAME, ADMIN_SAAS_PASSWORD),
				"CUSTOMER", token(CUSTOMER_USERNAME, CUSTOMER_PASSWORD),
				"no role", token(NO_ROLE_USERNAME, NO_ROLE_PASSWORD));
		noTenantToken = token(NO_TENANT_USERNAME, NO_TENANT_PASSWORD);
		malformedTenantToken = token(MALFORMED_TENANT_USERNAME, MALFORMED_TENANT_PASSWORD);
		wrongAudienceToken = token(
				OWNER_A_USERNAME,
				OWNER_A_PASSWORD,
				WRONG_AUDIENCE_CLIENT_ID,
				WRONG_AUDIENCE_CLIENT_SECRET);
	}

	private static final String RECEIPTS = "/api/v1/inventory/receipts";
	private static final String KARDEX = "/api/v1/inventory/kardex";
	private static final String BALANCES = "/api/v1/inventory/balances";

	@Test
	@Order(1)
	void ownerRecordsAReceiptAndTheKardexAndBalancesFollow() {
		assertTrue(java.nio.file.Files.isRegularFile(REALM_EXPORT), "The realm export must exist.");
		assertEquals(TENANT_A.toString(), tokenClaims(ownerAToken).get("tenant_id"));

		Response receipt = request(HttpMethod.POST, RECEIPTS, ownerAToken, Map.of(
				"supplierReference", "Factura 001-001-123",
				"tenantId", TENANT_B.toString(),
				"items", List.of(
						Map.of("productId", RICE.toString(), "quantity", 10, "unitCostCents", 90,
								"expiresOn", "2027-06-30"),
						Map.of("productId", BREAD.toString(), "quantity", 30, "unitCostCents", 10),
						Map.of("productId", RICE.toString(), "quantity", 2.5, "unitCostCents", 95))),
				Map.of("Idempotency-Key", "factura-001"));
		assertEquals(HttpStatus.CREATED, receipt.status(), String.valueOf(receipt.body()));
		assertEquals("false", receipt.header("Idempotent-Replayed"));
		assertEquals(TENANT_A.toString(), receipt.body().get("tenantId"));
		List<Map<String, Object>> lots = items(receipt);
		assertEquals(3, lots.size());
		assertEquals(12.5, ((Number) lots.get(2).get("balanceAfter")).doubleValue());
		assertEquals("2027-06-30", lots.get(0).get("expiresOn"));

		Response kardex = request(HttpMethod.GET, KARDEX + "?productId=" + RICE, ownerAToken, null, Map.of());
		assertEquals(HttpStatus.OK, kardex.status());
		assertEquals(12.5, ((Number) kardex.body().get("onHand")).doubleValue());
		List<Map<String, Object>> movements = items(kardex);
		assertEquals(2, movements.size());
		assertEquals("RECEIPT", movements.get(0).get("type"));
		assertEquals(2.5, ((Number) movements.get(0).get("quantityDelta")).doubleValue());
		assertEquals("STOCK_RECEIPT", movements.get(0).get("referenceType"));
		assertEquals(receipt.body().get("receiptId"), movements.get(0).get("referenceId"));
		assertNull(kardex.body().get("nextCursor"));

		Response firstPage =
				request(HttpMethod.GET, KARDEX + "?productId=" + RICE + "&limit=1", ownerAToken, null, Map.of());
		assertEquals(1, items(firstPage).size());
		Object cursor = firstPage.body().get("nextCursor");
		assertNotNull(cursor);
		Response secondPage = request(HttpMethod.GET,
				KARDEX + "?productId=" + RICE + "&limit=1&cursor=" + cursor, ownerAToken, null, Map.of());
		assertEquals(10.0, ((Number) items(secondPage).get(0).get("quantityDelta")).doubleValue());
		assertNull(secondPage.body().get("nextCursor"));

		Response balances = request(HttpMethod.GET, BALANCES, ownerAToken, null, Map.of());
		assertEquals(HttpStatus.OK, balances.status());
		assertEquals(2, items(balances).size());

		Map<String, Object> event = jdbcTemplate.queryForMap(
				"SELECT envelope::text AS envelope, tenant_id, published_at FROM inventory_outbox");
		Map<?, ?> envelope = parseMap((String) event.get("envelope"));
		assertEquals("StockReceived.v1", envelope.get("eventType"));
		assertEquals(TENANT_A.toString(), envelope.get("tenantId"));
		assertEquals(receipt.body().get("receiptId"), envelope.get("aggregateId"));
		assertEquals(3, ((List<?>) ((Map<?, ?>) envelope.get("payload")).get("lines")).size());
		assertNull(event.get("published_at"));
	}

	@Test
	@Order(2)
	void sameKeyReplaysAndAChangedRequestIsAConflict() {
		Map<String, Object> body = Map.of("items", List.of(
				Map.of("productId", BREAD.toString(), "quantity", 5, "unitCostCents", 10)));
		Response first = request(HttpMethod.POST, RECEIPTS, ownerAToken, body, Map.of("Idempotency-Key", "f-002"));
		Response replay = request(HttpMethod.POST, RECEIPTS, ownerAToken, body, Map.of("Idempotency-Key", "f-002"));
		assertEquals(HttpStatus.CREATED, replay.status());
		assertEquals("true", replay.header("Idempotent-Replayed"));
		assertEquals(first.body().get("receiptId"), replay.body().get("receiptId"));

		Response changed = request(HttpMethod.POST, RECEIPTS, ownerAToken, Map.of("items", List.of(
				Map.of("productId", BREAD.toString(), "quantity", 6, "unitCostCents", 10))),
				Map.of("Idempotency-Key", "f-002"));
		assertEquals(HttpStatus.CONFLICT, changed.status());
		assertEquals("IDEMPOTENCY_KEY_REUSED", changed.body().get("code"));
		assertErrorShape(changed.body());

		Response bread = request(HttpMethod.GET, KARDEX + "?productId=" + BREAD, ownerAToken, null, Map.of());
		assertEquals(35.0, ((Number) bread.body().get("onHand")).doubleValue());
		assertEquals(2, outboxCount(TENANT_A));
	}

	@Test
	@Order(3)
	void tenantBSeesNoneOfTenantAsStockAndKeysAreScopedToTheTenant() {
		Response kardex = request(HttpMethod.GET, KARDEX + "?productId=" + RICE, ownerBToken, null, Map.of());
		assertEquals(HttpStatus.OK, kardex.status());
		assertEquals(0.0, ((Number) kardex.body().get("onHand")).doubleValue());
		assertTrue(items(kardex).isEmpty());
		assertTrue(items(request(HttpMethod.GET, BALANCES, ownerBToken, null, Map.of())).isEmpty());

		Response own = request(HttpMethod.POST, RECEIPTS, ownerBToken, Map.of("items", List.of(
				Map.of("productId", RICE.toString(), "quantity", 1, "unitCostCents", 1))),
				Map.of("Idempotency-Key", "factura-001"));
		assertEquals(HttpStatus.CREATED, own.status());
		assertEquals("false", own.header("Idempotent-Replayed"));
		assertEquals(1, outboxCount(TENANT_B));
	}

	@Test
	@Order(4)
	void cashierReadsBalancesOnly() {
		assertEquals(HttpStatus.OK, request(HttpMethod.GET, BALANCES, cashierToken, null, Map.of()).status());
		assertEquals(HttpStatus.FORBIDDEN,
				request(HttpMethod.GET, KARDEX + "?productId=" + RICE, cashierToken, null, Map.of()).status());
		assertEquals(HttpStatus.FORBIDDEN, request(HttpMethod.POST, RECEIPTS, cashierToken, Map.of("items", List.of(
				Map.of("productId", RICE.toString(), "quantity", 1, "unitCostCents", 1))), Map.of()).status());
	}

	@Test
	@Order(5)
	void otherRolesMissingTenantAndWrongAudienceAreRejected() {
		int movementsBefore = movementCount();
		forbiddenTokens.forEach((role, token) -> {
			for (ApiCall call : allRoutes()) {
				Response response = request(call.method(), call.path(), token, call.body(), Map.of());
				assertEquals(HttpStatus.FORBIDDEN, response.status(), role + ": " + call.path());
				assertEquals("FORBIDDEN", response.body().get("code"));
			}
		});
		for (ApiCall call : allRoutes()) {
			assertEquals(HttpStatus.FORBIDDEN,
					request(call.method(), call.path(), noTenantToken, call.body(), Map.of()).status());
			assertEquals(HttpStatus.UNAUTHORIZED,
					request(call.method(), call.path(), malformedTenantToken, call.body(), Map.of()).status());
			Response anonymous = request(call.method(), call.path(), null, call.body(), Map.of());
			assertEquals(HttpStatus.UNAUTHORIZED, anonymous.status());
			assertErrorShape(anonymous.body());
		}
		assertEquals(HttpStatus.UNAUTHORIZED,
				request(HttpMethod.GET, BALANCES, wrongAudienceToken, null, Map.of()).status());
		assertEquals(movementsBefore, movementCount());
	}

	@Test
	@Order(6)
	void invalidRequestReturnsFieldValidationError() {
		Response response = request(HttpMethod.POST, RECEIPTS, ownerAToken, Map.of("items", List.of(
				Map.of("productId", RICE.toString(), "quantity", -1, "unitCostCents", 1))), Map.of());
		assertEquals(HttpStatus.BAD_REQUEST, response.status());
		assertEquals("VALIDATION_ERROR", response.body().get("code"));
		assertEquals(List.of("items[0].quantity"), response.body().get("details"));
		assertErrorShape(response.body());
	}

	@Test
	@Order(6)
	void stockAvailabilityOverGrpcUsesTheCallersTenantAndRejectsOthers() {
		ManagedChannel channel = ManagedChannelBuilder.forAddress("127.0.0.1", grpcServer.port()).usePlaintext().build();
		try {
			CheckAvailabilityRequest request = CheckAvailabilityRequest.newBuilder()
					.addItems(ItemRequest.newBuilder().setProductId(RICE.toString()).setQuantity("12.5"))
					.addItems(ItemRequest.newBuilder().setProductId(BREAD.toString()).setQuantity("1000"))
					.addItems(ItemRequest.newBuilder().setProductId(UUID.randomUUID().toString()).setQuantity("1"))
					.build();
			CheckAvailabilityResponse cashier = grpc(channel, cashierToken).checkAvailability(request);
			assertEquals("12.500", cashier.getItems(0).getOnHand());
			assertTrue(cashier.getItems(0).getAvailable());
			assertEquals(0, new BigDecimal(cashier.getItems(1).getOnHand()).compareTo(onHand(TENANT_A, BREAD)));
			assertFalse(cashier.getItems(1).getAvailable());
			assertEquals("0.000", cashier.getItems(2).getOnHand());
			assertFalse(cashier.getItems(2).getAvailable());

			// Tenant B gets its own stock of the same product, never tenant A's.
			BigDecimal tenantBRice = new BigDecimal(
					grpc(channel, ownerBToken).checkAvailability(request).getItems(0).getOnHand());
			assertEquals(0, tenantBRice.compareTo(onHand(TENANT_B, RICE)));
			assertTrue(tenantBRice.compareTo(new BigDecimal("12.500")) != 0);
			assertGrpcStatus(Status.Code.UNAUTHENTICATED,
					() -> StockAvailabilityGrpc.newBlockingStub(channel).checkAvailability(request));
			assertGrpcStatus(Status.Code.UNAUTHENTICATED,
					() -> grpc(channel, wrongAudienceToken).checkAvailability(request));
			assertGrpcStatus(Status.Code.PERMISSION_DENIED,
					() -> grpc(channel, noTenantToken).checkAvailability(request));
			assertGrpcStatus(Status.Code.PERMISSION_DENIED,
					() -> grpc(channel, forbiddenTokens.get("CUSTOMER")).checkAvailability(request));
			assertGrpcStatus(Status.Code.INVALID_ARGUMENT, () -> grpc(channel, cashierToken).checkAvailability(
					CheckAvailabilityRequest.newBuilder().addItems(ItemRequest.newBuilder()
							.setProductId(RICE.toString()).setQuantity("1.0001")).build()));
			assertGrpcStatus(Status.Code.INVALID_ARGUMENT,
					() -> grpc(channel, cashierToken).checkAvailability(CheckAvailabilityRequest.getDefaultInstance()));
		} finally {
			channel.shutdownNow();
		}
	}

	private static StockAvailabilityGrpc.StockAvailabilityBlockingStub grpc(ManagedChannel channel, String token) {
		Metadata headers = new Metadata();
		headers.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), "Bearer " + token);
		return StockAvailabilityGrpc.newBlockingStub(channel)
				.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
	}

	private static void assertGrpcStatus(Status.Code expected, Runnable call) {
		StatusRuntimeException exception = org.junit.jupiter.api.Assertions.assertThrows(
				StatusRuntimeException.class, call::run);
		assertEquals(expected, exception.getStatus().getCode());
	}

	@Test
	@Order(7)
	void saleRecordedEventsLowerTheStockOnceAndBadEventsGoToTheDeadLetterTopic() throws Exception {
		BigDecimal before = onHand(TENANT_A, RICE);
		String saleId = UUID.randomUUID().toString();
		String eventId = UUID.randomUUID().toString();
		String event = OBJECT_MAPPER.writeValueAsString(Map.of(
				"eventId", eventId,
				"eventType", "SaleRecorded.v1",
				"schemaVersion", 1,
				"occurredAt", "2026-12-28T16:00:00Z",
				"tenantId", TENANT_A.toString(),
				"aggregateType", "Sale",
				"aggregateId", saleId,
				"correlationId", "corr-sale",
				"producer", "pos-sales",
				"payload", Map.of("saleId", saleId, "totalCents", 250, "lines", List.of(
						Map.of("productId", RICE.toString(), "quantity", "2.000", "unitPriceCents", 125,
								"lineTotalCents", 250)))));
		try (KafkaProducer<String, String> producer = producer()) {
			producer.send(new ProducerRecord<>("sale.recorded.v1", TENANT_A.toString(), event)).get();
			// The same event delivered again, as a relay retry would.
			producer.send(new ProducerRecord<>("sale.recorded.v1", TENANT_A.toString(), event)).get();
			producer.send(new ProducerRecord<>("sale.recorded.v1", TENANT_A.toString(), "not an event")).get();
		}

		List<ConsumerRecord<String, String>> deadLetters = readTopic("sale.recorded.v1.dlq", 1);
		assertEquals("not an event", deadLetters.get(0).value());
		awaitProcessed(eventId);
		assertEquals(before.subtract(new BigDecimal("2.000")), onHand(TENANT_A, RICE));
		assertEquals(1, jdbcTemplate.queryForObject(
				"SELECT count(*) FROM inventory_movement WHERE movement_type = 'SALE' AND reference_id = ?",
				Integer.class, saleId));

		Response kardex = request(HttpMethod.GET, KARDEX + "?productId=" + RICE, ownerAToken, null, Map.of());
		Map<String, Object> latest = items(kardex).get(0);
		assertEquals("SALE", latest.get("type"));
		assertEquals(-2.0, ((Number) latest.get("quantityDelta")).doubleValue());
		assertEquals(saleId, latest.get("referenceId"));
	}

	@Test
	@Order(8)
	void wasteRecordedEventsLowerTheStockOnceAndBadEventsGoToTheDeadLetterTopic() throws Exception {
		BigDecimal before = onHand(TENANT_A, RICE);
		String wasteId = UUID.randomUUID().toString();
		String eventId = UUID.randomUUID().toString();
		String event = OBJECT_MAPPER.writeValueAsString(Map.of(
				"eventId", eventId,
				"eventType", "WasteRecorded.v1",
				"schemaVersion", 1,
				"occurredAt", "2026-12-28T21:00:00Z",
				"tenantId", TENANT_A.toString(),
				"aggregateType", "WasteRecord",
				"aggregateId", wasteId,
				"correlationId", "corr-waste",
				"producer", "expenses-waste",
				"payload", Map.of("wasteId", wasteId, "occurredAt", "2026-12-28T15:00:00Z", "items", List.of(
						Map.of("lineNumber", 1, "productId", RICE.toString(), "quantity", "1.500",
								"reason", "SPOILED")))));
		try (KafkaProducer<String, String> producer = producer()) {
			producer.send(new ProducerRecord<>("waste.recorded.v1", TENANT_A.toString(), event)).get();
			producer.send(new ProducerRecord<>("waste.recorded.v1", TENANT_A.toString(), event)).get();
			producer.send(new ProducerRecord<>("waste.recorded.v1", TENANT_A.toString(), "{}")).get();
		}

		assertEquals("{}", readTopic("waste.recorded.v1.dlq", 1).get(0).value());
		awaitProcessed(eventId);
		assertEquals(before.subtract(new BigDecimal("1.500")), onHand(TENANT_A, RICE));
		assertEquals(1, jdbcTemplate.queryForObject(
				"SELECT count(*) FROM inventory_movement WHERE movement_type = 'WASTE' AND reference_id = ?",
				Integer.class, wasteId));

		Map<String, Object> latest = items(request(HttpMethod.GET, KARDEX + "?productId=" + RICE, ownerAToken,
				null, Map.of())).get(0);
		assertEquals("WASTE", latest.get("type"));
		assertEquals("WASTE_RECORD", latest.get("referenceType"));
		assertEquals(wasteId, latest.get("referenceId"));
	}

	@Test
	@Order(9)
	void lotsThatWillNotSellBeforeExpiryRaiseOneRiskEventEachAndTheOutboxReachesKafka() throws Exception {
		LocalDate today = LocalDate.now(DetectStockRiskUseCase.STORE_ZONE);
		Response receiptA = request(HttpMethod.POST, RECEIPTS, ownerAToken, Map.of("items", List.of(
				Map.of("productId", MILK.toString(), "quantity", 10, "unitCostCents", 85, "expiresOn", today.plusDays(1).toString()),
				Map.of("productId", MILK.toString(), "quantity", 5, "unitCostCents", 85, "expiresOn", today.plusDays(20).toString()))),
				Map.of());
		assertEquals(HttpStatus.CREATED, receiptA.status(), String.valueOf(receiptA.body()));
		String expiringLot = (String) items(receiptA).get(0).get("lotId");
		Response receiptB = request(HttpMethod.POST, RECEIPTS, ownerBToken, Map.of("items", List.of(
				Map.of("productId", MILK.toString(), "quantity", 4, "unitCostCents", 90, "expiresOn", today.toString()))),
				Map.of());
		assertEquals(HttpStatus.CREATED, receiptB.status());

		// Tenant A sold 2 bottles today: 15 on hand, the later lot holds 5, the expiring one 8.
		String saleId = UUID.randomUUID().toString();
		String eventId = UUID.randomUUID().toString();
		try (KafkaProducer<String, String> producer = producer()) {
			producer.send(new ProducerRecord<>("sale.recorded.v1", TENANT_A.toString(), OBJECT_MAPPER.writeValueAsString(Map.of(
					"eventId", eventId, "eventType", "SaleRecorded.v1", "schemaVersion", 1,
					"occurredAt", java.time.Instant.now().toString(), "tenantId", TENANT_A.toString(),
					"aggregateType", "Sale", "aggregateId", saleId, "correlationId", "corr-risk", "producer", "pos-sales",
					"payload", Map.of("saleId", saleId, "totalCents", 220, "lines", List.of(
							Map.of("productId", MILK.toString(), "quantity", "2.000", "unitPriceCents", 110, "lineTotalCents", 220))))))).get();
		}
		awaitProcessed(eventId);

		TransactionTemplate transaction = new TransactionTemplate(transactionManager);
		for (int run = 0; run < 2; run++) {
			for (StockRiskRepository.ProductKey product : detectStockRisk.candidates()) {
				transaction.execute(status -> detectStockRisk.evaluate(product, "corr-risk-job"));
			}
		}
		List<Map<String, Object>> signals = jdbcTemplate.queryForList(
				"SELECT envelope::text AS envelope FROM inventory_outbox WHERE event_type = 'StockRiskDetected.v1' ORDER BY occurred_at");
		assertEquals(2, signals.size(), "one per lot, though the job ran twice");
		Map<?, ?> riskA = signals.stream().map(row -> parseMap((String) row.get("envelope")))
				.filter(envelope -> TENANT_A.toString().equals(envelope.get("tenantId"))).findFirst().orElseThrow();
		Map<?, ?> payloadA = (Map<?, ?>) riskA.get("payload");
		assertEquals(expiringLot, payloadA.get("lotId"));
		assertEquals("8.000", payloadA.get("quantityInLot"));
		// 2 sold in 14 days: 0.143 a day, 0.286 in two days.
		assertEquals("7.714", payloadA.get("quantityAtRisk"));
		assertEquals(85, ((Number) payloadA.get("unitCostCents")).intValue());
		Map<?, ?> riskB = signals.stream().map(row -> parseMap((String) row.get("envelope")))
				.filter(envelope -> TENANT_B.toString().equals(envelope.get("tenantId"))).findFirst().orElseThrow();
		assertEquals("4.000", ((Map<?, ?>) riskB.get("payload")).get("quantityAtRisk"));

		while (outboxRelay.publishPending() > 0) {
			// Drain every pending event, receipts included.
		}
		assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM inventory_outbox WHERE published_at IS NULL", Integer.class));
		List<ConsumerRecord<String, String>> risks = readTopicUntil("stock.risk-detected.v1", 2);
		assertTrue(risks.stream().anyMatch(record -> record.key().equals(TENANT_A.toString())
				&& record.value().contains(expiringLot)));
		assertTrue(readTopicUntil("stock.received.v1", 1).stream()
				.anyMatch(record -> record.value().contains((String) receiptA.body().get("receiptId"))));
	}

	@Test
	@Order(10)
	@ExtendWith(OutputCaptureExtension.class)
	void serviceDoesNotLogBearerTokensOrClientSecret(CapturedOutput output) {
		request(HttpMethod.GET, BALANCES, ownerAToken, null, Map.of());
		assertFalse(output.getAll().contains(ownerAToken));
		assertFalse(output.getAll().contains(CLIENT_SECRET));
	}

	@Test
	@Order(11)
	void readinessRequiresDatabaseAndLivenessRemainsHealthy() {
		assertEquals(HttpStatus.OK,
				request(HttpMethod.GET, "/actuator/health/readiness", null, null, Map.of()).status());
		POSTGRES.stop();
		assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
				request(HttpMethod.GET, "/actuator/health/readiness", null, null, Map.of()).status());
		assertEquals(HttpStatus.OK,
				request(HttpMethod.GET, "/actuator/health/liveness", null, null, Map.of()).status());
	}

	private static void configureKeycloakUsersAndClient() {
		try {
			String adminToken = adminToken();
			String adminBase = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080)
					+ "/admin/realms/" + REALM;
			String clientInternalId = createClient(adminBase, adminToken);
			addProtocolMapper(adminBase, adminToken, clientInternalId, Map.of(
					"name", "API audience",
					"protocol", "openid-connect",
					"protocolMapper", "oidc-audience-mapper",
					"config", Map.of(
							"included.custom.audience", "vengaveci-api",
							"access.token.claim", "true",
							"id.token.claim", "false",
							"introspection.token.claim", "true")));
			addProtocolMapper(adminBase, adminToken, clientInternalId, Map.of(
					"name", "Tenant ID",
					"protocol", "openid-connect",
					"protocolMapper", "oidc-usermodel-attribute-mapper",
					"config", Map.of(
							"user.attribute", "tenant_id",
							"claim.name", "tenant_id",
							"jsonType.label", "String",
							"access.token.claim", "true",
							"id.token.claim", "true",
							"userinfo.token.claim", "true")));
			String wrongAudienceClientId = createClient(
					adminBase,
					adminToken,
					WRONG_AUDIENCE_CLIENT_ID,
					WRONG_AUDIENCE_CLIENT_SECRET);
			addProtocolMapper(adminBase, adminToken, wrongAudienceClientId, Map.of(
					"name", "Tenant ID",
					"protocol", "openid-connect",
					"protocolMapper", "oidc-usermodel-attribute-mapper",
					"config", Map.of(
							"user.attribute", "tenant_id",
							"claim.name", "tenant_id",
							"jsonType.label", "String",
							"access.token.claim", "true",
							"id.token.claim", "true",
							"userinfo.token.claim", "true")));
			createUser(adminBase, adminToken, OWNER_A_USERNAME, OWNER_A_PASSWORD, TENANT_A.toString(), "OWNER");
			createUser(adminBase, adminToken, OWNER_B_USERNAME, OWNER_B_PASSWORD, TENANT_B.toString(), "OWNER");
			createUser(adminBase, adminToken, CASHIER_USERNAME, CASHIER_PASSWORD, TENANT_A.toString(), "CASHIER");
			createUser(adminBase, adminToken, ADMIN_SAAS_USERNAME, ADMIN_SAAS_PASSWORD, null, "ADMIN_SAAS");
			createUser(adminBase, adminToken, CUSTOMER_USERNAME, CUSTOMER_PASSWORD, null, "CUSTOMER");
			createUser(adminBase, adminToken, NO_ROLE_USERNAME, NO_ROLE_PASSWORD, TENANT_A.toString(), null);
			createUser(adminBase, adminToken, NO_TENANT_USERNAME, NO_TENANT_PASSWORD, null, "OWNER");
			createUser(
					adminBase,
					adminToken,
					MALFORMED_TENANT_USERNAME,
					MALFORMED_TENANT_PASSWORD,
					"not-a-uuid",
					"OWNER");
		} catch (IOException | InterruptedException exception) {
			throw new IllegalStateException("Could not configure Keycloak integration-test fixtures.", exception);
		}
	}

	private static String createClient(String adminBase, String adminToken)
			throws IOException, InterruptedException {
		return createClient(adminBase, adminToken, CLIENT_ID, CLIENT_SECRET);
	}

	private static String createClient(
			String adminBase,
			String adminToken,
			String clientId,
			String clientSecret) throws IOException, InterruptedException {
		HttpResponse<String> response = sendJson(
				"POST",
				adminBase + "/clients",
				adminToken,
				Map.of(
						"clientId", clientId,
						"enabled", true,
						"protocol", "openid-connect",
						"publicClient", false,
						"secret", clientSecret,
						"directAccessGrantsEnabled", true,
						"serviceAccountsEnabled", true));
		assertEquals(201, response.statusCode());
		String location = response.headers().firstValue("Location").orElseThrow();
		String internalId = location.substring(location.lastIndexOf('/') + 1);
		addProtocolMapper(adminBase, adminToken, internalId, Map.of(
				"name", "Realm roles",
				"protocol", "openid-connect",
				"protocolMapper", "oidc-usermodel-realm-role-mapper",
				"config", Map.of(
						"claim.name", "realm_access.roles",
						"jsonType.label", "String",
						"multivalued", "true",
						"access.token.claim", "true",
						"id.token.claim", "false",
						"introspection.token.claim", "true")));
		return internalId;
	}

	private static void addProtocolMapper(
			String adminBase,
			String adminToken,
			String clientInternalId,
			Map<String, Object> mapper) throws IOException, InterruptedException {
		HttpResponse<String> response = sendJson(
				"POST",
				adminBase + "/clients/" + clientInternalId + "/protocol-mappers/models",
				adminToken,
				mapper);
		assertEquals(201, response.statusCode());
	}

	private static void createUser(
			String adminBase,
			String adminToken,
			String username,
			String password,
			String tenantId,
			String role) throws IOException, InterruptedException {
		HttpResponse<String> response = sendJson(
				"POST",
				adminBase + "/users",
				adminToken,
				Map.of(
						"username", username,
						"email", username + "@example.test",
						"firstName", "Test",
						"lastName", username,
						"enabled", true,
						"emailVerified", true,
						"attributes", tenantId == null
								? Map.of()
								: Map.of("tenant_id", List.of(tenantId)),
						"credentials", List.of(Map.of(
								"type", "password",
								"value", password,
								"temporary", false))));
		assertEquals(201, response.statusCode());
		if (role == null) {
			return;
		}
		String location = response.headers().firstValue("Location").orElseThrow();
		String userId = location.substring(location.lastIndexOf('/') + 1);
		HttpResponse<String> roleResponse = sendJson(
				"GET",
				adminBase + "/roles/" + role,
				adminToken,
				null);
		assertEquals(200, roleResponse.statusCode());
		Map<?, ?> roleBody = parseMap(roleResponse.body());
		assertEquals(204, sendJson(
				"POST",
				adminBase + "/users/" + userId + "/role-mappings/realm",
				adminToken,
				List.of(roleBody)).statusCode());
	}

	private static String token(String username, String password) {
		return token(username, password, CLIENT_ID, CLIENT_SECRET);
	}

	private static String token(String username, String password, String clientId, String clientSecret) {
		try {
			List<String> form = new ArrayList<>();
			form.add("grant_type=" + encode("password"));
			form.add("client_id=" + encode(clientId));
			if (!clientSecret.isBlank()) {
				form.add("client_secret=" + encode(clientSecret));
			}
			form.add("username=" + encode(username));
			form.add("password=" + encode(password));
			HttpRequest request = HttpRequest.newBuilder()
					.uri(URI.create("http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080)
							+ "/realms/" + REALM + "/protocol/openid-connect/token"))
					.header("Content-Type", MediaType.APPLICATION_FORM_URLENCODED_VALUE)
					.POST(HttpRequest.BodyPublishers.ofString(String.join("&", form)))
					.build();
			HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				throw new IllegalStateException(
						"Keycloak test token request failed with status " + response.statusCode() + ".");
			}
			Map<?, ?> tokenResponse = parseMap(response.body());
			Object accessToken = tokenResponse.get("access_token");
			if (!(accessToken instanceof String)) {
				throw new IllegalStateException(
						"Keycloak test token response did not contain an access token; error="
								+ tokenResponse.get("error"));
			}
			return (String) accessToken;
		} catch (IOException | InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Could not obtain Keycloak integration-test token.", exception);
		}
	}

	private static String adminToken() {
		try {
			String form = "grant_type=password&client_id=admin-cli&username=" + encode(ADMIN_USERNAME)
					+ "&password=" + encode(ADMIN_PASSWORD);
			HttpRequest request = HttpRequest.newBuilder()
					.uri(URI.create("http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080)
							+ "/realms/master/protocol/openid-connect/token"))
					.header("Content-Type", MediaType.APPLICATION_FORM_URLENCODED_VALUE)
					.POST(HttpRequest.BodyPublishers.ofString(form))
					.build();
			HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				throw new IllegalStateException(
						"Keycloak test administration token request failed with status " + response.statusCode()
								+ ".");
			}
			return (String) parseMap(response.body()).get("access_token");
		} catch (IOException | InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Could not obtain Keycloak administration token.", exception);
		}
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	private static HttpResponse<String> sendJson(String method, String url, String token, Object body)
			throws IOException, InterruptedException {
		HttpRequest.Builder builder = HttpRequest.newBuilder()
				.uri(URI.create(url))
				.header("Authorization", "Bearer " + token)
				.header("Content-Type", MediaType.APPLICATION_JSON_VALUE);
		if ("GET".equals(method)) {
			builder.GET();
		} else {
			builder.method(method, body == null
					? HttpRequest.BodyPublishers.noBody()
					: HttpRequest.BodyPublishers.ofString(OBJECT_MAPPER.writeValueAsString(body)));
		}
		return HTTP_CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString());
	}

	private static Map<?, ?> parseMap(String value) {
		try {
			return OBJECT_MAPPER.readValue(value, Map.class);
		} catch (IOException exception) {
			throw new IllegalStateException("Could not parse Keycloak response.", exception);
		}
	}

	private static Map<?, ?> tokenClaims(String token) {
		try {
			String payload = token.split("\\.")[1];
			return parseMap(new String(
					java.util.Base64.getUrlDecoder().decode(payload),
					StandardCharsets.UTF_8));
		} catch (RuntimeException exception) {
			throw new IllegalStateException("Could not inspect Keycloak test token claims.", exception);
		}
	}

	private Response request(HttpMethod method, String path, String token, Object body, Map<String, String> headers) {
		try {
			HttpRequest.Builder builder = HttpRequest.newBuilder()
					.uri(URI.create("http://localhost:" + port + path))
					.header("Content-Type", MediaType.APPLICATION_JSON_VALUE);
			if (token != null) {
				builder.header("Authorization", "Bearer " + token);
			}
			headers.forEach(builder::header);
			HttpRequest.BodyPublisher requestBody = body == null
					? HttpRequest.BodyPublishers.noBody()
					: HttpRequest.BodyPublishers.ofString(OBJECT_MAPPER.writeValueAsString(body));
			HttpResponse<String> response =
					HTTP_CLIENT.send(builder.method(method.name(), requestBody).build(), HttpResponse.BodyHandlers.ofString());
			@SuppressWarnings("unchecked")
			Map<String, Object> responseBody = response.body().isBlank()
					? Map.of()
					: OBJECT_MAPPER.readValue(response.body(), Map.class);
			return new Response(HttpStatus.valueOf(response.statusCode()), response.headers(), responseBody);
		} catch (IOException | InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Could not call the running inventory-kardex service.", exception);
		}
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> items(Response response) {
		return (List<Map<String, Object>>) response.body().get("items");
	}

	private int outboxCount(UUID tenantId) {
		return jdbcTemplate.queryForObject(
				"SELECT count(*) FROM inventory_outbox WHERE tenant_id = ?", Integer.class, tenantId);
	}

	private BigDecimal onHand(UUID tenantId, UUID productId) {
		return jdbcTemplate.queryForObject(
				"SELECT on_hand FROM inventory_balance WHERE tenant_id = ? AND product_id = ?",
				BigDecimal.class, tenantId, productId);
	}

	private void awaitProcessed(String eventId) throws InterruptedException {
		long deadline = System.currentTimeMillis() + 30_000;
		while (System.currentTimeMillis() < deadline) {
			if (jdbcTemplate.queryForObject("SELECT count(*) FROM processed_event WHERE event_id = ?::uuid",
					Integer.class, eventId) == 1) {
				// Give a redelivery the chance to run; it must change nothing.
				Thread.sleep(1_000);
				return;
			}
			Thread.sleep(200);
		}
		throw new AssertionError("The event was not applied.");
	}

	private static KafkaProducer<String, String> producer() {
		return new KafkaProducer<>(Map.of(
				ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
				ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
				ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
	}

	private static List<ConsumerRecord<String, String>> readTopic(String topic, int expected) {
		List<ConsumerRecord<String, String>> records = new ArrayList<>();
		try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
				ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
				ConsumerConfig.GROUP_ID_CONFIG, "inventory-it-" + UUID.randomUUID(),
				ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
				ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
				ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
			consumer.subscribe(List.of(topic));
			long deadline = System.currentTimeMillis() + 30_000;
			while (records.size() < expected && System.currentTimeMillis() < deadline) {
				consumer.poll(java.time.Duration.ofMillis(500)).forEach(records::add);
			}
		}
		assertEquals(expected, records.size(), "records on " + topic);
		return records;
	}

	/** Reads a topic from the start until at least the given number of records arrived. */
	private static List<ConsumerRecord<String, String>> readTopicUntil(String topic, int atLeast) {
		List<ConsumerRecord<String, String>> records = new ArrayList<>();
		try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
				ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
				ConsumerConfig.GROUP_ID_CONFIG, "inventory-it-" + UUID.randomUUID(),
				ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
				ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
				ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
			consumer.subscribe(List.of(topic));
			long deadline = System.currentTimeMillis() + 30_000;
			while (records.size() < atLeast && System.currentTimeMillis() < deadline) {
				consumer.poll(java.time.Duration.ofMillis(500)).forEach(records::add);
			}
		}
		assertTrue(records.size() >= atLeast, "records on " + topic + ": " + records.size());
		return records;
	}

	private int movementCount() {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM inventory_movement", Integer.class);
	}

	private List<ApiCall> allRoutes() {
		return List.of(
				new ApiCall(HttpMethod.POST, RECEIPTS, Map.of("items", List.of(
						Map.of("productId", RICE.toString(), "quantity", 1, "unitCostCents", 1)))),
				new ApiCall(HttpMethod.GET, KARDEX + "?productId=" + RICE, null),
				new ApiCall(HttpMethod.GET, BALANCES, null));
	}

	private static void assertErrorShape(Map<String, Object> body) {
		assertNotNull(body);
		assertTrue(body.keySet().containsAll(List.of("code", "message", "details", "correlationId", "timestamp")));
		assertTrue(body.get("details") instanceof List<?>);
	}

	private record ApiCall(HttpMethod method, String path, Object body) {
	}

	private record Response(HttpStatus status, java.net.http.HttpHeaders headers, Map<String, Object> body) {

		String header(String name) {
			return headers.firstValue(name).orElse(null);
		}
	}

	@Test
	void swaggerUiPublishesTheContractWithoutAToken() throws Exception {
		java.net.http.HttpResponse<String> ui = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/swagger-ui/index.html"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, ui.statusCode());
		java.net.http.HttpResponse<String> contract = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/openapi/inventory-kardex.yaml"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, contract.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(contract.body().startsWith("openapi: 3"));
		java.net.http.HttpResponse<String> config = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/v3/api-docs/swagger-config"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, config.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(config.body().contains("/openapi/inventory-kardex.yaml"));
	}

}
