package com.vengaveci.promotions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jwt.Jwt;

class TenantClaimValidatorTests {

	private final TenantClaimValidator validator = new TenantClaimValidator();

	@Test
	void acceptsUuidInAnyCaseAndMissingClaim() {
		String tenantId = UUID.randomUUID().toString();
		assertFalse(validator.validate(token(tenantId)).hasErrors());
		assertFalse(validator.validate(token(tenantId.toUpperCase())).hasErrors());
		assertFalse(validator.validate(token(null)).hasErrors());
	}

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "tenant-a", "1-1-1-1-1"})
	void rejectsMalformedTenant(String tenantId) {
		assertTrue(validator.validate(token(tenantId)).hasErrors());
	}

	private static Jwt token(String tenantId) {
		Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "none").subject("owner");
		if (tenantId != null) {
			builder.claim("tenant_id", tenantId);
		}
		return builder.build();
	}
}
