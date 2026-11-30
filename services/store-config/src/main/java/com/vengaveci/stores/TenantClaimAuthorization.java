package com.vengaveci.stores;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component("tenantClaimAuthorization")
public class TenantClaimAuthorization {

	public boolean hasTenant(Authentication authentication) {
		if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
			return false;
		}
		Object tenantId = jwt.getClaims().get("tenant_id");
		return tenantId instanceof String value && !value.isBlank();
	}
}
