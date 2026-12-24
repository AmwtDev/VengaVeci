package com.vengaveci.identity;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@ActiveProfiles("local")
@Testcontainers(disabledWithoutDocker = true)
class IdentityTenantApplicationContextTests {

	@Container
	private static final PostgreSQLContainer<?> POSTGRES =
			new PostgreSQLContainer<>("postgres:16.6-alpine");
	private static final String TEST_CLIENT_SECRET = UUID.randomUUID().toString();

	@DynamicPropertySource
	static void applicationProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("spring.flyway.user", POSTGRES::getUsername);
		registry.add("spring.flyway.password", POSTGRES::getPassword);
		registry.add("spring.flyway.placeholders.service_db_user", POSTGRES::getUsername);
		registry.add("spring.flyway.enabled", () -> true);
		registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
		registry.add("KEYCLOAK_ISSUER_URI", () -> "https://issuer.example.test/realms/vengaveci");
		registry.add("KEYCLOAK_JWK_SET_URI", () -> "https://issuer.example.test/realms/vengaveci/protocol/openid-connect/certs");
		registry.add("KEYCLOAK_ADMIN_CLIENT_ID", () -> "identity-tenant");
		registry.add("KEYCLOAK_ADMIN_CLIENT_SECRET", () -> TEST_CLIENT_SECRET);
		registry.add("CONFIG_SERVER_URL", () -> "");
		registry.add("EUREKA_SERVER_URL", () -> "");
	}

	@MockitoBean
	private JwtDecoder jwtDecoder;

	@Autowired
	private IdentityTenantApplication application;

	@Test
	void startsTheFullLocalApplicationContext() {
		assertNotNull(application);
	}
}
