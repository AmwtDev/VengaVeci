package com.vengaveci.storefront;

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
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.MountableFile;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Sprint 7 end to end with real Keycloak, PostgreSQL, and Kafka: PromotionPublished.v1 fills the public storefront,
 * a customer orders baskets of one store, and staff of that store's tenant move the order. Another customer and
 * another tenant's staff cannot see or move it (AR-02, NFR-05).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(OrderAnnotation.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StorefrontIntegrationTests {

	private static final String KEYCLOAK_VERSION = "24.0.5";
	private static final String ADMIN_USERNAME = "test-admin";
	private static final String ADMIN_PASSWORD = "test-admin-password";
	private static final String CLIENT_ID = "storefront-integration-tests";
	private static final String CLIENT_SECRET = UUID.randomUUID().toString();
	private static final String WRONG_AUDIENCE_CLIENT_ID = "storefront-wrong-audience-tests";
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
	private static final String CUSTOMER_2_USERNAME = "customer-2";
	private static final String CUSTOMER_2_PASSWORD = "customer-2-password";
	private static final String NO_ROLE_USERNAME = "no-role";
	private static final String NO_ROLE_PASSWORD = "no-role-password";
	private static final String NO_TENANT_USERNAME = "owner-no-tenant";
	private static final String NO_TENANT_PASSWORD = "owner-no-tenant-password";
	private static final String MALFORMED_TENANT_USERNAME = "owner-malformed-tenant";
	private static final String MALFORMED_TENANT_PASSWORD = "owner-malformed-tenant-password";
	private static final UUID TENANT_A = UUID.randomUUID();
	private static final UUID TENANT_B = UUID.randomUUID();
	private static final UUID STORE_A = UUID.randomUUID();
	private static final UUID STORE_B = UUID.randomUUID();
	private static final UUID MILK = UUID.randomUUID();
	private static final UUID BREAD = UUID.randomUUID();
	private static final UUID CHEESE = UUID.randomUUID();
	private static final UUID OF_B = UUID.randomUUID();
	private static final String PUBLISHED_TOPIC = "promotion.published.v1";
	private static final String REALM = "vengaveci";
	private static final Path REALM_EXPORT = Path.of("..", "..", "infra", "keycloak", "realm-export.json")
			.toAbsolutePath()
			.normalize();

	private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
			.withDatabaseName("storefront")
			.withUsername("storefront")
			.withPassword("storefront_test_password");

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
	private static String customer2Token;
	private static String adminSaasToken;
	private static String noRoleToken;
	private static String wrongAudienceToken;
	private static String noTenantToken;
	private static String malformedTenantToken;
	private static String orderId;

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@AfterAll
	static void stopContainers() {
		for (GenericContainer<?> container : List.of(KEYCLOAK, KAFKA, POSTGRES)) {
			if (container.isRunning()) {
				container.stop();
			}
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
		registry.add("STOREFRONT_OUTBOX_RELAY_INTERVAL", () -> "200ms");
		registry.add("storefront.events.retry.max-elapsed", () -> "1s");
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
		customer2Token = token(CUSTOMER_2_USERNAME, CUSTOMER_2_PASSWORD);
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

	private static final String ORDERS = "/api/v1/orders";

	/** PromotionPublished.v1 as Promotion Rules writes it (AM-75). */
	private static String published(UUID eventId, UUID tenant, UUID store, UUID promotion, String title, long price) {
		Instant now = Instant.now();
		return """
				{"eventId":"%s","eventType":"PromotionPublished.v1","schemaVersion":1,"occurredAt":"%s",
				 "tenantId":"%s","aggregateType":"Promotion","aggregateId":"%s","correlationId":"corr-pub",
				 "causationId":"%s","producer":"promotion-rules",
				 "payload":{"promotionId":"%s","storeId":"%s","title":"%s",
				  "items":[{"productId":"%s","quantity":"2.000"}],"priceCents":%d,"minimumMarginCents":10,
				  "minimumPriceCents":%d,"clearance":false,"lotId":"%s","validFrom":"%s","validUntil":"%s",
				  "pickupOnly":true,"publishedAt":"%s"}}
				""".formatted(eventId, now, tenant, promotion, UUID.randomUUID(), promotion, store, title,
				UUID.randomUUID(), price, price, UUID.randomUUID(), now.minusSeconds(60), now.plusSeconds(86_400), now);
	}

	private static void send(String key, String value) {
		Map<String, Object> config = Map.of(
				ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
				ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
				ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
		try (KafkaProducer<String, String> producer = new KafkaProducer<>(config)) {
			producer.send(new ProducerRecord<>(PUBLISHED_TOPIC, key, value)).get();
		} catch (Exception exception) {
			throw new IllegalStateException("Could not publish the test event.", exception);
		}
	}

	private List<Map<String, Object>> storePromotions(UUID store) {
		return items(request(HttpMethod.GET, "/api/v1/stores/" + store + "/promotions", null, null, Map.of()));
	}

	private List<Map<String, Object>> awaitStorePromotions(UUID store, int expected) {
		long deadline = System.currentTimeMillis() + 30_000;
		List<Map<String, Object>> found = List.of();
		while (System.currentTimeMillis() < deadline) {
			found = storePromotions(store);
			if (found.size() >= expected) {
				return found;
			}
			sleep(250);
		}
		throw new AssertionError("Expected " + expected + " promotions, found " + found.size());
	}

	private static Map<String, Object> orderOf(UUID... promotions) {
		List<Map<String, Object>> items = new ArrayList<>();
		for (UUID promotion : promotions) {
			items.add(Map.of("promotionId", promotion.toString()));
		}
		Map<String, Object> body = new HashMap<>();
		body.put("items", items);
		body.put("tenantId", TENANT_B.toString());
		return body;
	}

	private Response place(String token, String key, UUID... promotions) {
		return request(HttpMethod.POST, ORDERS, token, orderOf(promotions), Map.of("Idempotency-Key", key));
	}

	private Response move(String token, String id, String status) {
		return request(HttpMethod.PATCH, ORDERS + "/" + id + "/status", token, Map.of("status", status), Map.of());
	}

	@Test
	@Order(1)
	void publishedPromotionsFillThePublicStorefrontOnce() {
		assertTrue(java.nio.file.Files.isRegularFile(REALM_EXPORT), "The realm export must exist.");
		UUID milkEvent = UUID.randomUUID();
		send(TENANT_A.toString(), published(milkEvent, TENANT_A, STORE_A, MILK, "Leche de rescate", 765));
		send(TENANT_A.toString(), published(UUID.randomUUID(), TENANT_A, STORE_A, BREAD, "Pan del día", 300));
		send(TENANT_A.toString(), published(UUID.randomUUID(), TENANT_A, STORE_A, CHEESE, "Queso fresco", 450));
		send(TENANT_B.toString(), published(UUID.randomUUID(), TENANT_B, STORE_B, OF_B, "Frutas", 500));
		send(TENANT_A.toString(), published(milkEvent, TENANT_A, STORE_A, MILK, "Leche de rescate", 765));
		send(TENANT_A.toString(), "{\"eventType\":\"PromotionPublished.v1\",\"schemaVersion\":1}");

		List<Map<String, Object>> ofA = awaitStorePromotions(STORE_A, 3);
		readTopic(PUBLISHED_TOPIC + ".dlq", 1);
		sleep(1_000);
		assertEquals(3, storePromotions(STORE_A).size(), "A redelivered event adds nothing.");
		assertEquals(1, awaitStorePromotions(STORE_B, 1).size());
		assertFalse(ofA.get(0).containsKey("tenantId"), "The public portal does not expose tenant ids.");
		assertEquals(Integer.valueOf(1), jdbc.queryForObject(
				"SELECT count(*) FROM processed_event WHERE event_id = ?", Integer.class, milkEvent));
	}

	@Test
	@Order(2)
	void aCustomerOrdersBasketsOfOneStoreAndTheyLeaveTheStorefront() {
		Response twoStores = place(customerToken, "web:0001", MILK, OF_B);
		assertEquals(422, twoStores.status().value());
		assertEquals("MULTIPLE_STORES", twoStores.body().get("code"));

		Response placed = place(customerToken, "web:0001", MILK, BREAD);
		assertEquals(HttpStatus.CREATED, placed.status(), String.valueOf(placed.body()));
		assertEquals("false", placed.header("Idempotent-Replayed"));
		assertEquals(TENANT_A.toString(), placed.body().get("tenantId"), "The order belongs to the store's tenant.");
		assertEquals(STORE_A.toString(), placed.body().get("storeId"));
		assertEquals("CREATED", placed.body().get("status"));
		assertEquals(1065, placed.body().get("totalCents"));
		orderId = (String) placed.body().get("orderId");

		Response replay = place(customerToken, "web:0001", MILK, BREAD);
		assertEquals("true", replay.header("Idempotent-Replayed"));
		assertEquals(orderId, replay.body().get("orderId"));
		assertEquals("IDEMPOTENCY_KEY_REUSED", place(customerToken, "web:0001", CHEESE).body().get("code"));

		Response taken = place(customer2Token, "web:0001", MILK, CHEESE);
		assertEquals(HttpStatus.CONFLICT, taken.status());
		assertEquals("PROMOTION_UNAVAILABLE", taken.body().get("code"));
		assertEquals(List.of("items[0].promotionId"), taken.body().get("details"));
		assertEquals(List.of(CHEESE.toString()), storePromotions(STORE_A).stream()
				.map(promotion -> promotion.get("promotionId")).toList());

		ConsumerRecord<String, String> created = readTopic("order.created.v1", 1).get(0);
		assertEquals(TENANT_A.toString(), created.key());
		assertEquals(orderId, parseMap(created.value()).get("aggregateId"));
	}

	@Test
	@Order(3)
	void onlyTheCustomerAndTheStoresStaffSeeTheOrder() {
		assertEquals(HttpStatus.OK, request(HttpMethod.GET, ORDERS + "/" + orderId, customerToken, null, Map.of())
				.status());
		assertEquals(HttpStatus.OK, request(HttpMethod.GET, ORDERS + "/" + orderId, cashierToken, null, Map.of())
				.status());
		Response otherCustomer = request(HttpMethod.GET, ORDERS + "/" + orderId, customer2Token, null, Map.of());
		assertEquals(HttpStatus.NOT_FOUND, otherCustomer.status());
		assertErrorShape(otherCustomer.body());
		assertEquals(HttpStatus.NOT_FOUND, request(HttpMethod.GET, ORDERS + "/" + orderId, ownerBToken, null, Map.of())
				.status());

		assertEquals(1, items(request(HttpMethod.GET, ORDERS, customerToken, null, Map.of())).size());
		assertTrue(items(request(HttpMethod.GET, ORDERS, customer2Token, null, Map.of())).isEmpty());
		assertEquals(1, items(request(HttpMethod.GET, ORDERS, ownerAToken, null, Map.of())).size());
		assertTrue(items(request(HttpMethod.GET, ORDERS, ownerBToken, null, Map.of())).isEmpty());
	}

	@Test
	@Order(4)
	void staffOfTheStoreMoveTheOrderAndEachChangeReachesKafka() {
		Response foreign = move(ownerBToken, orderId, "CONFIRMED");
		assertEquals(HttpStatus.NOT_FOUND, foreign.status());
		assertEquals(HttpStatus.FORBIDDEN, move(customerToken, orderId, "CONFIRMED").status());
		Response skip = move(cashierToken, orderId, "PICKED_UP");
		assertEquals(HttpStatus.CONFLICT, skip.status());
		assertEquals("INVALID_ORDER_TRANSITION", skip.body().get("code"));

		for (String status : List.of("CONFIRMED", "PREPARING", "READY_FOR_PICKUP", "PICKED_UP")) {
			Response moved = move(cashierToken, orderId, status);
			assertEquals(HttpStatus.OK, moved.status(), status + ": " + moved.body());
			assertEquals(status, moved.body().get("status"));
		}
		assertEquals("PICKED_UP", request(HttpMethod.GET, ORDERS + "/" + orderId, customerToken, null, Map.of())
				.body().get("status"));
		assertEquals(Integer.valueOf(4), jdbc.queryForObject(
				"SELECT count(*) FROM pickup_order_status_change WHERE order_id = CAST(? AS uuid)", Integer.class,
				orderId));

		List<ConsumerRecord<String, String>> changes = readTopic("order.status-changed.v1", 4);
		assertEquals(TENANT_A.toString(), changes.get(3).key());
		Map<?, ?> pickedUp = (Map<?, ?>) parseMap(readTopic("order.picked-up.v1", 1).get(0).value()).get("payload");
		assertEquals(orderId, pickedUp.get("orderId"));
		assertEquals(1065, pickedUp.get("totalCents"));
	}

	@Test
	@Order(5)
	void aCancelledOrderPutsItsBasketBackOnTheStorefront() {
		Response placed = place(customer2Token, "web:0002", CHEESE);
		assertEquals(HttpStatus.CREATED, placed.status());
		assertTrue(storePromotions(STORE_A).isEmpty());
		Response cancelled = move(ownerAToken, (String) placed.body().get("orderId"), "CANCELLED");
		assertEquals("CANCELLED", cancelled.body().get("status"));
		assertEquals(List.of(CHEESE.toString()), storePromotions(STORE_A).stream()
				.map(promotion -> promotion.get("promotionId")).toList());
		assertEquals(HttpStatus.CONFLICT, move(ownerAToken, (String) placed.body().get("orderId"), "CONFIRMED")
				.status());
	}

	@Test
	@Order(6)
	void otherRolesMissingTenantAndWrongAudienceAreRejected() {
		for (String token : List.of(adminSaasToken, noRoleToken)) {
			assertEquals(HttpStatus.FORBIDDEN, request(HttpMethod.GET, ORDERS, token, null, Map.of()).status());
			assertEquals(HttpStatus.FORBIDDEN, place(token, "x", CHEESE).status());
			assertEquals(HttpStatus.FORBIDDEN, move(token, orderId, "CANCELLED").status());
		}
		assertEquals(HttpStatus.FORBIDDEN, request(HttpMethod.GET, ORDERS, noTenantToken, null, Map.of()).status());
		assertEquals(HttpStatus.FORBIDDEN, move(noTenantToken, orderId, "CANCELLED").status());
		assertEquals(HttpStatus.UNAUTHORIZED,
				request(HttpMethod.GET, ORDERS, malformedTenantToken, null, Map.of()).status());
		assertEquals(HttpStatus.UNAUTHORIZED,
				request(HttpMethod.GET, ORDERS, wrongAudienceToken, null, Map.of()).status());
		Response anonymous = place(null, "x", CHEESE);
		assertEquals(HttpStatus.UNAUTHORIZED, anonymous.status());
		assertErrorShape(anonymous.body());
		assertEquals(1, storePromotions(STORE_A).size(), "Nothing refused took the basket.");
	}

	@Test
	@Order(7)
	@ExtendWith(OutputCaptureExtension.class)
	void serviceDoesNotLogBearerTokensOrClientSecret(CapturedOutput output) {
		request(HttpMethod.GET, ORDERS, customerToken, null, Map.of());
		assertFalse(output.getAll().contains(customerToken));
		assertFalse(output.getAll().contains(CLIENT_SECRET));
	}

	@Test
	@Order(8)
	void readinessIsUpWithTheDatabase() {
		assertEquals(HttpStatus.OK,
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
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/openapi/storefront-orders.yaml"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, contract.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(contract.body().startsWith("openapi: 3"));
		java.net.http.HttpResponse<String> config = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/v3/api-docs/swagger-config"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, config.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(config.body().contains("/openapi/storefront-orders.yaml"));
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
			createUser(adminBase, adminToken, CUSTOMER_2_USERNAME, CUSTOMER_2_PASSWORD, null, "CUSTOMER");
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
			throw new IllegalStateException("Could not call the running storefront-orders service.", exception);
		}
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> items(Response response) {
		return (List<Map<String, Object>>) response.body().get("items");
	}

	private static List<ConsumerRecord<String, String>> readTopic(String topic, int expected) {
		Map<String, Object> config = Map.of(
				ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
				ConsumerConfig.GROUP_ID_CONFIG, "storefront-it-" + UUID.randomUUID(),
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
