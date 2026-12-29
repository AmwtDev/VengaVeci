package com.vengaveci.promotions;

import java.util.List;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

public class ApiAudienceValidator implements OAuth2TokenValidator<Jwt> {

	private static final OAuth2Error INVALID_AUDIENCE = new OAuth2Error(
			"invalid_token",
			"The token is not intended for this API.",
			null);

	@Override
	public OAuth2TokenValidatorResult validate(Jwt token) {
		List<String> audience = token.getAudience();
		return audience != null && audience.contains("vengaveci-api")
				? OAuth2TokenValidatorResult.success()
				: OAuth2TokenValidatorResult.failure(INVALID_AUDIENCE);
	}
}
