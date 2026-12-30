package com.vengaveci.promotions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer.OrderAnnotation;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.MountableFile;

import com.fasterxml.jackson.databind.ObjectMapper;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

/**
 * Flow B end to end with real Keycloak, DynamoDB Local, and Kafka: StockRiskDetected.v1 becomes a proposal in the
 * event's tenant, only that tenant's OWNER can see and decide it, and approval and publication reach Kafka through
 * the outbox. The tenant always comes from the token (AR-02, NFR-05).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(OrderAnnotation.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PromotionsIntegrationTests {

	private static final String KEYCLOAK_VERSION = "24.0.5";
	private static final String ADMIN_USERNAME = "test-admin";
	private static final String ADMIN_PASSWORD = "test-admin-password";
	private static final String CLIENT_ID = "promotion-rules-integration-tests";
	private static final String CLIENT_SECRET = UUID.randomUUID().toString();
	private static final String WRONG_AUDIENCE_CLIENT_ID = "promotion-rules-wrong-audience-tests";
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
	private static final UUID STORE_A = UUID.randomUUID();
	private static final UUID LOT_A = UUID.randomUUID();
	private static final UUID LOT_B = UUID.randomUUID();
	private static final UUID MILK = UUID.randomUUID();
	private static final String TABLE = "promotion-rules-test";
	private static final String RISK_TOPIC = "stock.risk-detected.v1";
	private static final String REALM = "vengaveci";
	private static final Path REALM_EXPORT = Path.of("..", "..", "infra", "keycloak", "realm-export.json")
			.toAbsolutePath()
			.normalize();

	private static final GenericContainer<?> DYNAMODB = new GenericContainer<>("amazon/dynamodb-local:2.5.4")
			.withCommand("-jar", "DynamoDBLocal.jar", "-inMemory", "-sharedDb")
			.withExposedPorts(8000);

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

	@LocalServerPort
	private int port;

	@Autowired
	private DynamoDbClient dynamoDb;

	@AfterAll
	static void stopContainers() {
		if (KEYCLOAK.isRunning()) {
			KEYCLOAK.stop();
		}
		if (DYNAMODB.isRunning()) {
			DYNAMODB.stop();
		}
		if (KAFKA.isRunning()) {
			KAFKA.stop();
		}
	}

	@DynamicPropertySource
	static void configureProperties(DynamicPropertyRegistry registry) {
		DYNAMODB.start();
		KAFKA.start();
		KEYCLOAK.start();
		issuerUri = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080) + "/realms/" + REALM;

		registry.add("DYNAMODB_ENDPOINT",
				() -> "http://" + DYNAMODB.getHost() + ":" + DYNAMODB.getMappedPort(8000));
		registry.add("PROMOTIONS_CREATE_TABLE", () -> true);
		registry.add("PROMOTIONS_TABLE_NAME", () -> TABLE);
		registry.add("KAFKA_BOOTSTRAP_SERVERS", KAFKA::getBootstrapServers);
		registry.add("PROMOTIONS_OUTBOX_RELAY_INTERVAL", () -> "200ms");
		registry.add("promotions.events.retry.max-elapsed", () -> "1s");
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
		forbiddenTokens = Map.of(
				"CASHIER", token(CASHIER_USERNAME, CASHIER_PASSWORD),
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

	private static final String PROMOTIONS = "/api/v1/promotions";

	/** A StockRiskDetected.v1 envelope as Inventory writes it (AM-74). */
	private static String riskEvent(UUID eventId, UUID tenant, UUID lot, String quantityAtRisk, long unitCostCents) {
		LocalDate tomorrow = LocalDate.now(java.time.ZoneId.of("America/Guayaquil")).plusDays(1);
		return """
				{"eventId":"%s","eventType":"StockRiskDetected.v1","schemaVersion":1,"occurredAt":"%s",
				 "tenantId":"%s","aggregateType":"InventoryLot","aggregateId":"%s","correlationId":"corr-risk",
				 "causationId":null,"producer":"inventory-kardex",
				 "payload":{"productId":"%s","lotId":"%s","expiresOn":"%s","daysToExpiry":2,"quantityInLot":"10.000",
				  "quantityAtRisk":"%s","averageDailySales":"1.143","unitCostCents":%d,"detectedOn":"%s"}}
				""".formatted(eventId, java.time.Instant.now(), tenant, lot, MILK, lot, tomorrow, quantityAtRisk,
				unitCostCents, tomorrow.minusDays(1));
	}

	private static void send(String key, String value) {
		Map<String, Object> config = Map.of(
				ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
				ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
				ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
		try (KafkaProducer<String, String> producer = new KafkaProducer<>(config)) {
			producer.send(new ProducerRecord<>(RISK_TOPIC, key, value)).get();
		} catch (Exception exception) {
			throw new IllegalStateException("Could not publish the test event.", exception);
		}
	}

	private List<Map<String, Object>> awaitPromotions(String token, int expected) {
		long deadline = System.currentTimeMillis() + 30_000;
		List<Map<String, Object>> found = List.of();
		while (System.currentTimeMillis() < deadline) {
			found = items(request(HttpMethod.GET, PROMOTIONS, token, null, Map.of()));
			if (found.size() >= expected) {
				return found;
			}
			sleep(250);
		}
		throw new AssertionError("Expected " + expected + " promotions, found " + found.size());
	}

	private static String promotionId(List<Map<String, Object>> promotions) {
		return (String) promotions.get(0).get("promotionId");
	}

	@Test
	@Order(1)
	void aStockRiskEventBecomesOneProposalInItsOwnTenant() {
		assertTrue(java.nio.file.Files.isRegularFile(REALM_EXPORT), "The realm export must exist.");
		UUID eventA = UUID.randomUUID();
		send(TENANT_A.toString(), riskEvent(eventA, TENANT_A, LOT_A, "7.714", 90));
		send(TENANT_B.toString(), riskEvent(UUID.randomUUID(), TENANT_B, LOT_B, "4.000", 100));
		// A redelivery, and a second signal for the same lot the next day, add nothing.
		send(TENANT_A.toString(), riskEvent(eventA, TENANT_A, LOT_A, "7.714", 90));
		send(TENANT_A.toString(), riskEvent(UUID.randomUUID(), TENANT_A, LOT_A, "6.000", 90));
		send(TENANT_A.toString(), "{\"eventType\":\"StockRiskDetected.v1\",\"schemaVersion\":1}");

		List<Map<String, Object>> ofA = awaitPromotions(ownerAToken, 1);
		readTopic(RISK_TOPIC + ".dlq", 1);
		sleep(1_000);
		ofA = items(request(HttpMethod.GET, PROMOTIONS, ownerAToken, null, Map.of()));
		assertEquals(1, ofA.size());
		Map<String, Object> promotion = ofA.get(0);
		assertEquals(TENANT_A.toString(), promotion.get("tenantId"));
		assertEquals("PROPOSED", promotion.get("status"));
		assertEquals(LOT_A.toString(), promotion.get("lotId"));
		assertEquals(694, promotion.get("costCents"));
		assertEquals(764, promotion.get("minimumPriceCents"));
		assertEquals(765, promotion.get("suggestedPriceCents"));
		assertTrue(itemsWithPrefix(TENANT_A, "OUTBOX#").isEmpty(), "A proposal publishes nothing (BR-03).");

		List<Map<String, Object>> ofB = awaitPromotions(ownerBToken, 1);
		assertEquals(1, ofB.size());
		assertEquals(LOT_B.toString(), ofB.get(0).get("lotId"));
		assertEquals(HttpStatus.NOT_FOUND,
				request(HttpMethod.GET, PROMOTIONS + "/" + promotionId(ofA), ownerBToken, null, Map.of()).status());
	}

	@Test
	@Order(2)
	void anotherTenantsOwnerCannotDecideAndTheBodyCannotSelectTheTenant() {
		String idOfA = promotionId(items(request(HttpMethod.GET, PROMOTIONS, ownerAToken, null, Map.of())));
		Map<String, Object> approval = Map.of("storeId", STORE_A.toString(), "tenantId", TENANT_A.toString());
		Response foreign = request(HttpMethod.POST, PROMOTIONS + "/" + idOfA + "/approval", ownerBToken, approval,
				Map.of());
		assertEquals(HttpStatus.NOT_FOUND, foreign.status());
		assertErrorShape(foreign.body());
		assertEquals(HttpStatus.NOT_FOUND, request(HttpMethod.POST, PROMOTIONS + "/" + idOfA + "/publication",
				ownerBToken, null, Map.of()).status());
		assertEquals(HttpStatus.NOT_FOUND, request(HttpMethod.POST, PROMOTIONS + "/" + idOfA + "/rejection",
				ownerBToken, Map.of("reason", "no"), Map.of()).status());
		assertEquals("PROPOSED", request(HttpMethod.GET, PROMOTIONS + "/" + idOfA, ownerAToken, null, Map.of())
				.body().get("status"));
	}

	@Test
	@Order(3)
	void ownerApprovesWithinTheMinimumAndPublishesAndBothEventsReachKafka() {
		String id = promotionId(items(request(HttpMethod.GET, PROMOTIONS, ownerAToken, null, Map.of())));
		String approvalPath = PROMOTIONS + "/" + id + "/approval";

		Response below = request(HttpMethod.POST, approvalPath, ownerAToken,
				Map.of("storeId", STORE_A.toString(), "priceCents", 700), Map.of());
		assertEquals(422, below.status().value());
		assertEquals("BELOW_MINIMUM_PRICE", below.body().get("code"));
		assertEquals(List.of("priceCents"), below.body().get("details"));

		Response approved = request(HttpMethod.POST, approvalPath, ownerAToken,
				Map.of("storeId", STORE_A.toString(), "title", "Leche de rescate"), Map.of("X-Correlation-Id", "corr-ok"));
		assertEquals(HttpStatus.OK, approved.status(), String.valueOf(approved.body()));
		assertEquals("APPROVED", approved.body().get("status"));
		assertEquals(765, approved.body().get("priceCents"));
		assertEquals(STORE_A.toString(), approved.body().get("storeId"));

		Response again = request(HttpMethod.POST, approvalPath, ownerAToken, Map.of("storeId", STORE_A.toString()),
				Map.of());
		assertEquals(HttpStatus.CONFLICT, again.status());
		assertEquals("INVALID_PROMOTION_STATE", again.body().get("code"));

		Response published = request(HttpMethod.POST, PROMOTIONS + "/" + id + "/publication", ownerAToken, null,
				Map.of());
		assertEquals(HttpStatus.OK, published.status());
		assertEquals("PUBLISHED", published.body().get("status"));
		assertEquals(1, items(request(HttpMethod.GET, PROMOTIONS + "?status=PUBLISHED", ownerAToken, null, Map.of()))
				.size());

		ConsumerRecord<String, String> approvedRecord = readTopic("promotion.approved.v1", 1).get(0);
		assertEquals(TENANT_A.toString(), approvedRecord.key());
		Map<?, ?> approvedEvent = parseMap(approvedRecord.value());
		assertEquals("PromotionApproved.v1", approvedEvent.get("eventType"));
		assertEquals("corr-ok", approvedEvent.get("correlationId"));
		assertEquals(id, approvedEvent.get("aggregateId"));

		ConsumerRecord<String, String> publishedRecord = readTopic("promotion.published.v1", 1).get(0);
		assertEquals(TENANT_A.toString(), publishedRecord.key());
		Map<?, ?> payload = (Map<?, ?>) parseMap(publishedRecord.value()).get("payload");
		assertEquals(id, payload.get("promotionId"));
		assertEquals(STORE_A.toString(), payload.get("storeId"));
		assertEquals("Leche de rescate", payload.get("title"));
		assertEquals(765, payload.get("priceCents"));
		assertEquals(true, payload.get("pickupOnly"));
		awaitPublished(TENANT_A, 2);
	}

	@Test
	@Order(4)
	void ownerRejectsAProposalAndNothingIsEmitted() {
		String id = promotionId(items(request(HttpMethod.GET, PROMOTIONS, ownerBToken, null, Map.of())));
		Response rejected = request(HttpMethod.POST, PROMOTIONS + "/" + id + "/rejection", ownerBToken,
				Map.of("reason", "Ya lo vendí"), Map.of());
		assertEquals(HttpStatus.OK, rejected.status());
		assertEquals("REJECTED", rejected.body().get("status"));
		assertEquals("Ya lo vendí", rejected.body().get("rejectionReason"));
		assertTrue(itemsWithPrefix(TENANT_B, "OUTBOX#").isEmpty());
		assertEquals(HttpStatus.CONFLICT, request(HttpMethod.POST, PROMOTIONS + "/" + id + "/publication",
				ownerBToken, null, Map.of()).status());
	}

	@Test
	@Order(5)
	void otherRolesMissingTenantAndWrongAudienceAreRejected() {
		String id = promotionId(items(request(HttpMethod.GET, PROMOTIONS, ownerAToken, null, Map.of())));
		List<ApiCall> calls = List.of(
				new ApiCall(HttpMethod.GET, PROMOTIONS, null),
				new ApiCall(HttpMethod.GET, PROMOTIONS + "/" + id, null),
				new ApiCall(HttpMethod.POST, PROMOTIONS + "/" + id + "/approval", Map.of("storeId", STORE_A.toString())),
				new ApiCall(HttpMethod.POST, PROMOTIONS + "/" + id + "/rejection", Map.of("reason", "no")),
				new ApiCall(HttpMethod.POST, PROMOTIONS + "/" + id + "/publication", null));
		forbiddenTokens.forEach((role, token) -> {
			for (ApiCall call : calls) {
				assertEquals(HttpStatus.FORBIDDEN, request(call.method(), call.path(), token, call.body(), Map.of())
						.status(), role + ": " + call.path());
			}
		});
		for (ApiCall call : calls) {
			assertEquals(HttpStatus.FORBIDDEN,
					request(call.method(), call.path(), noTenantToken, call.body(), Map.of()).status());
			assertEquals(HttpStatus.UNAUTHORIZED,
					request(call.method(), call.path(), malformedTenantToken, call.body(), Map.of()).status());
			Response anonymous = request(call.method(), call.path(), null, call.body(), Map.of());
			assertEquals(HttpStatus.UNAUTHORIZED, anonymous.status());
			assertErrorShape(anonymous.body());
		}
		assertEquals(HttpStatus.UNAUTHORIZED,
				request(HttpMethod.GET, PROMOTIONS, wrongAudienceToken, null, Map.of()).status());
		assertEquals("PUBLISHED", request(HttpMethod.GET, PROMOTIONS + "/" + id, ownerAToken, null, Map.of())
				.body().get("status"));
	}

	@Test
	@Order(6)
	@ExtendWith(OutputCaptureExtension.class)
	void serviceDoesNotLogBearerTokensOrClientSecret(CapturedOutput output) {
		request(HttpMethod.GET, PROMOTIONS, ownerAToken, null, Map.of());
		assertFalse(output.getAll().contains(ownerAToken));
		assertFalse(output.getAll().contains(CLIENT_SECRET));
	}

	@Test
	@Order(7)
	void readinessRequiresThePromotionsTableAndLivenessRemainsHealthy() {
		assertEquals(HttpStatus.OK,
				request(HttpMethod.GET, "/actuator/health/readiness", null, null, Map.of()).status());
		DYNAMODB.stop();
		assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
				request(HttpMethod.GET, "/actuator/health/readiness", null, null, Map.of()).status());
		assertEquals(HttpStatus.OK,
				request(HttpMethod.GET, "/actuator/health/liveness", null, null, Map.of()).status());
	}

	@Test
	void swaggerUiPublishesTheContractWithoutAToken() throws Exception {
		java.net.http.HttpResponse<String> ui = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/swagger-ui/index.html"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, ui.statusCode());
		java.net.http.HttpResponse<String> contract = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/openapi/promotion-rules.yaml"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, contract.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(contract.body().startsWith("openapi: 3"));
		java.net.http.HttpResponse<String> config = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/v3/api-docs/swagger-config"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, config.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(config.body().contains("/openapi/promotion-rules.yaml"));
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
		}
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
			throw new IllegalStateException("Could not call the running promotion-rules service.", exception);
		}
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> items(Response response) {
		return (List<Map<String, Object>>) response.body().get("items");
	}

	private List<Map<String, AttributeValue>> itemsWithPrefix(UUID tenantId, String prefix) {
		return dynamoDb.query(request -> request
				.tableName(TABLE)
				.keyConditionExpression("PK = :pk AND begins_with(SK, :prefix)")
				.expressionAttributeValues(Map.of(
						":pk", AttributeValue.fromS("TENANT#" + tenantId),
						":prefix", AttributeValue.fromS(prefix)))
				.consistentRead(true))
				.items();
	}

	private static List<ConsumerRecord<String, String>> readTopic(String topic, int expected) {
		Map<String, Object> config = Map.of(
				ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
				ConsumerConfig.GROUP_ID_CONFIG, "promotions-it-" + UUID.randomUUID(),
				ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
				ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
				ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
		List<ConsumerRecord<String, String>> records = new ArrayList<>();
		try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config)) {
			consumer.subscribe(List.of(topic));
			long deadline = System.currentTimeMillis() + 30_000;
			while (records.size() < expected && System.currentTimeMillis() < deadline) {
				consumer.poll(java.time.Duration.ofMillis(500)).forEach(records::add);
			}
		}
		assertEquals(expected, records.size(), "records on " + topic);
		return records;
	}

	private void awaitPublished(UUID tenantId, int expected) {
		long deadline = System.currentTimeMillis() + 15_000;
		while (System.currentTimeMillis() < deadline) {
			long published = itemsWithPrefix(tenantId, "OUTBOX#").stream()
					.filter(item -> "PUBLISHED".equals(item.get("publishStatus").s()))
					.count();
			if (published >= expected) {
				return;
			}
			try {
				Thread.sleep(200);
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				return;
			}
		}
		throw new AssertionError("The outbox items were not marked published.");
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
}
