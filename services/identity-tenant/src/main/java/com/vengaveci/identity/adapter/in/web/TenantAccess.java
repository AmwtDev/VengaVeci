package com.vengaveci.identity.adapter.in.web;

import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

@Component("tenantAccess")
public class TenantAccess {

	public boolean canRead(UUID tenantId, Authentication authentication) {
		if (authentication.getAuthorities().stream()
				.map(GrantedAuthority::getAuthority)
				.anyMatch("ROLE_ADMIN_SAAS"::equals)) {
			return true;
		}
		if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
			return tenantId.toString().equals(
					jwtAuthentication.getToken().getClaimAsString("tenant_id"));
		}
		return false;
	}
}
