package com.vengaveci.identity.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class KeycloakRoleAuthoritiesConverterTests {

	@Test
	void mapsRealmRolesAndScopesToAuthorities() {
		Jwt jwt = Jwt.withTokenValue("test-token")
				.header("alg", "RS256")
				.claim("scope", "openid profile")
				.claim("realm_access", Map.of("roles", List.of("OWNER", "ADMIN_SAAS")))
				.build();

		List<String> authorities = new KeycloakRoleAuthoritiesConverter().convert(jwt).stream()
				.map(GrantedAuthority::getAuthority)
				.toList();

		assertTrue(authorities.contains("ROLE_OWNER"));
		assertTrue(authorities.contains("ROLE_ADMIN_SAAS"));
		assertTrue(authorities.contains("SCOPE_openid"));
	}
}
