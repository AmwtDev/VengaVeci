package com.vengaveci.identity.adapter.in.web;

import java.util.UUID;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.StringUtils;

public class TenantClaimValidator implements OAuth2TokenValidator<Jwt> {

	private static final OAuth2Error MISSING_TENANT_ID = new OAuth2Error(
			OAuth2ErrorCodes.INVALID_TOKEN,
			"Tenant claim is invalid",
			null);

	@Override
	public OAuth2TokenValidatorResult validate(Jwt token) {
		if (!token.getClaims().containsKey("tenant_id")) {
			return OAuth2TokenValidatorResult.success();
		}
		String tenantId = token.getClaimAsString("tenant_id");
		if (!StringUtils.hasText(tenantId)) {
			return OAuth2TokenValidatorResult.failure(MISSING_TENANT_ID);
		}
		try {
			UUID.fromString(tenantId);
			return OAuth2TokenValidatorResult.success();
		} catch (IllegalArgumentException exception) {
			return OAuth2TokenValidatorResult.failure(MISSING_TENANT_ID);
		}
	}

}
