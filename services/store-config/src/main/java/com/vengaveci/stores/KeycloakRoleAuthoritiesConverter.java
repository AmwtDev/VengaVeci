package com.vengaveci.stores;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

final class KeycloakRoleAuthoritiesConverter implements Converter<Jwt, Collection<GrantedAuthority>> {

	private final JwtGrantedAuthoritiesConverter scopeAuthoritiesConverter =
			new JwtGrantedAuthoritiesConverter();

	@Override
	public Collection<GrantedAuthority> convert(Jwt jwt) {
		Collection<GrantedAuthority> scopeAuthorities = scopeAuthoritiesConverter.convert(jwt);
		Set<GrantedAuthority> authorities = scopeAuthorities == null
				? new LinkedHashSet<>()
				: new LinkedHashSet<>(scopeAuthorities);
		Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
		if (realmAccess != null && realmAccess.get("roles") instanceof Collection<?> roles) {
			for (Object role : roles) {
				if (role instanceof String roleName && !roleName.isBlank()) {
					authorities.add(new SimpleGrantedAuthority("ROLE_" + roleName));
				}
			}
		}
		return authorities;
	}
}
