package com.vengaveci.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import com.fasterxml.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(OrderAnnotation.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CatalogIntegrationTests {

	private static final String KEYCLOAK_VERSION = "24.0.5";
	private static final String ADMIN_USERNAME = "test-admin";
	private static final String ADMIN_PASSWORD = "test-admin-password";
	private static final String CLIENT_ID = "visual-catalog-integration-tests";
	private static final String CLIENT_SECRET = UUID.randomUUID().toString();
	private static final String WRONG_AUDIENCE_CLIENT_ID = "visual-catalog-wrong-audience-tests";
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
			.withDatabaseName("visual_catalog")
			.withUsername("visual_catalog")
			.withPassword("visual_catalog_test_password");

	/** Mosquitto for the POS product changes (requirement 15); anonymous only inside the test. */
	private static final GenericContainer<?> MOSQUITTO = new GenericContainer<>("eclipse-mosquitto:2.0.20")
			.withCopyToContainer(
					org.testcontainers.images.builder.Transferable.of("listener 1883\nallow_anonymous true\n"),
					"/mosquitto/config/mosquitto.conf")
			.withExposedPorts(1883);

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
	private static UUID riceProductId;

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@AfterAll
	static void stopContainers() {
		if (MOSQUITTO.isRunning()) {
			MOSQUITTO.stop();
		}
		if (KEYCLOAK.isRunning()) {
			KEYCLOAK.stop();
		}
		if (POSTGRES.isRunning()) {
			POSTGRES.stop();
		}
	}

	@DynamicPropertySource
	static void configureProperties(DynamicPropertyRegistry registry) {
		POSTGRES.start();
		KEYCLOAK.start();
		issuerUri = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080) + "/realms/" + REALM;

		MOSQUITTO.start();
		registry.add("CATALOG_MQTT_ENABLED", () -> "true");
		registry.add("MQTT_BROKER_URL", () -> "tcp://" + MOSQUITTO.getHost() + ":" + MOSQUITTO.getMappedPort(1883));
		registry.add("DB_URL", POSTGRES::getJdbcUrl);
		registry.add("DB_USERNAME", POSTGRES::getUsername);
		registry.add("DB_PASSWORD", POSTGRES::getPassword);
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

	private static final String PRODUCTS = "/api/v1/catalog/products";
	private static final String RICE_TEMPLATE_ID = "b68c2d56-be27-569d-8200-79bffdc21124";

	@Test
	@Order(1)
	void ownerBrowsesTemplatesCreatesUpdatesPublishesAndWithdrawsProducts() {
		assertTrue(java.nio.file.Files.isRegularFile(REALM_EXPORT), "The realm export must exist.");
		assertEquals(TENANT_A.toString(), tokenClaims(ownerAToken).get("tenant_id"));

		ResponseEntity<Map<String, Object>> categories =
				request(HttpMethod.GET, "/api/v1/catalog/categories", ownerAToken, null, mapType());
		assertEquals(HttpStatus.OK, categories.getStatusCode());
		assertEquals(
				List.of("FRUITS_VEGETABLES", "GROCERIES", "BAKERY", "DAIRY", "BEVERAGES", "HARDWARE"),
				items(categories).stream().map(category -> category.get("code")).toList());

		ResponseEntity<Map<String, Object>> groceries = request(
				HttpMethod.GET, "/api/v1/catalog/templates?categoryCode=GROCERIES", ownerAToken, null, mapType());
		assertEquals(HttpStatus.OK, groceries.getStatusCode());
		assertTrue(items(groceries).stream().allMatch(template -> "GROCERIES".equals(template.get("categoryCode"))));
		assertTrue(items(groceries).stream().anyMatch(template -> RICE_TEMPLATE_ID.equals(template.get("templateId"))));
		assertFalse(items(groceries).get(0).containsKey("priceCents"), "Templates carry no price.");

		ResponseEntity<Map<String, Object>> rice = request(
				HttpMethod.POST,
				PRODUCTS,
				ownerAToken,
				Map.of("templateId", RICE_TEMPLATE_ID, "priceCents", 125, "tenantId", TENANT_B.toString()),
				mapType());
		assertEquals(HttpStatus.CREATED, rice.getStatusCode(), String.valueOf(rice.getBody()));
		assertEquals(TENANT_A.toString(), rice.getBody().get("tenantId"));
		assertEquals(RICE_TEMPLATE_ID, rice.getBody().get("templateId"));
		assertEquals("Arroz", rice.getBody().get("name"));
		assertEquals("GROCERIES", rice.getBody().get("categoryCode"));
		assertEquals("PACKAGE", rice.getBody().get("unitOfMeasure"));
		assertEquals(125, rice.getBody().get("priceCents"));
		assertEquals("DRAFT", rice.getBody().get("status"));
		riceProductId = UUID.fromString((String) rice.getBody().get("productId"));

		ResponseEntity<Map<String, Object>> bread = request(
				HttpMethod.POST,
				PRODUCTS,
				ownerAToken,
				Map.of("categoryCode", "BAKERY", "name", "Pan de yuca", "unitOfMeasure", "UNIT", "priceCents", 25),
				mapType());
		assertEquals(HttpStatus.CREATED, bread.getStatusCode(), String.valueOf(bread.getBody()));
		assertTrue(bread.getBody().containsKey("templateId"));
		assertEquals(null, bread.getBody().get("templateId"));

		ResponseEntity<Map<String, Object>> patched = request(
				HttpMethod.PATCH, PRODUCTS + "/" + riceProductId, ownerAToken, Map.of("priceCents", 130), mapType());
		assertEquals(HttpStatus.OK, patched.getStatusCode());
		assertEquals(130, patched.getBody().get("priceCents"));
		assertEquals("Arroz", patched.getBody().get("name"));

		ResponseEntity<Map<String, Object>> published = request(
				HttpMethod.POST, PRODUCTS + "/" + riceProductId + "/publication", ownerAToken, null, mapType());
		assertEquals(HttpStatus.OK, published.getStatusCode());
		assertEquals(Map.of("productId", riceProductId.toString(), "status", "PUBLISHED"), published.getBody());

		ResponseEntity<Map<String, Object>> publishedOnly =
				request(HttpMethod.GET, PRODUCTS + "?status=PUBLISHED", ownerAToken, null, mapType());
		assertEquals(List.of("Arroz"), items(publishedOnly).stream().map(product -> product.get("name")).toList());
		ResponseEntity<Map<String, Object>> all = request(HttpMethod.GET, PRODUCTS, ownerAToken, null, mapType());
		assertEquals(
				List.of("Arroz", "Pan de yuca"),
				items(all).stream().map(product -> product.get("name")).toList());

		String breadId = (String) bread.getBody().get("productId");
		assertEquals(HttpStatus.OK, request(
				HttpMethod.POST, PRODUCTS + "/" + breadId + "/publication", ownerAToken, null, mapType())
				.getStatusCode());
		ResponseEntity<Map<String, Object>> withdrawn = request(
				HttpMethod.POST, PRODUCTS + "/" + breadId + "/withdrawal", ownerAToken, null, mapType());
		assertEquals(HttpStatus.OK, withdrawn.getStatusCode());
		assertEquals("DRAFT", withdrawn.getBody().get("status"));
	}

	@Test
	@Order(2)
	void conflictsAndReferenceErrorsUseTheirOwnCodes() {
		ResponseEntity<Map<String, Object>> sameTemplate = request(
				HttpMethod.POST, PRODUCTS, ownerAToken,
				Map.of("templateId", RICE_TEMPLATE_ID, "name", "Arroz de nuevo", "priceCents", 99), mapType());
		assertEquals(HttpStatus.CONFLICT, sameTemplate.getStatusCode());
		assertEquals("PRODUCT_ALREADY_EXISTS", sameTemplate.getBody().get("code"));

		ResponseEntity<Map<String, Object>> sameName = request(
				HttpMethod.POST, PRODUCTS, ownerAToken,
				Map.of("categoryCode", "GROCERIES", "name", "ARROZ", "unitOfMeasure", "UNIT", "priceCents", 99),
				mapType());
		assertEquals(HttpStatus.CONFLICT, sameName.getStatusCode());
		assertEquals("PRODUCT_ALREADY_EXISTS", sameName.getBody().get("code"));

		ResponseEntity<Map<String, Object>> unknownTemplate = request(
				HttpMethod.POST, PRODUCTS, ownerAToken,
				Map.of("templateId", UUID.randomUUID().toString(), "priceCents", 99), mapType());
		assertEquals(HttpStatus.UNPROCESSABLE_ENTITY.value(), unknownTemplate.getStatusCode().value());
		assertEquals("REFERENCE_NOT_FOUND", unknownTemplate.getBody().get("code"));
		assertEquals(List.of("templateId"), unknownTemplate.getBody().get("details"));

		ResponseEntity<Map<String, Object>> unknownCategory = request(
				HttpMethod.POST, PRODUCTS, ownerAToken,
				Map.of("categoryCode", "TOYS", "name", "Trompo", "unitOfMeasure", "UNIT", "priceCents", 99),
				mapType());
		assertEquals(HttpStatus.UNPROCESSABLE_ENTITY.value(), unknownCategory.getStatusCode().value());
		assertEquals(List.of("categoryCode"), unknownCategory.getBody().get("details"));

		ResponseEntity<Map<String, Object>> free = request(
				HttpMethod.POST, PRODUCTS, ownerAToken,
				Map.of("categoryCode", "BEVERAGES", "name", "Muestra gratis", "unitOfMeasure", "UNIT", "priceCents", 0),
				mapType());
		assertEquals(HttpStatus.CREATED, free.getStatusCode());
		ResponseEntity<Map<String, Object>> notReady = request(
				HttpMethod.POST, PRODUCTS + "/" + free.getBody().get("productId") + "/publication",
				ownerAToken, null, mapType());
		assertEquals(HttpStatus.UNPROCESSABLE_ENTITY.value(), notReady.getStatusCode().value());
		assertEquals("PRODUCT_NOT_READY", notReady.getBody().get("code"));

		ResponseEntity<Map<String, Object>> again = request(
				HttpMethod.POST, PRODUCTS + "/" + riceProductId + "/publication", ownerAToken, null, mapType());
		assertEquals(HttpStatus.CONFLICT, again.getStatusCode());
		assertEquals("INVALID_STATE_TRANSITION", again.getBody().get("code"));
		assertErrorShape(again.getBody());
	}

	@Test
	@Order(3)
	void cashierReadsTheTenantsCatalogButCannotChangeIt() {
		assertEquals(HttpStatus.OK,
				request(HttpMethod.GET, "/api/v1/catalog/categories", cashierToken, null, mapType()).getStatusCode());
		ResponseEntity<Map<String, Object>> list = request(HttpMethod.GET, PRODUCTS, cashierToken, null, mapType());
		assertEquals(HttpStatus.OK, list.getStatusCode());
		assertTrue(items(list).stream().allMatch(product -> TENANT_A.toString().equals(product.get("tenantId"))));
		assertEquals(HttpStatus.OK, request(
				HttpMethod.GET, PRODUCTS + "/" + riceProductId, cashierToken, null, mapType()).getStatusCode());

		Map<String, Object> riceBefore = productRow(riceProductId);
		for (ApiCall call : ownerOnlyRoutes()) {
			ResponseEntity<Map<String, Object>> response =
					request(call.method(), call.path(), cashierToken, call.body(), mapType());
			assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode(), call.method() + " " + call.path());
			assertEquals("FORBIDDEN", response.getBody().get("code"));
		}
		assertEquals(riceBefore, productRow(riceProductId));
	}

	@Test
	@Order(4)
	void productOfTenantA_isNotReachable_withTenantBToken_andEachAttemptIsAudited() {
		ResponseEntity<Map<String, Object>> tenantBList = request(HttpMethod.GET, PRODUCTS, ownerBToken, null, mapType());
		assertEquals(HttpStatus.OK, tenantBList.getStatusCode());
		assertEquals(List.of(), items(tenantBList));

		String itemPath = PRODUCTS + "/" + riceProductId;
		Map<String, ApiCall> callsByOperation = Map.of(
				"READ_PRODUCT", new ApiCall(HttpMethod.GET, itemPath, null),
				"UPDATE_PRODUCT", new ApiCall(HttpMethod.PATCH, itemPath, Map.of("priceCents", 1)),
				"PUBLISH_PRODUCT", new ApiCall(HttpMethod.POST, itemPath + "/publication", null),
				"WITHDRAW_PRODUCT", new ApiCall(HttpMethod.POST, itemPath + "/withdrawal", null));
		Map<String, Object> before = productRow(riceProductId);

		callsByOperation.forEach((operation, call) -> {
			ResponseEntity<Map<String, Object>> response =
					request(call.method(), call.path(), ownerBToken, call.body(), mapType());
			assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode(), operation);
			assertEquals("FORBIDDEN", response.getBody().get("code"));
			assertErrorShape(response.getBody());

			List<Map<String, Object>> records = jdbcTemplate.queryForList(
					"SELECT * FROM catalog_access_audit WHERE correlation_id = ?",
					response.getBody().get("correlationId"));
			assertEquals(1, records.size(), operation);
			Map<String, Object> record = records.get(0);
			assertEquals(
					Set.of("id", "actor_subject", "token_tenant_id", "resource_tenant_id",
							"product_id", "operation", "correlation_id", "occurred_at"),
					record.keySet(),
					"The record must not carry product content.");
			assertEquals(tokenClaims(ownerBToken).get("sub"), record.get("actor_subject"));
			assertEquals(TENANT_B, record.get("token_tenant_id"));
			assertEquals(TENANT_A, record.get("resource_tenant_id"));
			assertEquals(riceProductId, record.get("product_id"));
			assertEquals(operation, record.get("operation"));
		});

		assertEquals(before, productRow(riceProductId));

		// Tenant B can adopt the same template: products are per tenant.
		ResponseEntity<Map<String, Object>> tenantBRice = request(
				HttpMethod.POST, PRODUCTS, ownerBToken, Map.of("templateId", RICE_TEMPLATE_ID, "priceCents", 140),
				mapType());
		assertEquals(HttpStatus.CREATED, tenantBRice.getStatusCode());
		assertEquals(TENANT_B.toString(), tenantBRice.getBody().get("tenantId"));
	}

	@Test
	@Order(5)
	void missingProductIsNotFoundAndIsNotAudited() {
		int auditsBefore = auditCount();
		ResponseEntity<Map<String, Object>> missing =
				request(HttpMethod.GET, PRODUCTS + "/" + UUID.randomUUID(), ownerAToken, null, mapType());
		assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
		assertEquals("NOT_FOUND", missing.getBody().get("code"));
		assertErrorShape(missing.getBody());
		assertEquals(auditsBefore, auditCount());
	}

	@Test
	@Order(5)
	void tenantInRequestBodyIsIgnoredOnUpdate() {
		ResponseEntity<Map<String, Object>> patched = request(
				HttpMethod.PATCH, PRODUCTS + "/" + riceProductId, ownerAToken,
				Map.of("description", "Funda de 1 kg", "tenantId", TENANT_B.toString()), mapType());
		assertEquals(HttpStatus.OK, patched.getStatusCode());
		assertEquals(TENANT_A, productRow(riceProductId).get("tenant_id"));
	}

	@Test
	@Order(6)
	void ownerTokenWithoutTenantIsForbiddenAndWithMalformedTenantIsUnauthorized() {
		assertFalse(tokenClaims(noTenantToken).containsKey("tenant_id"));
		for (ApiCall call : allRoutes()) {
			assertEquals(
					HttpStatus.FORBIDDEN,
					request(call.method(), call.path(), noTenantToken, call.body(), mapType()).getStatusCode(),
					call.method() + " " + call.path());
			assertEquals(
					HttpStatus.UNAUTHORIZED,
					request(call.method(), call.path(), malformedTenantToken, call.body(), mapType())
							.getStatusCode(),
					call.method() + " " + call.path());
		}
	}

	@Test
	@Order(7)
	void adminSaasCustomerAndNoRoleAreForbiddenEverywhere() {
		Map<String, Object> before = productRow(riceProductId);
		int productsBefore = productCount(TENANT_A);
		assertEquals(Set.of("ADMIN_SAAS", "CUSTOMER", "no role"), forbiddenTokens.keySet());
		forbiddenTokens.forEach((role, token) -> {
			for (ApiCall call : allRoutes()) {
				String description = role + ": " + call.method() + " " + call.path();
				ResponseEntity<Map<String, Object>> response =
						request(call.method(), call.path(), token, call.body(), mapType());
				assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode(), description);
				assertEquals("FORBIDDEN", response.getBody().get("code"), description);
			}
		});
		assertEquals(before, productRow(riceProductId));
		assertEquals(productsBefore, productCount(TENANT_A));
	}

	@Test
	@Order(8)
	void unauthenticatedAndWrongAudienceTokensAreUnauthorizedWithSharedShape() {
		for (ApiCall call : allRoutes()) {
			ResponseEntity<Map<String, Object>> unauthenticated =
					request(call.method(), call.path(), null, call.body(), mapType());
			assertEquals(HttpStatus.UNAUTHORIZED, unauthenticated.getStatusCode(), call.method() + " " + call.path());
			assertEquals("UNAUTHORIZED", unauthenticated.getBody().get("code"));
			assertErrorShape(unauthenticated.getBody());
		}
		ResponseEntity<Map<String, Object>> wrongAudience =
				request(HttpMethod.GET, PRODUCTS, wrongAudienceToken, null, mapType());
		assertEquals(HttpStatus.UNAUTHORIZED, wrongAudience.getStatusCode());
		assertErrorShape(wrongAudience.getBody());
	}

	@Test
	@Order(9)
	void invalidRequestReturnsFieldValidationError() {
		ResponseEntity<Map<String, Object>> response = request(
				HttpMethod.PATCH, PRODUCTS + "/" + riceProductId, ownerAToken,
				Map.of("name", "a".repeat(121), "priceCents", -5), mapType());
		assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
		assertEquals("VALIDATION_ERROR", response.getBody().get("code"));
		assertEquals(List.of("name", "priceCents"), response.getBody().get("details"));
		assertErrorShape(response.getBody());
	}

	@Test
	@Order(10)
	@ExtendWith(OutputCaptureExtension.class)
	void serviceDoesNotLogBearerTokensOrClientSecret(CapturedOutput output) {
		request(HttpMethod.GET, PRODUCTS + "/" + riceProductId, ownerAToken, null, mapType());
		assertFalse(output.getAll().contains(ownerAToken));
		assertFalse(output.getAll().contains(CLIENT_SECRET));
	}

	@Test
	@Order(11)
	void readinessRequiresDatabaseAndLivenessRemainsHealthy() {
		assertEquals(HttpStatus.OK,
				request(HttpMethod.GET, "/actuator/health/readiness", null, null, mapType()).getStatusCode());
		POSTGRES.stop();
		assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
				request(HttpMethod.GET, "/actuator/health/readiness", null, null, mapType()).getStatusCode());
		assertEquals(HttpStatus.OK,
				request(HttpMethod.GET, "/actuator/health/liveness", null, null, mapType()).getStatusCode());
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

	private ResponseEntity<Map<String, Object>> request(
			HttpMethod method,
			String path,
			String token,
			Object body,
			ParameterizedTypeReference<Map<String, Object>> responseType) {
		try {
			HttpRequest.Builder builder = HttpRequest.newBuilder()
					.uri(URI.create("http://localhost:" + port + path))
					.header("Content-Type", MediaType.APPLICATION_JSON_VALUE);
			if (token != null) {
				builder.header("Authorization", "Bearer " + token);
			}
			HttpRequest.BodyPublisher requestBody = body == null
					? HttpRequest.BodyPublishers.noBody()
					: HttpRequest.BodyPublishers.ofString(OBJECT_MAPPER.writeValueAsString(body));
			HttpRequest request = builder.method(method.name(), requestBody).build();
			HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
			Map<String, Object> responseBody = response.body().isBlank()
					? Map.of()
					: OBJECT_MAPPER.readValue(response.body(), Map.class);
			return ResponseEntity.status(response.statusCode()).body(responseBody);
		} catch (IOException | InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Could not call the running visual-catalog service.", exception);
		}
	}
	private static ParameterizedTypeReference<Map<String, Object>> mapType() {
		return new ParameterizedTypeReference<>() {
		};
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> items(ResponseEntity<Map<String, Object>> response) {
		return (List<Map<String, Object>>) response.getBody().get("items");
	}

	private Map<String, Object> productRow(UUID productId) {
		return jdbcTemplate.queryForMap("SELECT * FROM product WHERE id = ?", productId);
	}

	private int productCount(UUID tenantId) {
		return jdbcTemplate.queryForObject(
				"SELECT count(*) FROM product WHERE tenant_id = ?", Integer.class, tenantId);
	}

	private int auditCount() {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM catalog_access_audit", Integer.class);
	}

	private List<ApiCall> ownerOnlyRoutes() {
		String itemPath = PRODUCTS + "/" + riceProductId;
		return List.of(
				new ApiCall(HttpMethod.GET, "/api/v1/catalog/templates", null),
				new ApiCall(HttpMethod.POST, PRODUCTS, Map.of(
						"categoryCode", "BAKERY", "name", "No autorizado", "unitOfMeasure", "UNIT", "priceCents", 1)),
				new ApiCall(HttpMethod.PATCH, itemPath, Map.of("priceCents", 1)),
				new ApiCall(HttpMethod.POST, itemPath + "/publication", null),
				new ApiCall(HttpMethod.POST, itemPath + "/withdrawal", null));
	}

	private List<ApiCall> allRoutes() {
		List<ApiCall> routes = new ArrayList<>(ownerOnlyRoutes());
		routes.add(new ApiCall(HttpMethod.GET, "/api/v1/catalog/categories", null));
		routes.add(new ApiCall(HttpMethod.GET, PRODUCTS, null));
		routes.add(new ApiCall(HttpMethod.GET, PRODUCTS + "/" + riceProductId, null));
		return routes;
	}

	private static void assertErrorShape(Map<String, Object> body) {
		assertNotNull(body);
		assertTrue(body.keySet().containsAll(List.of("code", "message", "details", "correlationId", "timestamp")));
		assertTrue(body.get("details") instanceof List<?>);
	}

	private record ApiCall(HttpMethod method, String path, Object body) {
	}

	@Test
	@Order(12)
	void posTerminalsGetTheLatestStateOfEachProductOnSaleOverMqtt() throws Exception {
		String broker = "tcp://" + MOSQUITTO.getHost() + ":" + MOSQUITTO.getMappedPort(1883);
		java.util.Map<String, Map<String, Object>> tenantA = retained(broker, TENANT_A);
		Map<String, Object> rice = tenantA.get(riceProductId.toString());
		assertNotNull(rice, "The published rice reached its tenant's topic.");
		assertEquals("PRODUCT_PUBLISHED", rice.get("type"));
		assertEquals(130, rice.get("priceCents"));
		assertEquals("PUBLISHED", rice.get("status"));
		assertEquals(TENANT_A.toString(), rice.get("tenantId"));
		assertTrue(tenantA.values().stream().anyMatch(message -> "PRODUCT_WITHDRAWN".equals(message.get("type"))),
				"The withdrawn bread is retained as withdrawn.");
		assertTrue(tenantA.values().stream().allMatch(message -> TENANT_A.toString().equals(message.get("tenantId"))));
		assertTrue(retained(broker, TENANT_B).values().stream()
				.noneMatch(message -> TENANT_A.toString().equals(message.get("tenantId"))),
				"Tenant A products never reach tenant B's topic.");
	}

	@SuppressWarnings("unchecked")
	private static java.util.Map<String, Map<String, Object>> retained(String broker, UUID tenant) throws Exception {
		java.util.Map<String, Map<String, Object>> messages = new java.util.concurrent.ConcurrentHashMap<>();
		org.eclipse.paho.client.mqttv3.MqttClient client = new org.eclipse.paho.client.mqttv3.MqttClient(
				broker, "pos-test-" + UUID.randomUUID(), new org.eclipse.paho.client.mqttv3.persist.MemoryPersistence());
		client.connect();
		try {
			client.subscribe("vengaveci/tenants/" + tenant + "/catalog/products/+", 1, (topic, message) -> messages.put(
					topic.substring(topic.lastIndexOf('/') + 1),
					OBJECT_MAPPER.readValue(message.getPayload(), Map.class)));
			Thread.sleep(1_500);
		} finally {
			client.disconnect();
			client.close();
		}
		return messages;
	}
}
