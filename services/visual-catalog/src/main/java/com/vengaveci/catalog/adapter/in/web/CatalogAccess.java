package com.vengaveci.catalog.adapter.in.web;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import com.vengaveci.catalog.application.policy.CatalogAccessPolicy;
import com.vengaveci.catalog.domain.CatalogOperation;

/** Passes the roles of the verified token to {@link CatalogAccessPolicy}. */
@Component("catalogAccess")
public class CatalogAccess {

	private static final String ROLE_PREFIX = "ROLE_";

	public boolean permits(Authentication authentication, CatalogOperation operation) {
		List<String> roles = authentication.getAuthorities().stream()
				.map(GrantedAuthority::getAuthority)
				.filter(authority -> authority != null && authority.startsWith(ROLE_PREFIX))
				.map(authority -> authority.substring(ROLE_PREFIX.length()))
				.toList();
		return CatalogAccessPolicy.permits(roles, operation);
	}
}
