package com.vengaveci.store;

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
class StoreIntegrationTests {

	private static final String KEYCLOAK_VERSION = "24.0.5";
	private static final String ADMIN_USERNAME = "test-admin";
	private static final String ADMIN_PASSWORD = "test-admin-password";
	private static final String CLIENT_ID = "store-config-integration-tests";
	private static final String CLIENT_SECRET = UUID.randomUUID().toString();
	private static final String WRONG_AUDIENCE_CLIENT_ID = "store-config-wrong-audience-tests";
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
			.withDatabaseName("store_config")
			.withUsername("store_config")
			.withPassword("store_config_test_password");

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
	private static UUID createdStoreId;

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
	}

	@DynamicPropertySource
	static void configureProperties(DynamicPropertyRegistry registry) {
		POSTGRES.start();
		KEYCLOAK.start();
		issuerUri = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080) + "/realms/" + REALM;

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

	@Test
	@Order(1)
	void ownerCanCreateReadUpdateAndActivateStore() throws Exception {
		assertTrue(java.nio.file.Files.isRegularFile(REALM_EXPORT), "The realm export must exist.");
		assertNotNull(ownerAToken, "Owner A token fixture was not initialized.");
		assertNotNull(ownerBToken, "Owner B token fixture was not initialized.");
		assertNotNull(wrongAudienceToken, "Wrong-audience token fixture was not initialized.");
		Map<?, ?> ownerClaims = tokenClaims(ownerAToken);
		assertEquals(TENANT_A.toString(), ownerClaims.get("tenant_id"));
		assertTrue(((List<?>) ((Map<?, ?>) ownerClaims.get("realm_access")).get("roles")).contains("OWNER"));
		ResponseEntity<Map<String, Object>> created = request(
				HttpMethod.POST,
				"/api/v1/owner/stores",
				ownerAToken,
				Map.of(
						"commercialName", "Tienda Centro",
						"city", "Quito",
						"neighborhood", "Centro",
						"openingHours", "Monday-Friday 09:00-17:00",
						"tenantId", TENANT_B.toString()),
				mapType());

		assertEquals(HttpStatus.CREATED.value(), created.getStatusCode().value(), created.getBody().toString());
		Map<String, Object> createdBody = created.getBody();
		assertNotNull(createdBody);
		assertEquals(TENANT_A.toString(), createdBody.get("tenantId"));
		assertEquals("DRAFT", createdBody.get("status"));
		assertEquals(Boolean.FALSE, createdBody.get("pickupEnabled"));
		createdStoreId = UUID.fromString((String) createdBody.get("storeId"));

		ResponseEntity<Map<String, Object>> fetched = request(
				HttpMethod.GET,
				"/api/v1/owner/stores/" + createdStoreId,
				ownerAToken,
				null,
				mapType());
		assertEquals(HttpStatus.OK, fetched.getStatusCode());
		assertEquals("Tienda Centro", fetched.getBody().get("commercialName"));

		ResponseEntity<Map<String, Object>> patched = request(
				HttpMethod.PATCH,
				"/api/v1/owner/stores/" + createdStoreId,
				ownerAToken,
				Map.of("commercialName", "Tienda Centro Actualizada"),
				mapType());
		assertEquals(HttpStatus.OK, patched.getStatusCode());
		assertEquals("Quito", patched.getBody().get("city"));
		assertEquals("Tienda Centro Actualizada", patched.getBody().get("commercialName"));
		assertEquals("DRAFT", patched.getBody().get("status"));

		ResponseEntity<Map<String, Object>> activated = request(
				HttpMethod.POST,
				"/api/v1/owner/stores/" + createdStoreId + "/activation",
				ownerAToken,
				null,
				mapType());
		assertEquals(HttpStatus.OK, activated.getStatusCode());
		assertEquals("ACTIVE", activated.getBody().get("status"));

		ResponseEntity<Map<String, Object>> patchedActive = request(
				HttpMethod.PATCH,
				"/api/v1/owner/stores/" + createdStoreId,
				ownerAToken,
				Map.of("neighborhood", "La Floresta"),
				mapType());
		assertEquals(HttpStatus.OK, patchedActive.getStatusCode());
		assertEquals("ACTIVE", patchedActive.getBody().get("status"));
		assertEquals("La Floresta", patchedActive.getBody().get("neighborhood"));
	}

	@Test
	@Order(2)
	void activationRejectsStoreMissingRequiredCommercialFields() {
		ResponseEntity<Map<String, Object>> created = request(
				HttpMethod.POST,
				"/api/v1/owner/stores",
				ownerAToken,
				Map.of(
						"commercialName", "Tienda Sin Ciudad",
						"city", "",
						"neighborhood", "",
						"openingHours", ""),
				mapType());
		assertEquals(HttpStatus.CREATED, created.getStatusCode());
		String storeId = (String) created.getBody().get("storeId");

		ResponseEntity<Map<String, Object>> activation = request(
				HttpMethod.POST,
				"/api/v1/owner/stores/" + storeId + "/activation",
				ownerAToken,
				null,
				mapType());
		assertEquals(HttpStatus.UNPROCESSABLE_ENTITY.value(), activation.getStatusCode().value());
		assertEquals("STORE_NOT_READY", activation.getBody().get("code"));
		assertErrorShape(activation.getBody());
	}

	@Test
	@Order(3)
	void repeatedActivationReturnsConflict() {
		ResponseEntity<Map<String, Object>> activation = request(
				HttpMethod.POST,
				"/api/v1/owner/stores/" + createdStoreId + "/activation",
				ownerAToken,
				null,
				mapType());
		assertEquals(HttpStatus.CONFLICT, activation.getStatusCode());
		assertEquals("INVALID_STATE_TRANSITION", activation.getBody().get("code"));
		assertErrorShape(activation.getBody());
	}

	@Test
	@Order(4)
	void storeOfTenantA_isNotReachable_withTenantBToken_onAnyStoreRoute() {
		String itemPath = "/api/v1/owner/stores/" + createdStoreId;
		String draftStoreId = (String) request(
				HttpMethod.POST,
				"/api/v1/owner/stores",
				ownerAToken,
				Map.of(
						"commercialName", "Tienda Borrador",
						"city", "Quito",
						"neighborhood", "Centro",
						"openingHours", "09:00-17:00"),
				mapType()).getBody().get("storeId");
		String draftPath = "/api/v1/owner/stores/" + draftStoreId;
		Map<String, ApiCall> callsByOperation = Map.of(
				"READ_STORE", new ApiCall(HttpMethod.GET, itemPath, null),
				"UPDATE_STORE", new ApiCall(HttpMethod.PATCH, itemPath, Map.of("commercialName", "No autorizado")),
				"ACTIVATE_STORE", new ApiCall(HttpMethod.POST, draftPath + "/activation", null));
		Map<String, Object> storeBefore = storeRow(createdStoreId);
		Map<String, Object> draftBefore = storeRow(UUID.fromString(draftStoreId));

		callsByOperation.forEach((operation, call) -> {
			ResponseEntity<Map<String, Object>> response =
					request(call.method(), call.path(), ownerBToken, call.body(), mapType());
			assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode(), operation);
			assertEquals("FORBIDDEN", response.getBody().get("code"));
			assertErrorShape(response.getBody());

			List<Map<String, Object>> records = jdbcTemplate.queryForList(
					"SELECT * FROM store_access_audit WHERE correlation_id = ?",
					response.getBody().get("correlationId"));
			assertEquals(1, records.size(), operation);
			Map<String, Object> record = records.get(0);
			assertEquals(
					Set.of("id", "actor_subject", "token_tenant_id", "resource_tenant_id",
							"store_id", "operation", "correlation_id", "occurred_at"),
					record.keySet(),
					"The record must not carry store content.");
			assertEquals(tokenClaims(ownerBToken).get("sub"), record.get("actor_subject"));
			assertEquals(TENANT_B, record.get("token_tenant_id"));
			assertEquals(TENANT_A, record.get("resource_tenant_id"));
			assertEquals(operation, record.get("operation"));
			assertTrue(call.path().contains(record.get("store_id").toString()));
			assertNotNull(record.get("occurred_at"));
		});

		assertEquals(storeBefore, storeRow(createdStoreId));
		assertEquals(draftBefore, storeRow(UUID.fromString(draftStoreId)));
	}

	@Test
	@Order(4)
	void missingStoreIsNotFoundAndIsNotAudited() {
		int auditsBefore = auditCount();
		ResponseEntity<Map<String, Object>> missing = request(
				HttpMethod.GET,
				"/api/v1/owner/stores/" + UUID.randomUUID(),
				ownerAToken,
				null,
				mapType());
		assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
		assertEquals("NOT_FOUND", missing.getBody().get("code"));
		assertErrorShape(missing.getBody());
		assertEquals(auditsBefore, auditCount());
	}

	@Test
	@Order(4)
	void tenantInRequestBodyIsIgnoredOnCreateAndUpdate() {
		int tenantBStoresBefore = storeCount(TENANT_B);
		ResponseEntity<Map<String, Object>> created = request(
				HttpMethod.POST,
				"/api/v1/owner/stores",
				ownerAToken,
				Map.of(
						"commercialName", "Tienda Tenant A",
						"city", "Quito",
						"neighborhood", "Centro",
						"openingHours", "09:00-17:00",
						"tenantId", TENANT_B.toString()),
				mapType());
		assertEquals(HttpStatus.CREATED, created.getStatusCode());
		UUID storeId = UUID.fromString((String) created.getBody().get("storeId"));

		ResponseEntity<Map<String, Object>> patched = request(
				HttpMethod.PATCH,
				"/api/v1/owner/stores/" + storeId,
				ownerAToken,
				Map.of("commercialName", "Tienda A", "tenantId", TENANT_B.toString()),
				mapType());
		assertEquals(HttpStatus.OK, patched.getStatusCode());

		assertEquals(TENANT_A, storeRow(storeId).get("tenant_id"));
		assertEquals(tenantBStoresBefore, storeCount(TENANT_B));
	}

	@Test
	@Order(4)
	void ownerTokenWithoutTenantIsForbiddenAndWithMalformedTenantIsUnauthorized() {
		assertFalse(tokenClaims(noTenantToken).containsKey("tenant_id"));
		assertEquals("not-a-uuid", tokenClaims(malformedTenantToken).get("tenant_id"));
		for (ApiCall call : allOwnerRoutes()) {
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
	@Order(5)
	void everyRoleOtherThanOwnerIsForbiddenFromAllOwnerOperations() {
		Map<String, Object> storeBefore = storeRow(createdStoreId);
		int storesBefore = storeCount(TENANT_A);
		assertEquals(Set.of("CASHIER", "ADMIN_SAAS", "CUSTOMER", "no role"), forbiddenTokens.keySet());

		forbiddenTokens.forEach((role, token) -> {
			for (ApiCall call : allOwnerRoutes()) {
				String description = role + ": " + call.method() + " " + call.path();
				ResponseEntity<Map<String, Object>> response =
						request(call.method(), call.path(), token, call.body(), mapType());
				assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode(), description);
				assertEquals("FORBIDDEN", response.getBody().get("code"), description);
			}
		});

		assertEquals(storeBefore, storeRow(createdStoreId));
		assertEquals(storesBefore, storeCount(TENANT_A));
	}

	@Test
	@Order(6)
	void unauthenticatedAndWrongAudienceTokensAreUnauthorizedWithSharedShape() {
		for (ApiCall call : allOwnerRoutes()) {
			ResponseEntity<Map<String, Object>> unauthenticated =
					request(call.method(), call.path(), null, call.body(), mapType());
			assertEquals(
					HttpStatus.UNAUTHORIZED,
					unauthenticated.getStatusCode(),
					call.method() + " " + call.path());
			assertEquals("UNAUTHORIZED", unauthenticated.getBody().get("code"));
			assertErrorShape(unauthenticated.getBody());
		}

		ResponseEntity<Map<String, Object>> wrongAudience = request(
				HttpMethod.GET,
				"/api/v1/owner/stores/" + createdStoreId,
				wrongAudienceToken,
				null,
				mapType());
		assertEquals(HttpStatus.UNAUTHORIZED, wrongAudience.getStatusCode());
		assertEquals("UNAUTHORIZED", wrongAudience.getBody().get("code"));
		assertErrorShape(wrongAudience.getBody());
	}

	@Test
	@Order(7)
	void invalidRequestReturnsFieldValidationError() {
		ResponseEntity<Map<String, Object>> response = request(
				HttpMethod.PATCH,
				"/api/v1/owner/stores/" + createdStoreId,
				ownerAToken,
				Map.of("commercialName", "a".repeat(121)),
				mapType());
		assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
		assertEquals("VALIDATION_ERROR", response.getBody().get("code"));
		assertTrue(((List<?>) response.getBody().get("details")).contains("commercialName"));
		assertErrorShape(response.getBody());
	}

	@Test
	@Order(8)
	@ExtendWith(OutputCaptureExtension.class)
	void serviceDoesNotLogBearerTokensOrClientSecret(CapturedOutput output) {
		request(
				HttpMethod.GET,
				"/api/v1/owner/stores/" + createdStoreId,
				ownerAToken,
				null,
				mapType());
		assertFalse(output.getAll().contains(ownerAToken));
		assertFalse(output.getAll().contains(CLIENT_SECRET));
	}

	@Test
	@Order(9)
	void readinessRequiresDatabaseAndLivenessRemainsHealthy() {
		assertEquals(
				HttpStatus.OK,
				request(HttpMethod.GET, "/actuator/health/readiness", null, null, mapType()).getStatusCode());
		assertEquals(
				HttpStatus.OK,
				request(HttpMethod.GET, "/actuator/health/liveness", null, null, mapType()).getStatusCode());

		POSTGRES.stop();
		ResponseEntity<Map<String, Object>> readiness = request(
				HttpMethod.GET, "/actuator/health/readiness", null, null, mapType());
		ResponseEntity<Map<String, Object>> liveness = request(
				HttpMethod.GET, "/actuator/health/liveness", null, null, mapType());
		assertEquals(HttpStatus.SERVICE_UNAVAILABLE, readiness.getStatusCode());
		assertEquals(HttpStatus.OK, liveness.getStatusCode());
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
			throw new IllegalStateException("Could not call the running store-config service.", exception);
		}
	}

	private static ParameterizedTypeReference<Map<String, Object>> mapType() {
		return new ParameterizedTypeReference<>() {
		};
	}

	private Map<String, Object> storeRow(UUID storeId) {
		return jdbcTemplate.queryForMap("SELECT * FROM store WHERE id = ?", storeId);
	}

	private int storeCount(UUID tenantId) {
		return jdbcTemplate.queryForObject(
				"SELECT count(*) FROM store WHERE tenant_id = ?", Integer.class, tenantId);
	}

	private int auditCount() {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM store_access_audit", Integer.class);
	}

	private List<ApiCall> allOwnerRoutes() {
		String storePath = "/api/v1/owner/stores";
		String itemPath = storePath + "/" + createdStoreId;
		return List.of(
				new ApiCall(
						HttpMethod.POST,
						storePath,
						Map.of(
								"commercialName", "Forbidden",
								"city", "Quito",
								"neighborhood", "Centro",
								"openingHours", "09:00-17:00")),
				new ApiCall(HttpMethod.GET, itemPath, null),
				new ApiCall(HttpMethod.PATCH, itemPath, Map.of("commercialName", "Forbidden")),
				new ApiCall(HttpMethod.POST, itemPath + "/activation", null));
	}

	private static void assertErrorShape(Map<String, Object> body) {
		assertNotNull(body);
		assertTrue(body.keySet().containsAll(List.of("code", "message", "details", "correlationId", "timestamp")));
		assertTrue(body.get("details") instanceof List<?>);
	}

	private record ApiCall(HttpMethod method, String path, Object body) {
	}

	@Test
	void swaggerUiPublishesTheContractWithoutAToken() throws Exception {
		java.net.http.HttpResponse<String> ui = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/swagger-ui/index.html"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, ui.statusCode());
		java.net.http.HttpResponse<String> contract = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/openapi/store-config.yaml"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, contract.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(contract.body().startsWith("openapi: 3"));
		java.net.http.HttpResponse<String> config = HTTP_CLIENT.send(
				java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/v3/api-docs/swagger-config"))
						.GET().build(),
				java.net.http.HttpResponse.BodyHandlers.ofString());
		org.junit.jupiter.api.Assertions.assertEquals(200, config.statusCode());
		org.junit.jupiter.api.Assertions.assertTrue(config.body().contains("/openapi/store-config.yaml"));
	}

}
