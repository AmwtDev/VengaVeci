package com.vengaveci.identity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

class ApiAudienceValidatorTests {

	private final ApiAudienceValidator validator = new ApiAudienceValidator();

	@Test
	void acceptsTokenWithRequiredAudience() {
		Jwt token = Jwt.withTokenValue("test")
				.header("alg", "RS256")
				.audience(List.of("other-api", "vengaveci-api"))
				.build();

		assertFalse(validator.validate(token).hasErrors());
	}

	@Test
	void rejectsTokenWithoutRequiredAudience() {
		Jwt token = Jwt.withTokenValue("test")
				.header("alg", "RS256")
				.audience(List.of("other-api"))
				.build();

		OAuth2TokenValidatorResult result = validator.validate(token);
		assertTrue(result.hasErrors());
		assertTrue(result.getErrors().stream()
				.anyMatch(error -> OAuth2ErrorCodes.INVALID_TOKEN.equals(error.getErrorCode())));
	}

}
