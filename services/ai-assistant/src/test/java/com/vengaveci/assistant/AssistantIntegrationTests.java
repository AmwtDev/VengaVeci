package com.vengaveci.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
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
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.MountableFile;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Sprint 6 end to end with real Keycloak, MongoDB, RabbitMQ and Kafka: a spoilage risk becomes one queued job, one
 * recommendation and one owner notification; the owner sees and dismisses only their tenant's recommendations
 * (AR-02, NFR-05); an approved promotion marks the lot's recommendation accepted; bad input ends in dead letters.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(OrderAnnotation.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AssistantIntegrationTests {

	private static final String KEYCLOAK_VERSION = "24.0.5";
	private static final String ADMIN_USERNAME = "test-admin";
	private static final String ADMIN_PASSWORD = "test-admin-password";
	private static final String CLIENT_ID = "assistant-integration-tests";
	private static final String CLIENT_SECRET = UUID.randomUUID().toString();
	private static final String WRONG_AUDIENCE_CLIENT_ID = "assistant-wrong-audience-tests";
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
	private static final UUID PRODUCT = UUID.randomUUID();
	private static final UUID LOT_1 = UUID.randomUUID();
	private static final UUID LOT_2 = UUID.randomUUID();
	/** Two days ahead in Guayaquil, so the recommendation is valid for the default 24 hours. */
	private static final LocalDate EXPIRES = LocalDate.now(ZoneId.of("America/Guayaquil")).plusDays(2);
	private static final String REALM = "vengaveci";
	private static final Path REALM_EXPORT = Path.of("..", "..", "infra", "keycloak", "realm-export.json")
			.toAbsolutePath()
			.normalize();

	private static final MongoDBContainer MONGO = new MongoDBContainer("mongo:7.0");
	private static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-management-alpine");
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
	private static String cashierToken;
	private static String customerToken;
	private static String adminSaasToken;
	private static String noRoleToken;
	private static String wrongAudienceToken;
	private static String noTenantToken;
	private static String malformedTenantToken;
	private static UUID firstRecommendation;

	@LocalServerPort
	private int port;

	@Autowired
	private MongoTemplate mongo;

	@Autowired
	private RabbitTemplate rabbit;

	@AfterAll
	static void stopContainers() {
		for (GenericContainer<?> container : List.of(KEYCLOAK, KAFKA, RABBIT, MONGO)) {
			if (container.isRunning()) {
				container.stop();
			}
		}
	}

	@DynamicPropertySource
	static void configureProperties(DynamicPropertyRegistry registry) {
		MONGO.start();
		RABBIT.start();
		KAFKA.start();
		KEYCLOAK.start();
		issuerUri = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080) + "/realms/" + REALM;

		registry.add("MONGODB_URI", () -> MONGO.getReplicaSetUrl("assistant"));
		registry.add("RABBITMQ_ADDRESSES", () -> RABBIT.getHost() + ":" + RABBIT.getAmqpPort());
		registry.add("RABBITMQ_USERNAME", RABBIT::getAdminUsername);
		registry.add("RABBITMQ_PASSWORD", RABBIT::getAdminPassword);
		registry.add("KAFKA_BOOTSTRAP_SERVERS", KAFKA::getBootstrapServers);
		registry.add("assistant.events.retry.max-elapsed", () -> "1s");
		registry.add("assistant.worker.backoff", () -> "50ms");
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
		customerToken = token(CUSTOMER_USERNAME, CUSTOMER_PASSWORD);
		adminSaasToken = token(ADMIN_SAAS_USERNAME, ADMIN_SAAS_PASSWORD);
		noRoleToken = token(NO_ROLE_USERNAME, NO_ROLE_PASSWORD);
		noTenantToken = token(NO_TENANT_USERNAME, NO_TENANT_PASSWORD);
		malformedTenantToken = token(MALFORMED_TENANT_USERNAME, MALFORMED_TENANT_PASSWORD);
		wrongAudienceToken = token(
				OWNER_A_USERNAME,
				OWNER_A_PASSWORD,
				WRONG_AUDIENCE_CLIENT_ID,
				WRONG_AUDIENCE_CLIENT_SECRET);
	}

	private static String riskEvent(UUID eventId, UUID tenant, UUID lot) {
		return """
				{"eventId":"%s","eventType":"StockRiskDetected.v1","schemaVersion":1,"occurredAt":"%s",
				 "tenantId":"%s","aggregateType":"InventoryLot","aggregateId":"%s","correlationId":"corr-it",
				 "causationId":null,"producer":"inventory-kardex",
				 "payload":{"productId":"%s","lotId":"%s","expiresOn":"%s","daysToExpiry":2,
				  "quantityInLot":"6.000","quantityAtRisk":"4.000","averageDailySales":"0.500","unitCostCents":125,
				  "detectedOn":"%s"}}
				""".formatted(eventId, Instant.now(), tenant, lot, PRODUCT, lot, EXPIRES, EXPIRES.minusDays(2));
	}

	private static String approvedEvent(UUID tenant, UUID lot, UUID promotion, long price) {
		return """
				{"eventId":"%s","eventType":"PromotionApproved.v1","schemaVersion":1,"occurredAt":"%s",
				 "tenantId":"%s","aggregateType":"Promotion","aggregateId":"%s","correlationId":"corr-it",
				 "causationId":null,"producer":"promotion-rules",
				 "payload":{"promotionId":"%s","lotId":"%s","priceCents":%d,"approvedAt":"%s"}}
				""".formatted(UUID.randomUUID(), Instant.now(), tenant, promotion, promotion, lot, price,
				Instant.now());
	}

	private static void send(String topic, UUID tenant, String value) {
		Map<String, Object> config = Map.of(
				ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
				ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
				ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
		try (KafkaProducer<String, String> producer = new KafkaProducer<>(config)) {
			producer.send(new ProducerRecord<>(topic, tenant.toString(), value)).get();
		} catch (Exception exception) {
			throw new IllegalStateException("Could not publish the test event.", exception);
		}
	}

	private long stored() {
		return mongo.getCollection("recommendations").countDocuments();
	}

	private void awaitStored(long expected) {
		long deadline = System.currentTimeMillis() + 30_000;
		while (System.currentTimeMillis() < deadline && stored() < expected) {
			sleep(250);
		}
		assertEquals(expected, stored());
	}

	private Map<?, ?> nextNotification() throws IOException {
		Message message = rabbit.receive("owner.notify", 15_000);
		assertNotNull(message, "An owner notification is queued.");
		return OBJECT_MAPPER.readValue(message.getBody(), Map.class);
	}

	private Response list(String token, String query) {
		return request(HttpMethod.GET, "/api/v1/recommendations" + query, token, null, Map.of());
	}

	@Test
	@Order(1)
	void aRiskBecomesOneRecommendationAndOneNotification() throws IOException {
		assertTrue(java.nio.file.Files.isRegularFile(REALM_EXPORT), "The realm export must exist.");
		UUID eventId = UUID.randomUUID();
		send("stock.risk-detected.v1", TENANT_A, riskEvent(eventId, TENANT_A, LOT_1));
		send("stock.risk-detected.v1", TENANT_A, riskEvent(eventId, TENANT_A, LOT_1));
		send("stock.risk-detected.v1", TENANT_A, "{\"eventType\":\"StockRiskDetected.v1\",\"schemaVersion\":1}");

		awaitStored(1);
		Map<?, ?> notification = nextNotification();
		assertEquals("RECOMMENDATION_READY", notification.get("type"));
		assertEquals(TENANT_A.toString(), notification.get("tenantId"));
		assertEquals(550, notification.get("suggestedPriceCents"));
		readTopic("stock.risk-detected.v1.dlq", 1);
		sleep(1_000);
		assertEquals(1, stored(), "A redelivered event adds nothing.");
		assertNull(rabbit.receive("owner.notify", 500), "The owner is notified once.");
	}

	@Test
	@Order(2)
	void anUnreadableJobEndsInTheDeadLetterQueue() {
		rabbit.convertAndSend("vengaveci.commands", "recommendation.generate", "not a job");
		Message dead = rabbit.receive("recommendation.generate.dlq", 15_000);
		assertNotNull(dead);
		assertEquals(1, stored());
	}

	@Test
	@Order(3)
	void anOwnerSeesOnlyTheirTenantsRecommendations() {
		Response a = list(ownerAToken, "");
		assertEquals(HttpStatus.OK, a.status(), String.valueOf(a.body()));
		assertEquals(1, items(a).size());
		Map<String, Object> item = items(a).get(0);
		firstRecommendation = UUID.fromString((String) item.get("recommendationId"));
		assertEquals(LOT_1.toString(), item.get("lotId"));
		assertEquals("PENDING_REVIEW", item.get("status"));
		assertEquals("RULES", item.get("source"));
		assertEquals(500, item.get("costCents"));
		assertEquals(550, item.get("minimumPriceCents"));
		assertEquals(550, item.get("suggestedPriceCents"));
		assertEquals("rescue-basket.v1", item.get("promptVersion"));
		assertFalse(item.containsKey("tenantId"));
		assertNull(a.body().get("nextCursor"));
		assertEquals(1, items(list(ownerAToken, "?status=PENDING_REVIEW")).size());
		assertEquals(0, items(list(ownerAToken, "?status=DISMISSED")).size());

		assertEquals(0, items(list(ownerBToken, "?tenantId=" + TENANT_A)).size());
		assertEquals(HttpStatus.NOT_FOUND, request(HttpMethod.GET, "/api/v1/recommendations/" + firstRecommendation,
				ownerBToken, null, Map.of()).status());
		assertEquals(HttpStatus.NOT_FOUND, request(HttpMethod.POST, "/api/v1/recommendations/" + firstRecommendation
				+ "/dismissal", ownerBToken, null, Map.of()).status());
		assertEquals(HttpStatus.BAD_REQUEST, list(ownerAToken, "?cursor=abc").status());
		assertEquals(HttpStatus.BAD_REQUEST, list(ownerAToken, "?status=open").status());
	}

	@Test
	@Order(4)
	void theOwnerDismissesARecommendationOnce() {
		Response dismissed = request(HttpMethod.POST, "/api/v1/recommendations/" + firstRecommendation + "/dismissal",
				ownerAToken, null, Map.of());
		assertEquals(HttpStatus.OK, dismissed.status(), String.valueOf(dismissed.body()));
		assertEquals("DISMISSED", dismissed.body().get("status"));
		assertNotNull(dismissed.body().get("decidedAt"));
		Response again = request(HttpMethod.POST, "/api/v1/recommendations/" + firstRecommendation + "/dismissal",
				ownerAToken, null, Map.of());
		assertEquals(HttpStatus.CONFLICT, again.status());
		assertEquals("RECOMMENDATION_NOT_PENDING", again.body().get("code"));
		assertErrorShape(again.body());
	}

	@Test
	@Order(5)
	void anApprovedPromotionAcceptsTheLotsRecommendation() throws IOException {
		send("stock.risk-detected.v1", TENANT_A, riskEvent(UUID.randomUUID(), TENANT_A, LOT_2));
		awaitStored(2);
		nextNotification();
		UUID promotion = UUID.randomUUID();
		send("promotion.approved.v1", TENANT_B, approvedEvent(TENANT_B, LOT_2, promotion, 600));
		send("promotion.approved.v1", TENANT_A, approvedEvent(TENANT_A, LOT_2, promotion, 600));

		long deadline = System.currentTimeMillis() + 30_000;
		List<Map<String, Object>> accepted = List.of();
		while (System.currentTimeMillis() < deadline && accepted.isEmpty()) {
			accepted = items(list(ownerAToken, "?status=ACCEPTED"));
			sleep(250);
		}
		assertEquals(1, accepted.size());
		assertEquals(LOT_2.toString(), accepted.get(0).get("lotId"));
		assertEquals(promotion.toString(), accepted.get(0).get("acceptedPromotionId"));
		assertEquals(600, accepted.get(0).get("acceptedPriceCents"));

		Response firstPage = list(ownerAToken, "?limit=1");
		assertEquals(1, items(firstPage).size());
		assertNotNull(firstPage.body().get("nextCursor"));
		Response rest = list(ownerAToken, "?limit=1&cursor=" + firstPage.body().get("nextCursor"));
		assertEquals(1, items(rest).size());
		assertFalse(items(rest).get(0).get("recommendationId").equals(items(firstPage).get(0).get("recommendationId")));
	}

	@Test
	@Order(6)
	void otherRolesMissingTenantAndWrongAudienceAreRejected() {
		for (String token : List.of(cashierToken, customerToken, adminSaasToken, noRoleToken, noTenantToken)) {
			assertEquals(HttpStatus.FORBIDDEN, list(token, "").status());
			assertEquals(HttpStatus.FORBIDDEN, request(HttpMethod.POST, "/api/v1/recommendations/"
					+ firstRecommendation + "/dismissal", token, null, Map.of()).status());
		}
		assertEquals(HttpStatus.UNAUTHORIZED, list(malformedTenantToken, "").status());
		assertEquals(HttpStatus.UNAUTHORIZED, list(wrongAudienceToken, "").status());
		Response anonymous = list(null, "");
		assertEquals(HttpStatus.UNAUTHORIZED, anonymous.status());
		assertErrorShape(anonymous.body());
	}

	@Test
	@Order(7)
	@ExtendWith(OutputCaptureExtension.class)
	void serviceDoesNotLogBearerTokensOrClientSecret(CapturedOutput output) {
		list(ownerAToken, "");
		assertFalse(output.getAll().contains(ownerAToken));
		assertFalse(output.getAll().contains(CLIENT_SECRET));
	}

	@Test
	@Order(8)
	void readinessIsUpWithMongoAndRabbit() {
		Response readiness = request(HttpMethod.GET, "/actuator/health/readiness", null, null, Map.of());
		assertEquals(HttpStatus.OK, readiness.status(), String.valueOf(readiness.body()));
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
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/openapi/ai-assistant.yaml"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, contract.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(contract.body().startsWith("openapi: 3"));
		java.net.http.HttpResponse<String> config = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/v3/api-docs/swagger-config"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, config.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(config.body().contains("/openapi/ai-assistant.yaml"));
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
			throw new IllegalStateException("Could not call the running ai-assistant service.", exception);
		}
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> items(Response response) {
		return (List<Map<String, Object>>) response.body().get("items");
	}

	private static List<ConsumerRecord<String, String>> readTopic(String topic, int expected) {
		Map<String, Object> config = Map.of(
				ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
				ConsumerConfig.GROUP_ID_CONFIG, "assistant-it-" + UUID.randomUUID(),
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

	private static void assertErrorShape(Map<String, Object> body) {
		assertNotNull(body);
		assertTrue(body.keySet().containsAll(List.of("code", "message", "details", "correlationId", "timestamp")));
		assertTrue(body.get("details") instanceof List<?>);
	}


	private record Response(HttpStatus status, java.net.http.HttpHeaders headers, Map<String, Object> body) {

		String header(String name) {
			return headers.firstValue(name).orElse(null);
		}
	}
}
