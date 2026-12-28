package com.vengaveci.sales.adapter.in.web;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import com.vengaveci.sales.application.policy.SalesAccessPolicy;
import com.vengaveci.sales.domain.SalesOperation;

/** Passes the roles of the verified token to {@link SalesAccessPolicy}. */
@Component("salesAccess")
public class SalesAccess {

	private static final String ROLE_PREFIX = "ROLE_";

	public boolean permits(Authentication authentication, SalesOperation operation) {
		List<String> roles = authentication.getAuthorities().stream()
				.map(GrantedAuthority::getAuthority)
				.filter(authority -> authority != null && authority.startsWith(ROLE_PREFIX))
				.map(authority -> authority.substring(ROLE_PREFIX.length()))
				.toList();
		return SalesAccessPolicy.permits(roles, operation);
	}
}
