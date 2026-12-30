package com.vengaveci.sales;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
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
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.MountableFile;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(OrderAnnotation.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SalesIntegrationTests {

	private static final String KEYCLOAK_VERSION = "24.0.5";
	private static final String ADMIN_USERNAME = "test-admin";
	private static final String ADMIN_PASSWORD = "test-admin-password";
	private static final String CLIENT_ID = "pos-sales-integration-tests";
	private static final String CLIENT_SECRET = UUID.randomUUID().toString();
	private static final String WRONG_AUDIENCE_CLIENT_ID = "pos-sales-wrong-audience-tests";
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

	private static final GenericContainer<?> DYNAMODB = new GenericContainer<>("amazon/dynamodb-local:2.5.4")
			.withCommand("-jar", "DynamoDBLocal.jar", "-inMemory", "-sharedDb")
			.withExposedPorts(8000);

	private static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka-native:3.8.0");

	/** Stands in for Visual Catalog: answers only for tenant A's products, as the catalog's tenant rules would. */
	private static final StubCatalog CATALOG = new StubCatalog();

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
	private static final UUID TOMATO = UUID.randomUUID();
	private static final UUID DRAFT = UUID.randomUUID();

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
		CATALOG.stop();
	}

	@DynamicPropertySource
	static void configureProperties(DynamicPropertyRegistry registry) {
		DYNAMODB.start();
		KAFKA.start();
		KEYCLOAK.start();
		CATALOG.start();
		issuerUri = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080) + "/realms/" + REALM;

		registry.add("DYNAMODB_ENDPOINT",
				() -> "http://" + DYNAMODB.getHost() + ":" + DYNAMODB.getMappedPort(8000));
		registry.add("SALES_CREATE_TABLE", () -> true);
		registry.add("SALES_TABLE_NAME", () -> "pos-sales-test");
		registry.add("CATALOG_SERVICE_URL", CATALOG::baseUrl);
		registry.add("KAFKA_BOOTSTRAP_SERVERS", KAFKA::getBootstrapServers);
		registry.add("SALES_OUTBOX_RELAY_INTERVAL", () -> "200ms");
		// Nothing listens here: Inventory is down for this test, so availability must fall back.
		registry.add("INVENTORY_GRPC_TARGET", () -> "127.0.0.1:1");
		registry.add("KEYCLOAK_ISSUER_URI", () -> issuerUri);
		registry.add("KEYCLOAK_JWK_SET_URI", () -> issuerUri + "/protocol/openid-connect/certs");
		registry.add("CONFIG_SERVER_URL", () -> "");
		registry.add("EUREKA_SERVER_URL", () -> "");
		registry.add("spring.cloud.config.enabled", () -> false);
		registry.add("spring.cloud.discovery.enabled", () -> false);
		registry.add("eureka.client.enabled", () -> false);

		configureKeycloakUsersAndClient();
		CATALOG.put(TENANT_A, RICE, "Arroz", 125, "PUBLISHED");
		CATALOG.put(TENANT_A, TOMATO, "Tomate", 250, "PUBLISHED");
		CATALOG.put(TENANT_A, DRAFT, "Borrador", 90, "DRAFT");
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

	private static final String SALES = "/api/v1/sales";

	private static Map<String, Object> saleBody(Object... lines) {
		return Map.of("paymentMethod", "CASH", "items", List.of(lines));
	}

	private static Map<String, Object> line(UUID product, Object quantity, long price) {
		return Map.of("productId", product.toString(), "quantity", quantity, "clientUnitPriceCents", price);
	}

	@Test
	@Order(1)
	void cashierRecordsASalePricedByTheCatalogAndItIsStoredOnce() {
		assertTrue(java.nio.file.Files.isRegularFile(REALM_EXPORT), "The realm export must exist.");
		Map<String, Object> body = new java.util.HashMap<>(saleBody(line(RICE, 2, 125), line(TOMATO, 0.333, 250)));
		body.put("tenantId", TENANT_B.toString());
		Response sale = request(HttpMethod.POST, SALES, cashierToken, body, Map.of("Idempotency-Key", "pos-1:0001"));
		assertEquals(HttpStatus.CREATED, sale.status(), String.valueOf(sale.body()));
		assertEquals("false", sale.header("Idempotent-Replayed"));
		assertEquals(TENANT_A.toString(), sale.body().get("tenantId"));
		assertEquals("RECORDED", sale.body().get("status"));
		assertEquals(333, sale.body().get("totalCents"));
		assertEquals("Tomate", items(sale).get(1).get("productName"));
		assertEquals(83, items(sale).get(1).get("lineTotalCents"));
		assertTrue(CATALOG.authorizations.contains("Bearer " + cashierToken), "The caller's token reaches the catalog.");

		int catalogCalls = CATALOG.calls.get();
		Response replay = request(HttpMethod.POST, SALES, cashierToken,
				saleBody(line(RICE, 2.0, 125), line(TOMATO, 0.333, 250)), Map.of("Idempotency-Key", "pos-1:0001"));
		assertEquals(HttpStatus.CREATED, replay.status());
		assertEquals("true", replay.header("Idempotent-Replayed"));
		assertEquals(sale.body().get("saleId"), replay.body().get("saleId"));
		assertEquals(catalogCalls, CATALOG.calls.get(), "A replay does not read the catalog again.");

		Response reused = request(HttpMethod.POST, SALES, cashierToken, saleBody(line(RICE, 3, 125)),
				Map.of("Idempotency-Key", "pos-1:0001"));
		assertEquals(HttpStatus.CONFLICT, reused.status());
		assertEquals("IDEMPOTENCY_KEY_REUSED", reused.body().get("code"));

		Response read = request(HttpMethod.GET, SALES + "/" + sale.body().get("saleId"), ownerAToken, null, Map.of());
		assertEquals(HttpStatus.OK, read.status());
		assertEquals(sale.body().get("occurredAt"), read.body().get("occurredAt"));

		List<Map<String, AttributeValue>> outbox = itemsWithPrefix(TENANT_A, "OUTBOX#");
		assertEquals(1, outbox.size());
		Map<?, ?> envelope = parseMap(outbox.get(0).get("envelope").s());
		assertEquals("SaleRecorded.v1", envelope.get("eventType"));
		assertEquals(sale.body().get("saleId"), envelope.get("aggregateId"));

		// The relay publishes the event to sale.recorded.v1, keyed by tenant, and marks the item published.
		List<ConsumerRecord<String, String>> records = readTopic("sale.recorded.v1", 1);
		assertEquals(TENANT_A.toString(), records.get(0).key());
		assertEquals(envelope.get("eventId"), parseMap(records.get(0).value()).get("eventId"));
		awaitPublished(TENANT_A, 1);
		Map<String, AttributeValue> marked = itemsWithPrefix(TENANT_A, "OUTBOX#").get(0);
		assertEquals("PUBLISHED", marked.get("publishStatus").s());
		assertFalse(marked.containsKey("GSI1PK"), "A published item leaves the pending index.");
	}

	@Test
	@Order(2)
	void priceMismatchUnpublishedAndUnknownProductsRecordNothing() {
		int salesBefore = itemsWithPrefix(TENANT_A, "SALE#").size();
		Response mismatch = request(HttpMethod.POST, SALES, cashierToken, saleBody(line(RICE, 1, 120)),
				Map.of("Idempotency-Key", "pos-1:0002"));
		assertEquals(HttpStatus.CONFLICT, mismatch.status());
		assertEquals("PRICE_MISMATCH", mismatch.body().get("code"));
		assertEquals(List.of("items[0].clientUnitPriceCents"), mismatch.body().get("details"));

		Response draft = request(HttpMethod.POST, SALES, cashierToken,
				saleBody(line(DRAFT, 1, 90), line(UUID.randomUUID(), 1, 1)), Map.of("Idempotency-Key", "pos-1:0003"));
		assertEquals(422, draft.status().value());
		assertEquals("PRODUCT_NOT_FOR_SALE", draft.body().get("code"));
		assertEquals(List.of("items[0].productId", "items[1].productId"), draft.body().get("details"));
		assertErrorShape(draft.body());

		assertEquals(salesBefore, itemsWithPrefix(TENANT_A, "SALE#").size());
		// The rejected key is free: a corrected request with the same key records the sale.
		assertEquals(HttpStatus.CREATED, request(HttpMethod.POST, SALES, cashierToken, saleBody(line(RICE, 1, 125)),
				Map.of("Idempotency-Key", "pos-1:0002")).status());
	}

	@Test
	@Order(3)
	void tenantBCannotSellTenantAsProductsOrSeeItsSales() {
		Response sale = request(HttpMethod.POST, SALES, ownerBToken, saleBody(line(RICE, 1, 125)),
				Map.of("Idempotency-Key", "pos-1:0001"));
		assertEquals(422, sale.status().value());
		assertTrue(items(request(HttpMethod.GET, SALES, ownerBToken, null, Map.of())).isEmpty());

		String saleOfA = (String) items(request(HttpMethod.GET, SALES, ownerAToken, null, Map.of())).get(0).get("saleId");
		Response foreign = request(HttpMethod.GET, SALES + "/" + saleOfA, ownerBToken, null, Map.of());
		assertEquals(HttpStatus.NOT_FOUND, foreign.status());
	}

	@Test
	@Order(4)
	void salesListNewestFirstWithACursor() {
		Response first = request(HttpMethod.GET, SALES + "?limit=1", ownerAToken, null, Map.of());
		assertEquals(1, items(first).size());
		Object cursor = first.body().get("nextCursor");
		assertNotNull(cursor);
		Response second = request(HttpMethod.GET, SALES + "?limit=1&cursor=" + cursor, ownerAToken, null, Map.of());
		assertEquals(1, items(second).size());
		assertTrue(((String) items(second).get(0).get("saleId")).compareTo((String) items(first).get(0).get("saleId")) < 0);
		assertNull(second.body().get("nextCursor"));
	}

	@Test
	@Order(5)
	void otherRolesMissingTenantAndWrongAudienceAreRejected() {
		int salesBefore = itemsWithPrefix(TENANT_A, "SALE#").size();
		List<ApiCall> calls = List.of(
				new ApiCall(HttpMethod.POST, SALES, saleBody(line(RICE, 1, 125))),
				new ApiCall(HttpMethod.GET, SALES, null),
				new ApiCall(HttpMethod.GET, SALES + "/" + UUID.randomUUID(), null));
		forbiddenTokens.forEach((role, token) -> {
			for (ApiCall call : calls) {
				Response response = request(call.method(), call.path(), token, call.body(), Map.of("Idempotency-Key", "x"));
				assertEquals(HttpStatus.FORBIDDEN, response.status(), role + ": " + call.path());
			}
		});
		for (ApiCall call : calls) {
			assertEquals(HttpStatus.FORBIDDEN, request(call.method(), call.path(), noTenantToken, call.body(),
					Map.of("Idempotency-Key", "x")).status());
			assertEquals(HttpStatus.UNAUTHORIZED, request(call.method(), call.path(), malformedTenantToken, call.body(),
					Map.of("Idempotency-Key", "x")).status());
			Response anonymous = request(call.method(), call.path(), null, call.body(), Map.of());
			assertEquals(HttpStatus.UNAUTHORIZED, anonymous.status());
			assertErrorShape(anonymous.body());
		}
		assertEquals(HttpStatus.UNAUTHORIZED, request(HttpMethod.GET, SALES, wrongAudienceToken, null, Map.of()).status());
		assertEquals(salesBefore, itemsWithPrefix(TENANT_A, "SALE#").size());
	}

	@Test
	@Order(6)
	void anUnavailableCatalogRecordsNothingAndTheSameKeyWorksLater() {
		CATALOG.failing = true;
		Response down = request(HttpMethod.POST, SALES, cashierToken, saleBody(line(RICE, 1, 125)),
				Map.of("Idempotency-Key", "pos-1:0009"));
		assertEquals(HttpStatus.SERVICE_UNAVAILABLE, down.status());
		assertEquals("CATALOG_UNAVAILABLE", down.body().get("code"));
		CATALOG.failing = false;
		assertEquals(HttpStatus.CREATED, request(HttpMethod.POST, SALES, cashierToken, saleBody(line(RICE, 1, 125)),
				Map.of("Idempotency-Key", "pos-1:0009")).status());
	}

	@Test
	@Order(6)
	void availabilityFallsBackToUnknownWhenInventoryIsDownAndSalesStillWork() {
		Response availability = request(HttpMethod.POST, SALES + "/availability", cashierToken,
				Map.of("items", List.of(Map.of("productId", RICE.toString(), "quantity", 1))), Map.of());
		assertEquals(HttpStatus.OK, availability.status());
		assertEquals("FALLBACK", availability.body().get("source"));
		assertEquals("UNKNOWN", items(availability).get(0).get("status"));
		assertEquals(HttpStatus.CREATED, request(HttpMethod.POST, SALES, cashierToken, saleBody(line(RICE, 1, 125)),
				Map.of("Idempotency-Key", "pos-1:0010")).status());
	}

	@Test
	@Order(7)
	@ExtendWith(OutputCaptureExtension.class)
	void serviceDoesNotLogBearerTokensOrClientSecret(CapturedOutput output) {
		request(HttpMethod.GET, SALES, ownerAToken, null, Map.of());
		assertFalse(output.getAll().contains(ownerAToken));
		assertFalse(output.getAll().contains(CLIENT_SECRET));
	}

	@Test
	@Order(8)
	void readinessRequiresTheSalesTableAndLivenessRemainsHealthy() {
		assertEquals(HttpStatus.OK,
				request(HttpMethod.GET, "/actuator/health/readiness", null, null, Map.of()).status());
		DYNAMODB.stop();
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
			throw new IllegalStateException("Could not call the running pos-sales service.", exception);
		}
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> items(Response response) {
		return (List<Map<String, Object>>) response.body().get("items");
	}

	private List<Map<String, AttributeValue>> itemsWithPrefix(UUID tenantId, String prefix) {
		return dynamoDb.query(request -> request
				.tableName("pos-sales-test")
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
				ConsumerConfig.GROUP_ID_CONFIG, "sales-it-" + UUID.randomUUID(),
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

	/** A minimal Visual Catalog: GET /api/v1/catalog/products/{id} for the tenant in the bearer token. */
	private static final class StubCatalog {

		private final Map<String, String> products = new ConcurrentHashMap<>();
		final List<String> authorizations = new java.util.concurrent.CopyOnWriteArrayList<>();
		final java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
		volatile boolean failing;
		private HttpServer server;

		void put(UUID tenantId, UUID productId, String name, long priceCents, String status) {
			products.put(tenantId + "/" + productId, "{\"productId\":\"" + productId + "\",\"tenantId\":\"" + tenantId
					+ "\",\"name\":\"" + name + "\",\"priceCents\":" + priceCents + ",\"status\":\"" + status + "\"}");
		}

		void start() {
			try {
				server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			} catch (IOException exception) {
				throw new IllegalStateException(exception);
			}
			server.createContext("/api/v1/catalog/products/", exchange -> {
				calls.incrementAndGet();
				String authorization = exchange.getRequestHeaders().getFirst("Authorization");
				authorizations.add(authorization);
				String productId = exchange.getRequestURI().getPath().substring("/api/v1/catalog/products/".length());
				Object tenant = tokenClaims(authorization.substring("Bearer ".length())).get("tenant_id");
				String body = products.get(tenant + "/" + productId);
				int status = failing ? 500 : body == null ? 404 : 200;
				byte[] bytes = (status == 200 ? body : "{}").getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(status, bytes.length);
				exchange.getResponseBody().write(bytes);
				exchange.close();
			});
			server.start();
		}

		String baseUrl() {
			return "http://127.0.0.1:" + server.getAddress().getPort();
		}

		void stop() {
			if (server != null) {
				server.stop(0);
			}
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
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/openapi/pos-sales.yaml"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, contract.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(contract.body().startsWith("openapi: 3"));
		java.net.http.HttpResponse<String> config = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/v3/api-docs/swagger-config"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, config.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(config.body().contains("/openapi/pos-sales.yaml"));
	}

}
