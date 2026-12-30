package com.vengaveci.analytics;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.MountableFile;

import com.fasterxml.jackson.databind.ObjectMapper;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Object;

/**
 * Sprint 4 end to end with real Keycloak, PostgreSQL, Kafka, and S3Mock: events of every producer reach the audit
 * trail, the raw archive, and the daily read model once; an owner sees only their tenant (AR-02, NFR-05); a rebuild
 * from the trail restores the read model (S4-11).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(OrderAnnotation.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AnalyticsIntegrationTests {

	private static final String KEYCLOAK_VERSION = "24.0.5";
	private static final String ADMIN_USERNAME = "test-admin";
	private static final String ADMIN_PASSWORD = "test-admin-password";
	private static final String CLIENT_ID = "analytics-integration-tests";
	private static final String CLIENT_SECRET = UUID.randomUUID().toString();
	private static final String WRONG_AUDIENCE_CLIENT_ID = "analytics-wrong-audience-tests";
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
	private static final String BUCKET = "vengaveci-raw-events-it";
	/** 15:00 UTC is 10:00 in Guayaquil, on the same day. */
	private static final LocalDate DAY = LocalDate.parse("2026-12-29");
	private static final Instant AT = Instant.parse("2026-12-29T15:00:00Z");
	/** 03:30 UTC on the 30th is still the 29th in Guayaquil. */
	private static final Instant LATE = Instant.parse("2026-12-30T03:30:00Z");
	private static final Instant NEXT_DAY = Instant.parse("2026-12-30T15:00:00Z");
	private static final String REALM = "vengaveci";
	private static final Path REALM_EXPORT = Path.of("..", "..", "infra", "keycloak", "realm-export.json")
			.toAbsolutePath()
			.normalize();

	private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
			.withDatabaseName("analytics")
			.withUsername("analytics")
			.withPassword("analytics_test_password");

	private static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka-native:3.8.0");

	private static final GenericContainer<?> S3MOCK = new GenericContainer<>("adobe/s3mock:3.12.0")
			.withExposedPorts(9090);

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
	private static UUID pickedUpEvent;

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private S3Client s3;

	@AfterAll
	static void stopContainers() {
		for (GenericContainer<?> container : List.of(KEYCLOAK, S3MOCK, KAFKA, POSTGRES)) {
			if (container.isRunning()) {
				container.stop();
			}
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
		registry.add("analytics.events.retry.max-elapsed", () -> "1s");
		registry.add("S3_ENDPOINT", () -> "http://" + S3MOCK.getHost() + ":" + S3MOCK.getMappedPort(9090));
		registry.add("ANALYTICS_RAW_EVENTS_BUCKET", () -> BUCKET);
		registry.add("ANALYTICS_RAW_EVENTS_CREATE_BUCKET", () -> "true");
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

	private static String event(UUID eventId, String type, UUID tenant, Instant occurredAt, String payload) {
		return """
				{"eventId":"%s","eventType":"%s","schemaVersion":1,"occurredAt":"%s","tenantId":"%s",
				 "aggregateType":"Test","aggregateId":"%s","correlationId":"corr-it","causationId":null,
				 "producer":"integration-test","payload":%s}
				""".formatted(eventId, type, occurredAt, tenant, UUID.randomUUID(), payload);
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

	private int auditCount() {
		return jdbc.queryForObject("SELECT count(*) FROM audit_event", Integer.class);
	}

	private void awaitAudit(int expected) {
		long deadline = System.currentTimeMillis() + 30_000;
		while (System.currentTimeMillis() < deadline && auditCount() < expected) {
			sleep(250);
		}
		assertEquals(expected, auditCount());
	}

	private Response daily(String token, String from, String to) {
		return request(HttpMethod.GET, "/api/v1/analytics/daily?from=" + from + "&to=" + to + "&tenantId=" + TENANT_B,
				token, null, Map.of());
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> day(Response response, int index) {
		return ((List<Map<String, Object>>) response.body().get("days")).get(index);
	}

	@Test
	@Order(1)
	void eventsOfEveryProducerReachTheTrailOnce() {
		assertTrue(java.nio.file.Files.isRegularFile(REALM_EXPORT), "The realm export must exist.");
		UUID saleEvent = UUID.randomUUID();
		pickedUpEvent = UUID.randomUUID();
		send("sale.recorded.v1", TENANT_A, event(saleEvent, "SaleRecorded.v1", TENANT_A, AT, "{\"totalCents\":250}"));
		send("sale.recorded.v1", TENANT_A, event(UUID.randomUUID(), "SaleRecorded.v1", TENANT_A, LATE,
				"{\"totalCents\":400}"));
		send("sale.recorded.v1", TENANT_A, event(UUID.randomUUID(), "SaleRecorded.v1", TENANT_A, NEXT_DAY,
				"{\"totalCents\":100}"));
		send("waste.recorded.v1", TENANT_A, event(UUID.randomUUID(), "WasteRecorded.v1", TENANT_A, AT,
				"{\"items\":[{\"lineNumber\":1},{\"lineNumber\":2}]}"));
		send("promotion.published.v1", TENANT_A, event(UUID.randomUUID(), "PromotionPublished.v1", TENANT_A, AT,
				"{\"priceCents\":765}"));
		send("order.created.v1", TENANT_A, event(UUID.randomUUID(), "OrderCreated.v1", TENANT_A, AT,
				"{\"customerId\":\"kc-subject-1\",\"totalCents\":765}"));
		send("order.picked-up.v1", TENANT_A, event(pickedUpEvent, "OrderPickedUp.v1", TENANT_A, AT,
				"{\"customerId\":\"kc-subject-1\",\"totalCents\":765}"));
		send("order.status-changed.v1", TENANT_A, event(UUID.randomUUID(), "OrderStatusChanged.v1", TENANT_A, AT,
				"{\"fromStatus\":\"CREATED\",\"toStatus\":\"CANCELLED\"}"));
		send("order.status-changed.v1", TENANT_A, event(UUID.randomUUID(), "OrderStatusChanged.v1", TENANT_A, AT,
				"{\"fromStatus\":\"CREATED\",\"toStatus\":\"CONFIRMED\"}"));
		send("stock.received.v1", TENANT_A, event(UUID.randomUUID(), "StockReceived.v1", TENANT_A, AT,
				"{\"lotId\":\"l-1\"}"));
		send("sale.recorded.v1", TENANT_B, event(UUID.randomUUID(), "SaleRecorded.v1", TENANT_B, AT,
				"{\"totalCents\":9900}"));
		send("sale.recorded.v1", TENANT_A, event(saleEvent, "SaleRecorded.v1", TENANT_A, AT, "{\"totalCents\":250}"));
		send("sale.recorded.v1", TENANT_A, "{\"eventType\":\"SaleRecorded.v1\",\"schemaVersion\":1}");

		awaitAudit(11);
		readTopic("sale.recorded.v1.dlq", 1);
		sleep(1_000);
		assertEquals(11, auditCount(), "A redelivered event adds nothing.");
		String stored = jdbc.queryForObject("SELECT envelope::text FROM audit_event WHERE event_id = ?", String.class,
				pickedUpEvent);
		assertFalse(stored.contains("kc-subject-1"), "The customer id is not kept.");
	}

	@Test
	@Order(2)
	void theRawArchiveHasOneObjectPerEventPartitionedForAthena() {
		List<String> keys = s3.listObjectsV2(request -> request.bucket(BUCKET).prefix("raw-events/")).contents()
				.stream().map(S3Object::key).toList();
		assertEquals(11, keys.size());
		assertTrue(keys.stream().allMatch(key -> key.matches(
				"raw-events/event_date=\\d{4}-\\d{2}-\\d{2}/tenant_hash=[0-9a-f]{16}/event_type=[A-Za-z]+\\.v1/[0-9a-f-]{36}\\.json")));
		assertTrue(keys.stream().noneMatch(key -> key.contains(TENANT_A.toString())));
		String pickedUp = keys.stream().filter(key -> key.endsWith(pickedUpEvent + ".json")).findFirst().orElseThrow();
		assertTrue(pickedUp.startsWith("raw-events/event_date=2026-12-29/"));
		String body = s3.getObjectAsBytes(request -> request.bucket(BUCKET).key(pickedUp)).asUtf8String();
		assertTrue(body.endsWith("\n") && body.indexOf('\n') == body.length() - 1, "One JSON line per object.");
		assertFalse(body.contains("kc-subject-1"));
		assertEquals(1, keys.stream().filter(key -> key.contains("event_date=2026-12-30")).count());
	}

	@Test
	@Order(3)
	void anOwnerSeesTheIndicatorsOfTheirOwnTenantByGuayaquilDay() {
		Response a = daily(ownerAToken, "2026-12-29", "2026-12-30");
		assertEquals(HttpStatus.OK, a.status(), String.valueOf(a.body()));
		Map<String, Object> first = day(a, 0);
		assertEquals("2026-12-29", first.get("date"));
		assertEquals(2, first.get("salesCount"), "The 22:30 sale counts on the 29th.");
		assertEquals(650, first.get("salesTotalCents"));
		assertEquals(1, first.get("wasteRecords"));
		assertEquals(2, first.get("wasteLines"));
		assertEquals(1, first.get("ordersCreated"));
		assertEquals(1, first.get("ordersPickedUp"));
		assertEquals(765, first.get("ordersPickedUpTotalCents"));
		assertEquals(1, first.get("ordersCancelled"));
		assertEquals(1, first.get("promotionsPublished"));
		assertEquals(1, day(a, 1).get("salesCount"));
		assertEquals(750, ((Map<?, ?>) a.body().get("totals")).get("salesTotalCents"));

		Response b = daily(ownerBToken, "2026-12-29", "2026-12-29");
		assertEquals(9900, day(b, 0).get("salesTotalCents"));
		assertEquals(0, day(b, 0).get("wasteRecords"));
	}

	@Test
	@Order(4)
	void theAuditTrailIsPagedAndBelongsToTheTenant() {
		Response firstPage = request(HttpMethod.GET, "/api/v1/audit/events?limit=4", ownerAToken, null, Map.of());
		assertEquals(4, items(firstPage).size());
		assertNotNull(firstPage.body().get("nextCursor"));
		Response rest = request(HttpMethod.GET, "/api/v1/audit/events?limit=50&cursor="
				+ firstPage.body().get("nextCursor"), ownerAToken, null, Map.of());
		assertEquals(6, items(rest).size());
		assertNull(rest.body().get("nextCursor"));
		assertFalse(items(rest).get(0).containsKey("envelope"));

		Response sales = request(HttpMethod.GET, "/api/v1/audit/events?eventType=SaleRecorded.v1", ownerBToken, null,
				Map.of());
		assertEquals(1, items(sales).size());
		assertEquals("corr-it", items(sales).get(0).get("correlationId"));
	}

	@Test
	@Order(5)
	void aRebuildFromTheTrailRestoresTheReadModel() {
		jdbc.update("UPDATE daily_metric SET sales_count = 999, sales_total_cents = 1 WHERE tenant_id = ?", TENANT_A);
		jdbc.update("INSERT INTO daily_metric VALUES (?, DATE '2026-12-01', 5, 5, 0, 0, 0, 0, 0, 0, 0, now())",
				TENANT_A);

		Response rebuilt = request(HttpMethod.POST, "/api/v1/analytics/rebuild", ownerAToken, null, Map.of());
		assertEquals(HttpStatus.OK, rebuilt.status());
		assertEquals(2, rebuilt.body().get("days"));

		Response a = daily(ownerAToken, "2026-12-01", "2026-12-30");
		assertEquals(0, day(a, 0).get("salesCount"), "A day with no events is gone after the rebuild.");
		assertEquals(650, day(a, 28).get("salesTotalCents"));
		assertEquals(9900, day(daily(ownerBToken, "2026-12-29", "2026-12-29"), 0).get("salesTotalCents"),
				"Another tenant's model is untouched.");
	}

	@Test
	@Order(6)
	void otherRolesMissingTenantAndWrongAudienceAreRejected() {
		for (String token : List.of(cashierToken, customerToken, adminSaasToken, noRoleToken, noTenantToken)) {
			assertEquals(HttpStatus.FORBIDDEN, daily(token, "2026-12-29", "2026-12-29").status());
			assertEquals(HttpStatus.FORBIDDEN,
					request(HttpMethod.GET, "/api/v1/audit/events", token, null, Map.of()).status());
			assertEquals(HttpStatus.FORBIDDEN,
					request(HttpMethod.POST, "/api/v1/analytics/rebuild", token, null, Map.of()).status());
		}
		assertEquals(HttpStatus.UNAUTHORIZED, daily(malformedTenantToken, "2026-12-29", "2026-12-29").status());
		assertEquals(HttpStatus.UNAUTHORIZED, daily(wrongAudienceToken, "2026-12-29", "2026-12-29").status());
		Response anonymous = daily(null, "2026-12-29", "2026-12-29");
		assertEquals(HttpStatus.UNAUTHORIZED, anonymous.status());
		assertErrorShape(anonymous.body());
	}

	@Test
	@Order(7)
	@ExtendWith(OutputCaptureExtension.class)
	void serviceDoesNotLogBearerTokensOrClientSecret(CapturedOutput output) {
		daily(ownerAToken, "2026-12-29", "2026-12-29");
		assertFalse(output.getAll().contains(ownerAToken));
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
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/openapi/analytics-audit.yaml"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, contract.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(contract.body().startsWith("openapi: 3"));
		java.net.http.HttpResponse<String> config = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/v3/api-docs/swagger-config"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, config.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(config.body().contains("/openapi/analytics-audit.yaml"));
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
			throw new IllegalStateException("Could not call the running analytics-audit service.", exception);
		}
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> items(Response response) {
		return (List<Map<String, Object>>) response.body().get("items");
	}

	private static List<ConsumerRecord<String, String>> readTopic(String topic, int expected) {
		Map<String, Object> config = Map.of(
				ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
				ConsumerConfig.GROUP_ID_CONFIG, "analytics-it-" + UUID.randomUUID(),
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
