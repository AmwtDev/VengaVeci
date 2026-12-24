package com.vengaveci.identity.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class TenantClaimValidatorTests {

	private final TenantClaimValidator validator = new TenantClaimValidator();

	@Test
	void acceptsTokenWithTenantId() {
		Jwt jwt = Jwt.withTokenValue(UUID.randomUUID().toString())
				.header("alg", "RS256")
				.claim("tenant_id", UUID.randomUUID().toString())
				.build();

		assertTrue(validator.validate(jwt).getErrors().isEmpty());
	}

	@Test
	void acceptsTokenWithoutTenantId() {
		Jwt jwt = Jwt.withTokenValue(UUID.randomUUID().toString())
				.header("alg", "RS256")
				.claim("sub", "user-1")
				.build();

		assertTrue(validator.validate(jwt).getErrors().isEmpty());
	}

	@Test
	void rejectsTenantIdThatCannotIdentifyAPersistedTenant() {
		Jwt jwt = Jwt.withTokenValue(UUID.randomUUID().toString())
				.header("alg", "RS256")
				.claim("sub", "user-1")
				.claim("tenant_id", "tenant-local-test-001")
				.build();

		assertFalse(validator.validate(jwt).getErrors().isEmpty());
	}

	@Test
	void acceptsAdminSaasTokenWithoutTenantId() {
		Jwt jwt = Jwt.withTokenValue(UUID.randomUUID().toString())
				.header("alg", "RS256")
				.claim("realm_access", Map.of("roles", List.of("ADMIN_SAAS")))
				.build();

		assertTrue(validator.validate(jwt).getErrors().isEmpty());
	}
}
