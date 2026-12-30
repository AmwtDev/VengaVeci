package com.vengaveci.promotions;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import com.vengaveci.promotions.adapter.in.web.KeycloakRoleAuthoritiesConverter;

class KeycloakRoleAuthoritiesConverterTests {

	@Test
	void mapsRealmRolesToSpringAuthorities() {
		Jwt jwt = Jwt.withTokenValue("fixture")
				.header("alg", "RS256")
				.claim("realm_access", Map.of("roles", List.of("OWNER", "CASHIER")))
				.build();

		var authorities = new KeycloakRoleAuthoritiesConverter().convert(jwt);

		assertTrue(authorities.stream().anyMatch(authority -> authority.getAuthority().equals("ROLE_OWNER")));
		assertTrue(authorities.stream().anyMatch(authority -> authority.getAuthority().equals("ROLE_CASHIER")));
	}
}
