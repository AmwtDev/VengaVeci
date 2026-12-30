package com.vengaveci.waste;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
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
import org.apache.kafka.common.serialization.StringDeserializer;

import com.fasterxml.jackson.databind.ObjectMapper;


@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(OrderAnnotation.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class WasteIntegrationTests {

	private static final String KEYCLOAK_VERSION = "24.0.5";
	private static final String ADMIN_USERNAME = "test-admin";
	private static final String ADMIN_PASSWORD = "test-admin-password";
	private static final String CLIENT_ID = "expenses-waste-integration-tests";
	private static final String CLIENT_SECRET = UUID.randomUUID().toString();
	private static final String WRONG_AUDIENCE_CLIENT_ID = "expenses-waste-wrong-audience-tests";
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
			.withDatabaseName("waste")
			.withUsername("waste")
			.withPassword("waste_test_password");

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

	private static final GenericContainer<?> S3MOCK = new GenericContainer<>("adobe/s3mock:3.12.0")
			.withExposedPorts(9090);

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
	private static final UUID MILK = UUID.randomUUID();
	private static final UUID BREAD = UUID.randomUUID();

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
		if (S3MOCK.isRunning()) {
			S3MOCK.stop();
		}
	}

	@DynamicPropertySource
	static void configureProperties(DynamicPropertyRegistry registry) {
		POSTGRES.start();
		KAFKA.start();
		S3MOCK.start();
		KEYCLOAK.start();
		issuerUri = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080) + "/realms/" + REALM;

		registry.add("DB_URL", POSTGRES::getJdbcUrl);
		registry.add("DB_USERNAME", POSTGRES::getUsername);
		registry.add("DB_PASSWORD", POSTGRES::getPassword);
		registry.add("KAFKA_BOOTSTRAP_SERVERS", KAFKA::getBootstrapServers);
		registry.add("waste.outbox.relay.interval", () -> "200ms");
		String s3 = "http://" + S3MOCK.getHost() + ":" + S3MOCK.getMappedPort(9090);
		registry.add("S3_ENDPOINT", () -> s3);
		registry.add("S3_PUBLIC_ENDPOINT", () -> s3);
		registry.add("WASTE_EVIDENCE_CREATE_BUCKET", () -> "true");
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

	private static final String EXPENSES = "/api/v1/expenses";
	private static final String WASTE = "/api/v1/waste";

	@Test
	@Order(1)
	void ownerRecordsExpensesAndListsThemWithTheirTotal() {
		assertTrue(java.nio.file.Files.isRegularFile(REALM_EXPORT), "The realm export must exist.");
		assertEquals(TENANT_A.toString(), tokenClaims(ownerAToken).get("tenant_id"));

		Response rent = request(HttpMethod.POST, EXPENSES, ownerAToken, Map.of(
				"category", "RENT", "amountCents", 30000, "expenseDate", "2026-12-01",
				"tenantId", TENANT_B.toString()), Map.of("Idempotency-Key", "arriendo-dic"));
		assertEquals(HttpStatus.CREATED, rent.status(), String.valueOf(rent.body()));
		assertEquals("false", rent.header("Idempotent-Replayed"));
		assertEquals(TENANT_A.toString(), rent.body().get("tenantId"));
		Response light = request(HttpMethod.POST, EXPENSES, ownerAToken, Map.of(
				"category", "UTILITIES", "amountCents", 4250, "expenseDate", "2026-12-20",
				"description", "Planilla de luz"), Map.of());
		assertEquals(HttpStatus.CREATED, light.status());

		Response replay = request(HttpMethod.POST, EXPENSES, ownerAToken, Map.of(
				"category", "RENT", "amountCents", 30000, "expenseDate", "2026-12-01"),
				Map.of("Idempotency-Key", "arriendo-dic"));
		assertEquals("true", replay.header("Idempotent-Replayed"));
		assertEquals(rent.body().get("expenseId"), replay.body().get("expenseId"));
		Response changed = request(HttpMethod.POST, EXPENSES, ownerAToken, Map.of(
				"category", "RENT", "amountCents", 31000, "expenseDate", "2026-12-01"),
				Map.of("Idempotency-Key", "arriendo-dic"));
		assertEquals(HttpStatus.CONFLICT, changed.status());
		assertErrorShape(changed.body());

		Response december = request(HttpMethod.GET, EXPENSES + "?from=2026-12-01&to=2026-12-31&limit=1",
				ownerAToken, null, Map.of());
		assertEquals(HttpStatus.OK, december.status());
		assertEquals(34250, ((Number) december.body().get("totalCents")).intValue());
		assertEquals(1, items(december).size());
		assertEquals(light.body().get("expenseId"), items(december).get(0).get("expenseId"));
		Object cursor = december.body().get("nextCursor");
		assertNotNull(cursor);
		Response next = request(HttpMethod.GET, EXPENSES + "?from=2026-12-01&to=2026-12-31&limit=1&cursor=" + cursor,
				ownerAToken, null, Map.of());
		assertEquals(rent.body().get("expenseId"), items(next).get(0).get("expenseId"));
		assertNull(next.body().get("nextCursor"));

		Response one = request(HttpMethod.GET, EXPENSES + "/" + rent.body().get("expenseId"), ownerAToken, null,
				Map.of());
		assertEquals(30000, ((Number) one.body().get("amountCents")).intValue());
	}

	@Test
	@Order(2)
	void cashierRecordsWasteAndTheEventReachesKafkaOnce() {
		Response recorded = request(HttpMethod.POST, WASTE, cashierToken, Map.of(
				"note", "Revision de la nevera",
				"items", List.of(
						Map.of("productId", MILK.toString(), "quantity", 3, "reason", "EXPIRED"),
						Map.of("productId", BREAD.toString(), "quantity", 0.5, "reason", "DAMAGED"))),
				Map.of("Idempotency-Key", "merma-001"));
		assertEquals(HttpStatus.CREATED, recorded.status(), String.valueOf(recorded.body()));
		List<Map<String, Object>> lines = items(recorded);
		assertEquals(2, lines.size());
		assertEquals(0.5, ((Number) lines.get(1).get("quantity")).doubleValue());

		Response replay = request(HttpMethod.POST, WASTE, cashierToken, Map.of(
				"note", "Revision de la nevera",
				"items", List.of(
						Map.of("productId", MILK.toString(), "quantity", 3, "reason", "EXPIRED"),
						Map.of("productId", BREAD.toString(), "quantity", 0.5, "reason", "DAMAGED"))),
				Map.of("Idempotency-Key", "merma-001"));
		assertEquals("true", replay.header("Idempotent-Replayed"));

		List<ConsumerRecord<String, String>> events = readTopic("waste.recorded.v1", 1);
		ConsumerRecord<String, String> event = events.get(0);
		assertEquals(TENANT_A.toString(), event.key());
		Map<?, ?> envelope = parseMap(event.value());
		assertEquals("WasteRecorded.v1", envelope.get("eventType"));
		assertEquals(TENANT_A.toString(), envelope.get("tenantId"));
		assertEquals(recorded.body().get("wasteId"), envelope.get("aggregateId"));
		Map<?, ?> payload = (Map<?, ?>) envelope.get("payload");
		assertEquals("0.500", ((Map<?, ?>) ((List<?>) payload.get("items")).get(1)).get("quantity"));
		assertEquals(1, jdbcTemplate.queryForObject(
				"SELECT count(*) FROM waste_outbox WHERE published_at IS NOT NULL", Integer.class));

		Response list = request(HttpMethod.GET, WASTE, ownerAToken, null, Map.of());
		assertEquals(1, items(list).size());
		assertEquals(HttpStatus.OK, request(HttpMethod.GET, WASTE + "/" + recorded.body().get("wasteId"),
				cashierToken, null, Map.of()).status());
	}

	@Test
	@Order(3)
	void tenantBSeesNoneOfTenantAsRecordsAndCashierSeesNoExpenses() {
		assertTrue(items(request(HttpMethod.GET, EXPENSES, ownerBToken, null, Map.of())).isEmpty());
		assertEquals(0, ((Number) request(HttpMethod.GET, EXPENSES, ownerBToken, null, Map.of()).body()
				.get("totalCents")).intValue());
		assertTrue(items(request(HttpMethod.GET, WASTE, ownerBToken, null, Map.of())).isEmpty());
		String wasteId = (String) items(request(HttpMethod.GET, WASTE, ownerAToken, null, Map.of())).get(0)
				.get("wasteId");
		Response hidden = request(HttpMethod.GET, WASTE + "/" + wasteId, ownerBToken, null, Map.of());
		assertEquals(HttpStatus.NOT_FOUND, hidden.status());
		assertEquals("WASTE_NOT_FOUND", hidden.body().get("code"));

		Response own = request(HttpMethod.POST, WASTE, ownerBToken, Map.of("items", List.of(
				Map.of("productId", MILK.toString(), "quantity", 1, "reason", "SPOILED"))),
				Map.of("Idempotency-Key", "merma-001"));
		assertEquals("false", own.header("Idempotent-Replayed"));
		assertEquals(HttpStatus.FORBIDDEN, request(HttpMethod.GET, EXPENSES, cashierToken, null, Map.of()).status());
	}

	@Test
	@Order(4)
	void otherRolesMissingTenantAndWrongAudienceAreRejected() {
		int before = rowCount();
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
				request(HttpMethod.GET, WASTE, wrongAudienceToken, null, Map.of()).status());
		assertEquals(before, rowCount());
	}

	@Test
	@Order(5)
	void invalidRequestReturnsFieldValidationError() {
		Response response = request(HttpMethod.POST, WASTE, ownerAToken, Map.of("items", List.of(
				Map.of("productId", MILK.toString(), "quantity", 0, "reason", "EXPIRED"))), Map.of());
		assertEquals(HttpStatus.BAD_REQUEST, response.status());
		assertEquals("VALIDATION_ERROR", response.body().get("code"));
		assertEquals(List.of("items[0].quantity"), response.body().get("details"));
		Response other = request(HttpMethod.POST, EXPENSES, ownerAToken, Map.of(
				"category", "OTHER", "amountCents", 100, "expenseDate", "2026-12-28"), Map.of());
		assertEquals(List.of("description"), other.body().get("details"));
	}

	@Test
	@Order(6)
	void evidencePhotographIsUploadedThroughATimeLimitedUrlAndCheckedBeforeItIsAccepted() throws Exception {
		String wasteId = (String) items(request(HttpMethod.GET, WASTE, ownerAToken, null, Map.of())).get(0)
				.get("wasteId");
		String evidencePath = WASTE + "/" + wasteId + "/evidence";
		byte[] photo = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3, 4, 5};

		Response ticket = request(HttpMethod.POST, evidencePath, cashierToken,
				Map.of("contentType", "image/jpeg", "sizeBytes", photo.length), Map.of());
		assertEquals(HttpStatus.CREATED, ticket.status(), String.valueOf(ticket.body()));
		assertEquals("PENDING_UPLOAD", ticket.body().get("status"));
		assertEquals("PUT", ticket.body().get("uploadMethod"));
		String evidenceId = (String) ticket.body().get("evidenceId");
		String confirmation = evidencePath + "/" + evidenceId + "/confirmation";
		assertEquals(HttpStatus.CONFLICT, request(HttpMethod.POST, confirmation, cashierToken, null, Map.of()).status());

		assertEquals(200, put((String) ticket.body().get("uploadUrl"), "image/jpeg", photo));
		Response confirmed = request(HttpMethod.POST, confirmation, cashierToken, null, Map.of());
		assertEquals(HttpStatus.OK, confirmed.status(), String.valueOf(confirmed.body()));
		assertEquals("UPLOADED", confirmed.body().get("status"));
		assertEquals(photo.length, ((Number) confirmed.body().get("sizeBytes")).intValue());

		Map<String, Object> listed = items(request(HttpMethod.GET, evidencePath, ownerAToken, null, Map.of())).get(0);
		HttpResponse<byte[]> download = HTTP_CLIENT.send(
				HttpRequest.newBuilder(URI.create((String) listed.get("downloadUrl"))).GET().build(),
				HttpResponse.BodyHandlers.ofByteArray());
		assertEquals(200, download.statusCode());
		assertTrue(java.util.Arrays.equals(photo, download.body()));

		Response other = request(HttpMethod.POST, evidencePath, cashierToken,
				Map.of("contentType", "image/png", "sizeBytes", 4), Map.of());
		assertEquals(200, put((String) other.body().get("uploadUrl"), "text/html", "<p>".getBytes()));
		Response rejected = request(HttpMethod.POST,
				evidencePath + "/" + other.body().get("evidenceId") + "/confirmation", cashierToken, null, Map.of());
		assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, rejected.status());
		assertEquals("EVIDENCE_REJECTED", rejected.body().get("code"));

		assertEquals(HttpStatus.NOT_FOUND, request(HttpMethod.GET, evidencePath, ownerBToken, null, Map.of()).status());
		assertEquals(HttpStatus.NOT_FOUND, request(HttpMethod.POST, evidencePath, ownerBToken,
				Map.of("contentType", "image/jpeg", "sizeBytes", 10), Map.of()).status());
	}

	private static int put(String url, String contentType, byte[] body) throws IOException, InterruptedException {
		return HTTP_CLIENT.send(HttpRequest.newBuilder(URI.create(url))
				.header("Content-Type", contentType)
				.PUT(HttpRequest.BodyPublishers.ofByteArray(body))
				.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
	}

	@Test
	@Order(7)
	@ExtendWith(OutputCaptureExtension.class)
	void serviceDoesNotLogBearerTokensOrClientSecret(CapturedOutput output) {
		request(HttpMethod.GET, WASTE, ownerAToken, null, Map.of());
		assertFalse(output.getAll().contains(ownerAToken));
		assertFalse(output.getAll().contains(CLIENT_SECRET));
	}

	@Test
	@Order(8)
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
			throw new IllegalStateException("Could not call the running expenses-waste service.", exception);
		}
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> items(Response response) {
		return (List<Map<String, Object>>) response.body().get("items");
	}

	private static List<ConsumerRecord<String, String>> readTopic(String topic, int expected) {
		List<ConsumerRecord<String, String>> records = new ArrayList<>();
		try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
				ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
				ConsumerConfig.GROUP_ID_CONFIG, "waste-it-" + UUID.randomUUID(),
				ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
				ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
				ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
			consumer.subscribe(List.of(topic));
			long deadline = System.currentTimeMillis() + 30_000;
			while (records.size() < expected && System.currentTimeMillis() < deadline) {
				consumer.poll(java.time.Duration.ofMillis(500)).forEach(records::add);
			}
			// A second record would mean a duplicate publish; give it a moment to show.
			consumer.poll(java.time.Duration.ofMillis(1_500)).forEach(records::add);
		}
		assertEquals(expected, records.size(), "records on " + topic);
		return records;
	}

	private int rowCount() {
		return jdbcTemplate.queryForObject(
				"SELECT (SELECT count(*) FROM expense) + (SELECT count(*) FROM waste_record)", Integer.class);
	}

	private List<ApiCall> allRoutes() {
		return List.of(
				new ApiCall(HttpMethod.POST, EXPENSES, Map.of(
						"category", "RENT", "amountCents", 1, "expenseDate", "2026-12-28")),
				new ApiCall(HttpMethod.GET, EXPENSES, null),
				new ApiCall(HttpMethod.GET, EXPENSES + "/" + UUID.randomUUID(), null),
				new ApiCall(HttpMethod.POST, WASTE, Map.of("items", List.of(
						Map.of("productId", MILK.toString(), "quantity", 1, "reason", "EXPIRED")))),
				new ApiCall(HttpMethod.GET, WASTE, null),
				new ApiCall(HttpMethod.GET, WASTE + "/" + UUID.randomUUID(), null));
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
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/openapi/expenses-waste.yaml"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, contract.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(contract.body().startsWith("openapi: 3"));
		java.net.http.HttpResponse<String> config = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/v3/api-docs/swagger-config"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, config.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(config.body().contains("/openapi/expenses-waste.yaml"));
	}

}
