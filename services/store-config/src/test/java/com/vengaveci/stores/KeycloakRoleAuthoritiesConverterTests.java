package com.vengaveci.stores;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class KeycloakRoleAuthoritiesConverterTests {

	@Test
	void mapsRealmRolesToSpringAuthorities() {
		Jwt jwt = Jwt.withTokenValue("not-a-real-token")
				.header("alg", "none")
				.claim("scope", "openid")
				.claim("realm_access", Map.of("roles", List.of("OWNER", "ANOTHER_ROLE")))
				.build();

		Collection<GrantedAuthority> authorities = new KeycloakRoleAuthoritiesConverter().convert(jwt);

		assertTrue(authorities.stream().anyMatch(authority -> authority.getAuthority().equals("ROLE_OWNER")));
		assertTrue(authorities.stream()
				.anyMatch(authority -> authority.getAuthority().equals("ROLE_ANOTHER_ROLE")));
	}
}
