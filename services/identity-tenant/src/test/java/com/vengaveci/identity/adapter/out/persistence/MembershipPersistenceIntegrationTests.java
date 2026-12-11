package com.vengaveci.identity.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.vengaveci.identity.domain.MembershipStatus;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
class MembershipPersistenceIntegrationTests {

	@Container
	private static final PostgreSQLContainer<?> POSTGRES =
			new PostgreSQLContainer<>("postgres:16.6-alpine");

	@DynamicPropertySource
	static void datasourceProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("spring.flyway.user", POSTGRES::getUsername);
		registry.add("spring.flyway.password", POSTGRES::getPassword);
		registry.add("spring.flyway.placeholders.service_db_user", POSTGRES::getUsername);
		registry.add("CONFIG_SERVER_URL", () -> "");
		registry.add("EUREKA_SERVER_URL", () -> "");
		registry.add("spring.cloud.config.enabled", () -> false);
		registry.add("spring.cloud.discovery.enabled", () -> false);
		registry.add("eureka.client.enabled", () -> false);
		registry.add("spring.flyway.enabled", () -> true);
		registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
	}

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private SpringDataMembershipRepository membershipRepository;

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void flywayCreatesTablesAndAllowsOnlyOneActiveMembershipPerUser() {
		UUID firstTenantId = UUID.randomUUID();
		UUID secondTenantId = UUID.randomUUID();
		jdbcTemplate.update("INSERT INTO tenant (id, name, status, created_at) VALUES (?, ?, ?, now())",
				firstTenantId, "First tenant " + firstTenantId, "ACTIVE");
		jdbcTemplate.update("INSERT INTO tenant (id, name, status, created_at) VALUES (?, ?, ?, now())",
				secondTenantId, "Second tenant " + secondTenantId, "ACTIVE");

		insertMembership("user-1", firstTenantId, "ACTIVE");
		assertThrows(DataIntegrityViolationException.class,
				() -> insertMembership("user-1", secondTenantId, "ACTIVE"));

		insertMembership("user-1", secondTenantId, "INACTIVE");
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void activeMembershipLookupIsScopedToTheRequestedTenant() {
		UUID firstTenantId = UUID.randomUUID();
		UUID secondTenantId = UUID.randomUUID();
		jdbcTemplate.update("INSERT INTO tenant (id, name, status, created_at) VALUES (?, ?, ?, now())",
				firstTenantId, "First tenant " + firstTenantId, "ACTIVE");
		jdbcTemplate.update("INSERT INTO tenant (id, name, status, created_at) VALUES (?, ?, ?, now())",
				secondTenantId, "Second tenant " + secondTenantId, "ACTIVE");
		insertMembership("user-2", firstTenantId, "ACTIVE");

		assertTrue(membershipRepository.findFirstByUserIdAndTenantIdAndStatus(
				"user-2", firstTenantId, MembershipStatus.ACTIVE).isPresent());
		assertFalse(membershipRepository.findFirstByUserIdAndTenantIdAndStatus(
				"user-2", secondTenantId, MembershipStatus.ACTIVE).isPresent());
	}

	private void insertMembership(String userId, UUID tenantId, String status) {
		jdbcTemplate.update("""
				INSERT INTO memberships (id, user_id, tenant_id, role, status, created_at, updated_at)
				VALUES (?, ?, ?, 'OWNER', ?, now(), now())
				""", UUID.randomUUID(), userId, tenantId, status);
	}
}
