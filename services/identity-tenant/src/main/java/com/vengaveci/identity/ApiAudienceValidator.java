package com.vengaveci.identity;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

final class ApiAudienceValidator implements OAuth2TokenValidator<Jwt> {

	private static final String REQUIRED_AUDIENCE = "vengaveci-api";
	private static final OAuth2Error INVALID_AUDIENCE = new OAuth2Error(
			OAuth2ErrorCodes.INVALID_TOKEN,
			"Required API audience is missing",
			null);

	@Override
	public OAuth2TokenValidatorResult validate(Jwt token) {
		if (token.getAudience().contains(REQUIRED_AUDIENCE)) {
			return OAuth2TokenValidatorResult.success();
		}
		return OAuth2TokenValidatorResult.failure(INVALID_AUDIENCE);
	}

}
