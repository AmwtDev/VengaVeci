package com.vengaveci.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.MethodOrderer.OrderAnnotation;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.identity.adapter.out.keycloak.KeycloakAdminAdapter;

@SpringBootTest(properties = {
		"spring.cloud.config.enabled=false",
		"spring.cloud.discovery.enabled=false",
		"eureka.client.enabled=false",
		"spring.datasource.hikari.connection-timeout=1500",
		"spring.datasource.hikari.validation-timeout=1000"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@TestMethodOrder(OrderAnnotation.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class IdentityTenantIntegrationTests {

	private static final String SERVICE_DB_USERNAME = "identity_service";
	private static final String KEYCLOAK_ADMIN_USERNAME = "test-admin";
	private static final String KEYCLOAK_ADMIN_PASSWORD = UUID.randomUUID().toString();
	private static final String WEB_CLIENT_ID = "web";
	private static final String ADMIN_USER = "saas-admin-" + UUID.randomUUID();
	private static final String OWNER_USER = "tenant-owner-" + UUID.randomUUID();

	@Container
	private static final PostgreSQLContainer<?> POSTGRES =
			new PostgreSQLContainer<>("postgres:16.6-alpine");

	@Container
	private static final GenericContainer<?> KEYCLOAK =
			new GenericContainer<>("quay.io/keycloak/keycloak:24.0.5")
					.withExposedPorts(8080)
					.withEnv("KEYCLOAK_ADMIN", KEYCLOAK_ADMIN_USERNAME)
					.withEnv("KEYCLOAK_ADMIN_PASSWORD", KEYCLOAK_ADMIN_PASSWORD)
					.withCopyFileToContainer(
							MountableFile.forHostPath(Path.of("..", "..", "infra", "keycloak", "realm-export.json")
									.toAbsolutePath()
									.normalize()),
							"/opt/keycloak/data/import/vengaveci-realm.json")
					.withCommand("start-dev", "--import-realm", "--http-port=8080")
					.waitingFor(Wait.forHttp("/realms/vengaveci/.well-known/openid-configuration")
							.forStatusCode(200)
							.withStartupTimeout(Duration.ofMinutes(6)));

	private static boolean infrastructurePrepared;
	private static String serviceDbPassword;
	private static String keycloakAdminClientSecret;
	private static String adminPassword;
	private static String ownerPassword;
	private static String adminToken;
	private static String ownerToken;
	private static final Map<String, String> forbiddenTokens = new java.util.LinkedHashMap<>();
	private static String wrongAudienceToken;
	private static String keycloakBaseUrl;
	private static String keycloakIssuerUri;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private KeycloakAdminAdapter keycloakAdminClient;

	@Autowired
	private JwtDecoder jwtDecoder;

	@DynamicPropertySource
	static synchronized void applicationProperties(DynamicPropertyRegistry registry) throws Exception {
		prepareInfrastructure();
		registry.add("DB_URL", POSTGRES::getJdbcUrl);
		registry.add("DB_USERNAME", () -> SERVICE_DB_USERNAME);
		registry.add("DB_PASSWORD", () -> serviceDbPassword);
		registry.add("DB_MIGRATION_USERNAME", POSTGRES::getUsername);
		registry.add("DB_MIGRATION_PASSWORD", POSTGRES::getPassword);
		registry.add("spring.flyway.placeholders.service_db_user", () -> SERVICE_DB_USERNAME);
		registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> keycloakIssuerUri);
		registry.add(
				"spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
				() -> keycloakIssuerUri + "/protocol/openid-connect/certs");
		registry.add("KEYCLOAK_ISSUER_URI", () -> keycloakIssuerUri);
		registry.add("KEYCLOAK_JWK_SET_URI", () -> keycloakIssuerUri + "/protocol/openid-connect/certs");
		registry.add("KEYCLOAK_ADMIN_CLIENT_ID", () -> "identity-tenant");
		registry.add("KEYCLOAK_ADMIN_CLIENT_SECRET", () -> keycloakAdminClientSecret);
		registry.add("KEYCLOAK_SERVER_BASE_URI", () -> keycloakBaseUrl);
		registry.add("CONFIG_SERVER_URL", () -> "");
		registry.add("EUREKA_SERVER_URL", () -> "");
	}

	@Test
	@Order(1)
	void adminWithoutTenantClaimCreatesTenantAndAuditInOneTransaction() throws Exception {
		String correlationId = UUID.randomUUID().toString();
		long auditCount = countAudits();
		MvcResult result = mockMvc.perform(post("/api/v1/tenants")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.header("X-Correlation-Id", correlationId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"Tienda Centro","ownerEmail":"owner@example.com"}
								"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.tenantId").isNotEmpty())
				.andExpect(jsonPath("$.name").value("Tienda Centro"))
				.andExpect(jsonPath("$.status").value("ACTIVE"))
				.andReturn();

		JsonNode response = objectMapper.readTree(result.getResponse().getContentAsString());
		UUID tenantId = UUID.fromString(response.get("tenantId").asText());
		Map<String, Object> audit = auditByCorrelation(correlationId);
		assertEquals(jwtDecoder.decode(adminToken).getSubject(), audit.get("actor_subject"));
		assertEquals(tenantId, audit.get("target_id"));
		assertEquals("CREATE_TENANT", audit.get("operation"));
		assertEquals("Tienda Centro", jdbcTemplate.queryForObject(
				"SELECT name FROM tenant WHERE id = ?", String.class, tenantId));
		assertEquals(auditCount + 1, countAudits());
		assertEquals(correlationId, audit.get("correlation_id"));
	}

	@Test
	@Order(2)
	void ownerIsForbiddenAndTheRejectedAttemptIsAudited() throws Exception {
		String correlationId = UUID.randomUUID().toString();
		long auditCount = countAudits();

		mockMvc.perform(post("/api/v1/tenants")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
						.header("X-Correlation-Id", correlationId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"Owner attempt","ownerEmail":"owner@example.com"}
								"""))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"))
				.andExpect(jsonPath("$.correlationId").value(correlationId));

		Map<String, Object> audit = auditByCorrelation(correlationId);
		assertEquals(jwtDecoder.decode(ownerToken).getSubject(), audit.get("actor_subject"));
		assertEquals("CREATE_TENANT", audit.get("operation"));
		assertNotNull(audit.get("target_id"));
		assertEquals(auditCount + 1, countAudits());
	}

	@Test
	@Order(2)
	void everyOtherRoleAndAdminWithATenantAreForbiddenAndCreateNoTenant() throws Exception {
		long tenantCount = countTenants();
		for (Map.Entry<String, String> caller : forbiddenTokens.entrySet()) {
			String correlationId = UUID.randomUUID().toString();
			mockMvc.perform(post("/api/v1/tenants")
							.header(HttpHeaders.AUTHORIZATION, "Bearer " + caller.getValue())
							.header("X-Correlation-Id", correlationId)
							.contentType(MediaType.APPLICATION_JSON)
							.content("""
									{"name":"Forbidden attempt","ownerEmail":"owner@example.com"}
									"""))
					.andExpect(result -> assertEquals(
							403, result.getResponse().getStatus(), caller.getKey()))
					.andExpect(jsonPath("$.code").value("FORBIDDEN"));
			assertEquals("CREATE_TENANT", auditByCorrelation(correlationId).get("operation"));
		}
		assertEquals(tenantCount, countTenants());
	}

	@Test
	@Order(3)
	void unauthenticatedRequestUsesSharedErrorShapeAndIsAudited() throws Exception {
		long auditCount = countAudits();
		MvcResult result = mockMvc.perform(post("/api/v1/tenants")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"Unauthenticated","ownerEmail":"owner@example.com"}
								"""))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
				.andExpect(jsonPath("$.message").value("Authentication is required."))
				.andExpect(jsonPath("$.details").isArray())
				.andExpect(jsonPath("$.correlationId").isNotEmpty())
				.andExpect(jsonPath("$.timestamp").isNotEmpty())
				.andReturn();

		assertEquals(auditCount + 1, countAudits());
		assertEquals(
				result.getResponse().getHeader("X-Correlation-Id"),
				auditByCorrelation(result.getResponse().getHeader("X-Correlation-Id")).get("correlation_id"));
		assertEquals("anonymous", auditByCorrelation(
				result.getResponse().getHeader("X-Correlation-Id")).get("actor_subject"));
	}

	@Test
	@Order(4)
	void shortNameReturnsValidationErrorAndWritesAudit() throws Exception {
		String correlationId = UUID.randomUUID().toString();
		long auditCount = countAudits();

		mockMvc.perform(post("/api/v1/tenants")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.header("X-Correlation-Id", correlationId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"A","ownerEmail":"owner@example.com"}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.details[0]").value("name"))
				.andExpect(jsonPath("$.correlationId").value(correlationId));

		assertEquals(auditCount + 1, countAudits());
		assertEquals(correlationId, auditByCorrelation(correlationId).get("correlation_id"));
	}

	@Test
	@Order(5)
	void trimsAndCaseFoldsTenantNameBeforeUniquenessCheck() throws Exception {
		String createdCorrelationId = UUID.randomUUID().toString();
		mockMvc.perform(post("/api/v1/tenants")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.header("X-Correlation-Id", createdCorrelationId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"Tienda Sol","ownerEmail":"owner@example.com"}
								"""))
				.andExpect(status().isCreated());

		long beforeDuplicate = countAudits();
		String duplicateCorrelationId = UUID.randomUUID().toString();
		mockMvc.perform(post("/api/v1/tenants")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.header("X-Correlation-Id", duplicateCorrelationId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"  tienda sol ","ownerEmail":"owner@example.com"}
								"""))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("TENANT_NAME_ALREADY_EXISTS"))
				.andExpect(jsonPath("$.details").isArray())
				.andExpect(jsonPath("$.correlationId").value(duplicateCorrelationId));

		assertEquals(1, jdbcTemplate.queryForObject(
				"SELECT count(*) FROM tenant WHERE lower(btrim(name)) = lower(btrim(?))",
				Integer.class,
				"Tienda Sol"));
		assertEquals(beforeDuplicate + 1, countAudits());
		assertEquals(duplicateCorrelationId, auditByCorrelation(duplicateCorrelationId).get("correlation_id"));
	}

	@Test
	@Order(6)
	void rejectsTokenWithWrongAudienceAndAuditsTheAttempt() throws Exception {
		String correlationId = UUID.randomUUID().toString();
		long auditCount = countAudits();

		mockMvc.perform(post("/api/v1/tenants")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + wrongAudienceToken)
						.header("X-Correlation-Id", correlationId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"Wrong audience","ownerEmail":"owner@example.com"}
								"""))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
				.andExpect(jsonPath("$.correlationId").value(correlationId));

		assertEquals(auditCount + 1, countAudits());
	}

	@Test
	@Order(7)
	void auditRowsAndApplicationLogsDoNotContainTokensOrClientSecret(CapturedOutput output) throws Exception {
		String correlationId = UUID.randomUUID().toString();
		mockMvc.perform(post("/api/v1/tenants")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.header("X-Correlation-Id", correlationId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"Logging check","ownerEmail":"owner@example.com"}
								"""))
				.andExpect(status().isCreated());

		String auditValues = jdbcTemplate.queryForMap(
				"SELECT * FROM platform_audit WHERE correlation_id = ?",
				correlationId).values().toString();
		assertFalse(auditValues.contains(adminToken));
		assertFalse(auditValues.contains(ownerToken));
		assertFalse(auditValues.contains(wrongAudienceToken));
		assertFalse(auditValues.contains(keycloakAdminClientSecret));
		assertFalse(output.getAll().contains(adminToken));
		assertFalse(output.getAll().contains(ownerToken));
		assertFalse(output.getAll().contains(wrongAudienceToken));
		assertFalse(output.getAll().contains(keycloakAdminClientSecret));
	}

	@Test
	@Order(8)
	void serviceDatabaseUserCannotUpdateOrDeletePlatformAudit() {
		UUID auditId = jdbcTemplate.queryForObject(
				"SELECT id FROM platform_audit ORDER BY occurred_at LIMIT 1",
				UUID.class);

		assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
				"UPDATE platform_audit SET operation = ? WHERE id = ?", "CHANGED", auditId));
		assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
				"DELETE FROM platform_audit WHERE id = ?", auditId));
	}

	@Test
	@Order(9)
	void keycloakAdminClientObtainsClientCredentialsToken() {
		String token = keycloakAdminClient.getAccessToken();
		assertNotNull(token);
		assertFalse(token.isBlank());
		assertFalse(token.equals(keycloakAdminClientSecret));
	}

	@Test
	@Order(10)
	void readinessRequiresDatabaseButLivenessDoesNot() throws Exception {
		POSTGRES.stop();

		mockMvc.perform(get("/actuator/health/readiness"))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.status").value("DOWN"));
		mockMvc.perform(get("/actuator/health/liveness"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UP"));
	}

	private long countAudits() {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM platform_audit", Long.class);
	}

	private long countTenants() {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM tenant", Long.class);
	}

	private Map<String, Object> auditByCorrelation(String correlationId) {
		return jdbcTemplate.queryForMap(
				"SELECT * FROM platform_audit WHERE correlation_id = ?",
				correlationId);
	}

	private static synchronized void prepareInfrastructure() throws Exception {
		if (infrastructurePrepared) {
			return;
		}
		POSTGRES.start();
		serviceDbPassword = UUID.randomUUID().toString();
		try (Connection connection = DriverManager.getConnection(
				POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
				Statement statement = connection.createStatement()) {
			statement.execute("CREATE ROLE " + SERVICE_DB_USERNAME
					+ " LOGIN PASSWORD '" + serviceDbPassword.replace("'", "''") + "'");
		}

		KEYCLOAK.start();
		keycloakBaseUrl = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080);
		keycloakIssuerUri = keycloakBaseUrl + "/realms/vengaveci";
		RestClient client = RestClient.builder().build();
		String bootstrapToken = getBootstrapToken(client);
		String serviceClientUuid = findClientUuid(client, bootstrapToken, "identity-tenant");
		keycloakAdminClientSecret = getClientSecret(client, bootstrapToken, serviceClientUuid);
		enableWebDirectGrants(client, bootstrapToken);
		adminPassword = UUID.randomUUID().toString();
		ownerPassword = UUID.randomUUID().toString();
		createUser(client, bootstrapToken, ADMIN_USER, adminPassword, null);
		createUser(client, bootstrapToken, OWNER_USER, ownerPassword, null);
		assignRealmRole(client, bootstrapToken, ADMIN_USER, "ADMIN_SAAS");
		assignRealmRole(client, bootstrapToken, OWNER_USER, "OWNER");
		adminToken = getPasswordToken(client, ADMIN_USER, adminPassword);
		ownerToken = getPasswordToken(client, OWNER_USER, ownerPassword);
		wrongAudienceToken = getClientCredentialsToken(client, "identity-tenant", keycloakAdminClientSecret);
		String tenantId = UUID.randomUUID().toString();
		addForbiddenCaller(client, bootstrapToken, "CASHIER", "CASHIER", tenantId);
		addForbiddenCaller(client, bootstrapToken, "CUSTOMER", "CUSTOMER", null);
		addForbiddenCaller(client, bootstrapToken, "no role", null, null);
		addForbiddenCaller(client, bootstrapToken, "ADMIN_SAAS with a tenant", "ADMIN_SAAS", tenantId);
		infrastructurePrepared = true;
	}

	private static void addForbiddenCaller(
			RestClient client,
			String bootstrapToken,
			String description,
			String role,
			String tenantId) {
		String username = "forbidden-" + UUID.randomUUID();
		String password = UUID.randomUUID().toString();
		createUser(client, bootstrapToken, username, password, tenantId);
		if (role != null) {
			assignRealmRole(client, bootstrapToken, username, role);
		}
		forbiddenTokens.put(description, getPasswordToken(client, username, password));
	}

	private static String getBootstrapToken(RestClient client) {
		return getToken(client, keycloakBaseUrl + "/realms/master/protocol/openid-connect/token", Map.of(
				"grant_type", "password",
				"client_id", "admin-cli",
				"username", KEYCLOAK_ADMIN_USERNAME,
				"password", KEYCLOAK_ADMIN_PASSWORD));
	}

	private static void enableWebDirectGrants(RestClient client, String bootstrapToken) {
		String webClientUuid = findClientUuid(client, bootstrapToken, WEB_CLIENT_ID);
		Map<String, Object> webClient = getMap(
				client.get()
						.uri(keycloakBaseUrl + "/admin/realms/vengaveci/clients/" + webClientUuid)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + bootstrapToken)
						.retrieve()
						.body(new ParameterizedTypeReference<>() {
						}));
		webClient.put("directAccessGrantsEnabled", true);
		client.put()
				.uri(keycloakBaseUrl + "/admin/realms/vengaveci/clients/" + webClientUuid)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + bootstrapToken)
				.contentType(MediaType.APPLICATION_JSON)
				.body(webClient)
				.retrieve()
				.toBodilessEntity();
	}

	private static void createUser(
			RestClient client,
			String bootstrapToken,
			String username,
			String password,
			String tenantId) {
		Map<String, Object> user = new java.util.LinkedHashMap<>();
		user.put("username", username);
		user.put("email", username + "@example.test");
		user.put("emailVerified", true);
		user.put("enabled", true);
		user.put("firstName", "Integration");
		user.put("lastName", "Test");
		user.put("requiredActions", List.of());
		user.put("credentials", List.of(Map.of(
				"type", "password",
				"value", password,
				"temporary", false)));
		if (tenantId != null) {
			user.put("attributes", Map.of("tenant_id", List.of(tenantId)));
		}
		client.post()
				.uri(keycloakBaseUrl + "/admin/realms/vengaveci/users")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + bootstrapToken)
				.contentType(MediaType.APPLICATION_JSON)
				.body(user)
				.retrieve()
				.toBodilessEntity();
	}

	private static void assignRealmRole(
			RestClient client,
			String bootstrapToken,
			String username,
			String roleName) {
		String realmUrl = keycloakBaseUrl + "/admin/realms/vengaveci";
		List<Map<String, Object>> users = client.get()
				.uri(realmUrl + "/users?username=" + username + "&exact=true")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + bootstrapToken)
				.retrieve()
				.body(new ParameterizedTypeReference<>() {
				});
		String userUuid = (String) users.getFirst().get("id");
		Map<String, Object> role = client.get()
				.uri(realmUrl + "/roles/" + roleName)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + bootstrapToken)
				.retrieve()
				.body(new ParameterizedTypeReference<>() {
				});
		client.post()
				.uri(realmUrl + "/users/" + userUuid + "/role-mappings/realm")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + bootstrapToken)
				.contentType(MediaType.APPLICATION_JSON)
				.body(List.of(role))
				.retrieve()
				.toBodilessEntity();
	}

	private static String getPasswordToken(RestClient client, String username, String password) {
		return getToken(client, keycloakIssuerUri + "/protocol/openid-connect/token", Map.of(
				"grant_type", "password",
				"client_id", WEB_CLIENT_ID,
				"username", username,
				"password", password));
	}

	private static String getClientCredentialsToken(RestClient client, String clientId, String clientSecret) {
		return getToken(client, keycloakIssuerUri + "/protocol/openid-connect/token", Map.of(
				"grant_type", "client_credentials",
				"client_id", clientId,
				"client_secret", clientSecret));
	}

	private static String getToken(RestClient client, String tokenUrl, Map<String, String> properties) {
		org.springframework.util.LinkedMultiValueMap<String, String> form =
				new org.springframework.util.LinkedMultiValueMap<>();
		properties.forEach(form::add);
		Map<String, Object> body = client.post()
				.uri(tokenUrl)
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body(form)
				.retrieve()
				.body(new ParameterizedTypeReference<>() {
				});
		return (String) body.get("access_token");
	}

	private static String findClientUuid(RestClient client, String bootstrapToken, String clientId) {
		List<Map<String, Object>> clients = client.get()
				.uri(keycloakBaseUrl + "/admin/realms/vengaveci/clients?clientId=" + clientId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + bootstrapToken)
				.retrieve()
				.body(new ParameterizedTypeReference<>() {
				});
		return (String) clients.getFirst().get("id");
	}

	private static String getClientSecret(RestClient client, String bootstrapToken, String clientUuid) {
		Map<String, Object> response = client.get()
				.uri(keycloakBaseUrl + "/admin/realms/vengaveci/clients/" + clientUuid + "/client-secret")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + bootstrapToken)
				.retrieve()
				.body(new ParameterizedTypeReference<>() {
				});
		return (String) response.get("value");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> getMap(Map<String, Object> source) {
		return new java.util.LinkedHashMap<>(source);
	}

	@Test
	void swaggerUiPublishesTheContractWithoutAToken() throws Exception {
		mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
		String contract = mockMvc.perform(get("/openapi/identity-tenant.yaml"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		org.junit.jupiter.api.Assertions.assertTrue(contract.startsWith("openapi: 3"));
		String config = mockMvc.perform(get("/v3/api-docs/swagger-config"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		org.junit.jupiter.api.Assertions.assertTrue(config.contains("/openapi/identity-tenant.yaml"));
	}

}
