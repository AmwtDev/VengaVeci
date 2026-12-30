package com.vengaveci.storefront;

import java.util.UUID;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.StringUtils;

public class TenantClaimValidator implements OAuth2TokenValidator<Jwt> {

	private static final OAuth2Error INVALID_TENANT_ID = new OAuth2Error(
			"invalid_token",
			"The tenant claim is invalid.",
			null);

	@Override
	public OAuth2TokenValidatorResult validate(Jwt token) {
		Object tenantId = token.getClaims().get("tenant_id");
		if (tenantId == null) {
			return OAuth2TokenValidatorResult.success();
		}
		if (!(tenantId instanceof String value) || !StringUtils.hasText(value)) {
			return OAuth2TokenValidatorResult.failure(INVALID_TENANT_ID);
		}
		try {
			// UUID.fromString also accepts shortened groups such as "1-1-1-1-1".
			return UUID.fromString(value).toString().equalsIgnoreCase(value)
					? OAuth2TokenValidatorResult.success()
					: OAuth2TokenValidatorResult.failure(INVALID_TENANT_ID);
		} catch (IllegalArgumentException exception) {
			return OAuth2TokenValidatorResult.failure(INVALID_TENANT_ID);
		}
	}
}
