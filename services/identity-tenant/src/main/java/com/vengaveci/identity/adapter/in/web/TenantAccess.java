package com.vengaveci.identity.adapter.in.web;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import com.vengaveci.identity.application.policy.TenantAccessPolicy;

/** Passes the claims of the verified token to {@link TenantAccessPolicy}. */
@Component("tenantAccess")
public class TenantAccess {

	private static final String ROLE_PREFIX = "ROLE_";

	public boolean canCreateTenant(Authentication authentication) {
		if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)
				|| !authentication.isAuthenticated()) {
			return false;
		}
		List<String> roles = authentication.getAuthorities().stream()
				.map(GrantedAuthority::getAuthority)
				.filter(authority -> authority != null && authority.startsWith(ROLE_PREFIX))
				.map(authority -> authority.substring(ROLE_PREFIX.length()))
				.toList();
		return TenantAccessPolicy.canCreateTenant(
				roles, jwtAuthentication.getToken().getClaims().containsKey("tenant_id"));
	}
}
