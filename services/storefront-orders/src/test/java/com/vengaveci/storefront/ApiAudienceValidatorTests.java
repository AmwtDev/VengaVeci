package com.vengaveci.storefront;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class ApiAudienceValidatorTests {

	private final ApiAudienceValidator validator = new ApiAudienceValidator();

	@Test
	void acceptsRequiredAudience() {
		Jwt token = Jwt.withTokenValue("fixture")
				.header("alg", "RS256")
				.audience(List.of("other-api", "vengaveci-api"))
				.build();

		assertFalse(validator.validate(token).hasErrors());
	}

	@Test
	void rejectsMissingRequiredAudience() {
		Jwt token = Jwt.withTokenValue("fixture")
				.header("alg", "RS256")
				.audience(List.of("other-api"))
				.build();

		assertTrue(validator.validate(token).hasErrors());
	}
}
