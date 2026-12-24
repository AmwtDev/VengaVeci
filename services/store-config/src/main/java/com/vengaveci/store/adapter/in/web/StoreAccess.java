package com.vengaveci.store.adapter.in.web;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import com.vengaveci.store.application.policy.StoreAccessPolicy;
import com.vengaveci.store.domain.StoreOperation;

/** Passes the roles of the verified token to {@link StoreAccessPolicy}. */
@Component("storeAccess")
public class StoreAccess {

	private static final String ROLE_PREFIX = "ROLE_";

	public boolean permits(Authentication authentication, StoreOperation operation) {
		List<String> roles = authentication.getAuthorities().stream()
				.map(GrantedAuthority::getAuthority)
				.filter(authority -> authority != null && authority.startsWith(ROLE_PREFIX))
				.map(authority -> authority.substring(ROLE_PREFIX.length()))
				.toList();
		return StoreAccessPolicy.permits(roles, operation);
	}
}
